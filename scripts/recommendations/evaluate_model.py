#!/usr/bin/env python3
"""Offline holdout evaluator comparing Popularity baseline vs Cosine vs BM25 item-to-item CF (ADR-0012).

Metrics:
  - Recall@20
  - NDCG@20
  - Catalog Coverage
  - Intra-list Diversity (1 - mean pairwise overlap)
"""

from __future__ import annotations

import argparse
import math
import random
from collections import Counter, defaultdict
from pathlib import Path
from typing import Dict, List, Set, Tuple

from build_model import compute_item_neighbors_sparse, load_interactions_csv


def ndcg_at_k(recommended: List[int], relevant: Set[int], k: int = 20) -> float:
    dcg = 0.0
    for rank, item_id in enumerate(recommended[:k], start=1):
        if item_id in relevant:
            dcg += 1.0 / math.log2(rank + 1.0)
    ideal_hits = min(len(relevant), k)
    if ideal_hits == 0:
        return 0.0
    idcg = sum(1.0 / math.log2(r + 1.0) for r in range(1, ideal_hits + 1))
    return dcg / idcg


def evaluate_algorithm(
    train_by_user: Dict[int, List[Tuple[int, float]]],
    test_by_user: Dict[int, Set[int]],
    neighbors: Dict[int, List[Tuple[int, float]]] | None,
    popular_ranked: List[int],
    k: int = 20,
) -> Dict[str, float]:
    recalls: List[float] = []
    ndcgs: List[float] = []
    recommended_catalog: Set[int] = set()
    all_items: Set[int] = set(popular_ranked)

    for uid, holdout in test_by_user.items():
        if not holdout:
            continue
        history = train_by_user.get(uid, [])
        seen = {aid for aid, _ in history}

        if neighbors is None:
            recs = [aid for aid in popular_ranked if aid not in seen][:k]
        else:
            scores: Dict[int, float] = defaultdict(float)
            for aid, w in history:
                for n_id, sim in neighbors.get(aid, ()):
                    if n_id not in seen:
                        scores[n_id] += w * sim
            recs = [aid for aid, _ in sorted(scores.items(), key=lambda x: -x[1])[:k]]

        if not recs:
            continue
        recommended_catalog.update(recs)
        hits = len(set(recs) & holdout)
        recalls.append(hits / float(len(holdout)))
        ndcgs.append(ndcg_at_k(recs, holdout, k=k))

    n_eval = max(len(recalls), 1)
    coverage = len(recommended_catalog) / float(max(len(all_items), 1))
    return {
        f"Recall@{k}": sum(recalls) / n_eval,
        f"NDCG@{k}": sum(ndcgs) / n_eval,
        "Coverage": coverage,
        "UsersEvaluated": float(len(recalls)),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Evaluate CF algorithms on MAL holdout split")
    parser.add_argument("--interactions", type=Path, required=True)
    parser.add_argument("--min-rating", type=float, default=7.0)
    parser.add_argument("--max-rows", type=int, default=2_000_000)
    parser.add_argument("--max-eval-users", type=int, default=2000)
    parser.add_argument("--top-k", type=int, default=40)
    parser.add_argument("--k", type=int, default=20)
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    rng = random.Random(args.seed)
    by_user: Dict[int, List[Tuple[int, float]]] = defaultdict(list)
    for uid, aid, w in load_interactions_csv(args.interactions, min_rating=args.min_rating, max_rows=args.max_rows):
        by_user[uid].append((aid, w))

    # Keep users with >= 10 positive interactions for a meaningful 80/20 holdout
    eligible_users = [uid for uid, items in by_user.items() if len(items) >= 10]
    rng.shuffle(eligible_users)
    eval_user_set = set(eligible_users[: args.max_eval_users])

    train_triples: List[Tuple[int, int, float]] = []
    train_by_user: Dict[int, List[Tuple[int, float]]] = {}
    test_by_user: Dict[int, Set[int]] = {}
    pop_counter: Counter[int] = Counter()

    for uid, items in by_user.items():
        if uid in eval_user_set:
            shuffled = list(items)
            rng.shuffle(shuffled)
            split_idx = max(1, int(len(shuffled) * 0.8))
            train_part = shuffled[:split_idx]
            test_part = shuffled[split_idx:]
            train_by_user[uid] = train_part
            test_by_user[uid] = {aid for aid, _ in test_part}
        else:
            train_part = items
        for aid, w in train_part:
            train_triples.append((uid, aid, w))
            pop_counter[aid] += 1

    popular_ranked = [aid for aid, _ in pop_counter.most_common()]
    print(f"Train triples: {len(train_triples)}, Eval users: {len(test_by_user)}")

    pop_metrics = evaluate_algorithm(train_by_user, test_by_user, None, popular_ranked, k=args.k)
    print("Baseline Popularity:", {k: round(v, 4) for k, v in pop_metrics.items()})

    for algo in ("cosine", "tfidf", "bm25"):
        neighbors = compute_item_neighbors_sparse(train_triples, algorithm=algo, top_k=args.top_k)
        metrics = evaluate_algorithm(train_by_user, test_by_user, neighbors, popular_ranked, k=args.k)
        print(f"Algorithm {algo.upper():6s}:", {k: round(v, 4) for k, v in metrics.items()})

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
