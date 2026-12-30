#!/usr/bin/env python3
"""Build an ANCF v1 binary item-to-item Collaborative Filtering index for AniStation TV (ADR-0012).

Supports:
  - MyAnimeList Dataset 2023 (users-score-2023.csv: user_id, anime_id, rating)
  - Anime Recommendation Database 2020 (rating_complete.csv or animelist.csv)
  - Optional Anime Offline Database JSON (for 16-bit franchise hashes)

Output binary format (`ANCF v1`, Big-Endian):
  Header (24 bytes):
    magic[4]         = b"ANCF"
    version          = u16 (1)
    flags            = u16 (0)
    item_count       = u32 (N)
    total_edges      = u32 (E)
    built_at_sec     = i64
  Index table (N * 12 bytes, sorted by mal_id ASC):
    mal_id           = i32
    edge_offset      = u32
    edge_count       = u16
    franchise_hash   = u16
  Edge table (E * 6 bytes):
    neighbor_mal_id  = i32
    score_u16        = u16 (round(score * 65535))
"""

from __future__ import annotations

import argparse
import csv
import gzip
import hashlib
import json
import math
import os
import struct
import sys
import tempfile
import time
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Dict, Iterable, List, Tuple

DEFAULT_DATA_CHANNEL_URL = (
    "https://github.com/belevd/AniStation/releases/download/cf-model-latest/rec-cf-v1.bin.gz"
)

MAGIC = b"ANCF"
FORMAT_VERSION = 1
HEADER_STRUCT = struct.Struct(">4sHHIIq")
INDEX_STRUCT = struct.Struct(">IIHH")
EDGE_STRUCT = struct.Struct(">IH")


def hash16(text: str) -> int:
    if not text:
        return 0
    digest = hashlib.sha1(text.strip().lower().encode("utf-8")).digest()
    val = int.from_bytes(digest[:2], "big")
    return val if val != 0 else 1


def write_ancf_v1(
    output_path: Path,
    neighbors_by_mal_id: Dict[int, List[Tuple[int, float]]],
    franchise_hash_by_mal_id: Dict[int, int] | None = None,
    built_at_sec: int | None = None,
) -> Tuple[int, int]:
    """Write an ANCF v1 binary index (auto-gzipped if path ends with .gz)."""
    franchise_hashes = franchise_hash_by_mal_id or {}
    sorted_ids = sorted(neighbors_by_mal_id.keys())
    total_edges = sum(min(len(neighbors_by_mal_id[mid]), 0xFFFF) for mid in sorted_ids)
    ts = int(built_at_sec if built_at_sec is not None else time.time())

    output_path.parent.mkdir(parents=True, exist_ok=True)
    opener = gzip.open if str(output_path).endswith(".gz") else open
    with opener(output_path, "wb") as f:
        f.write(HEADER_STRUCT.pack(MAGIC, FORMAT_VERSION, 0, len(sorted_ids), total_edges, ts))

        edge_offset = 0
        for mid in sorted_ids:
            count = min(len(neighbors_by_mal_id[mid]), 0xFFFF)
            fhash = franchise_hashes.get(mid, 0) & 0xFFFF
            f.write(INDEX_STRUCT.pack(mid, edge_offset, count, fhash))
            edge_offset += count

        for mid in sorted_ids:
            for neighbor_id, score in neighbors_by_mal_id[mid][:0xFFFF]:
                clamped = max(0.0, min(1.0, float(score)))
                score_u16 = int(round(clamped * 65535.0))
                f.write(EDGE_STRUCT.pack(int(neighbor_id), score_u16))

    return len(sorted_ids), total_edges


def read_ancf_v1(path: Path) -> Tuple[Tuple[int, int, int], Dict[int, List[Tuple[int, float]]]]:
    """Read back an ANCF v1 file for verification."""
    opener = gzip.open if str(path).endswith(".gz") else open
    with opener(path, "rb") as f:
        raw = f.read()

    magic, version, _flags, item_count, total_edges, built_at = HEADER_STRUCT.unpack_from(raw, 0)
    if magic != MAGIC or version != FORMAT_VERSION:
        raise ValueError(f"Invalid ANCF header: magic={magic!r}, version={version}")

    idx_start = HEADER_STRUCT.size
    edge_start = idx_start + item_count * INDEX_STRUCT.size
    result: Dict[int, List[Tuple[int, float]]] = {}
    for i in range(item_count):
        mal_id, edge_offset, edge_count, _fhash = INDEX_STRUCT.unpack_from(
            raw, idx_start + i * INDEX_STRUCT.size
        )
        neighbors: List[Tuple[int, float]] = []
        for j in range(edge_count):
            n_id, s_u16 = EDGE_STRUCT.unpack_from(
                raw, edge_start + (edge_offset + j) * EDGE_STRUCT.size
            )
            neighbors.append((n_id, s_u16 / 65535.0))
        result[mal_id] = neighbors
    return (item_count, total_edges, built_at), result


def load_franchise_hashes(offline_db_path: Path | None) -> Dict[int, int]:
    """Extract MAL ID -> 16-bit franchise hash from anime-offline-database JSON (optional)."""
    if offline_db_path is None or not offline_db_path.exists():
        return {}
    with open(offline_db_path, "r", encoding="utf-8") as f:
        payload = json.load(f)
    hashes: Dict[int, int] = {}
    for entry in payload.get("data", []):
        sources = entry.get("sources", [])
        mal_id = None
        for src in sources:
            if "myanimelist.net/anime/" in src:
                tail = src.rstrip("/").split("/")[-1]
                if tail.isdigit():
                    mal_id = int(tail)
                    break
        if mal_id is None:
            continue
        relations = sorted(entry.get("relations", []))
        anchor = relations[0] if relations else entry.get("title", "")
        hashes[mal_id] = hash16(anchor)
    return hashes


def load_interactions_csv(
    csv_path: Path,
    min_rating: float = 7.0,
    max_rows: int | None = None,
) -> Iterable[Tuple[int, int, float]]:
    """Stream positive (user_id, mal_id, weight) triples from MAL 2023 or MAL 2020 CSV."""
    with open(csv_path, "r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        if not reader.fieldnames:
            return
        fields = {name.strip().lower(): name for name in reader.fieldnames}
        user_col = fields.get("user_id")
        anime_col = fields.get("anime_id")
        rating_col = fields.get("rating") or fields.get("score")
        status_col = fields.get("watching_status")

        if not user_col or not anime_col:
            raise ValueError(f"Unsupported CSV columns: {reader.fieldnames}")

        count = 0
        for row in reader:
            if max_rows is not None and count >= max_rows:
                break
            count += 1
            try:
                uid = int(row[user_col])
                aid = int(row[anime_col])
            except (ValueError, TypeError):
                continue

            rating = 0.0
            if rating_col:
                try:
                    rating = float(row[rating_col])
                except (ValueError, TypeError):
                    rating = 0.0

            status = int(row[status_col]) if status_col and row.get(status_col, "").isdigit() else 0
            # Positive interaction filter: rating >= min_rating OR completed (status=2) without low rating
            if rating >= min_rating:
                weight = 1.0 + (rating - min_rating) * 0.35
                yield uid, aid, weight
            elif status == 2 and rating == 0.0:
                yield uid, aid, 1.0


def compute_item_neighbors_sparse(
    triples: Iterable[Tuple[int, int, float]],
    algorithm: str = "bm25",
    top_k: int = 40,
    min_item_users: int = 15,
    k1: float = 1.2,
    b: float = 0.75,
) -> Dict[int, List[Tuple[int, float]]]:
    """Compute top-K item-to-item neighbors using scipy.sparse (or implicit if installed)."""
    import numpy as np
    from scipy import sparse

    user_to_idx: Dict[int, int] = {}
    item_to_idx: Dict[int, int] = {}
    idx_to_item: List[int] = []
    rows: List[int] = []
    cols: List[int] = []
    vals: List[float] = []

    for uid, aid, w in triples:
        u_idx = user_to_idx.get(uid)
        if u_idx is None:
            u_idx = len(user_to_idx)
            user_to_idx[uid] = u_idx
        i_idx = item_to_idx.get(aid)
        if i_idx is None:
            i_idx = len(idx_to_item)
            item_to_idx[aid] = i_idx
            idx_to_item.append(aid)
        rows.append(i_idx)
        cols.append(u_idx)
        vals.append(w)

    if not rows:
        return {}

    item_user = sparse.coo_matrix(
        (np.asarray(vals, dtype=np.float32), (rows, cols)),
        shape=(len(idx_to_item), len(user_to_idx)),
    ).tocsr()

    # Filter out ultra-rare items
    item_counts = np.diff(item_user.indptr)
    keep_mask = item_counts >= min_item_users
    if not np.any(keep_mask):
        return {}
    kept_indices = np.flatnonzero(keep_mask)
    item_user = item_user[kept_indices].tocsr()
    kept_mal_ids = [idx_to_item[i] for i in kept_indices]
    n_items, n_users = item_user.shape

    # Apply weighting (BM25 / TF-IDF / Cosine)
    if algorithm == "bm25":
        df = np.diff(item_user.tocsc().indptr).astype(np.float32)  # users' activity
        user_len = np.maximum(df, 1.0)
        avg_user_len = float(np.mean(user_len))
        # IDF across users
        item_df = np.diff(item_user.indptr).astype(np.float32)
        idf = np.log((n_users - item_df + 0.5) / (item_df + 0.5) + 1.0).astype(np.float32)

        coo = item_user.tocoo()
        denom = coo.data + k1 * (1.0 - b + b * (user_len[coo.col] / max(avg_user_len, 1.0)))
        bm25_data = idf[coo.row] * (coo.data * (k1 + 1.0)) / np.maximum(denom, 1e-6)
        weighted = sparse.csr_matrix((bm25_data.astype(np.float32), (coo.row, coo.col)), shape=item_user.shape)
    elif algorithm == "tfidf":
        item_df = np.diff(item_user.indptr).astype(np.float32)
        idf = np.log((n_users + 1.0) / (item_df + 1.0) + 1.0).astype(np.float32)
        weighted = sparse.diags(idf) @ item_user
    else:
        weighted = item_user.astype(np.float32)

    # Row L2 normalize so dot product is in [0, 1]
    row_norms = np.sqrt(np.asarray(weighted.multiply(weighted).sum(axis=1)).ravel())
    row_norms = np.maximum(row_norms, 1e-8)
    inv_norms = sparse.diags((1.0 / row_norms).astype(np.float32))
    normed = (inv_norms @ weighted).tocsr()
    normed_t = normed.T.tocsr()

    neighbors: Dict[int, List[Tuple[int, float]]] = {}
    batch_size = 512
    for start in range(0, n_items, batch_size):
        end = min(start + batch_size, n_items)
        sim_block = (normed[start:end] @ normed_t).tocsr()
        for local_i in range(end - start):
            global_i = start + local_i
            row_start = sim_block.indptr[local_i]
            row_end = sim_block.indptr[local_i + 1]
            c_idx = sim_block.indices[row_start:row_end]
            c_val = sim_block.data[row_start:row_end]
            if len(c_idx) == 0:
                continue
            # Remove self
            mask = c_idx != global_i
            c_idx = c_idx[mask]
            c_val = c_val[mask]
            if len(c_idx) == 0:
                continue
            if len(c_idx) > top_k:
                top_pos = np.argpartition(c_val, -top_k)[-top_k:]
                top_pos = top_pos[np.argsort(-c_val[top_pos])]
            else:
                top_pos = np.argsort(-c_val)

            max_v = float(c_val[top_pos[0]]) if len(top_pos) > 0 else 1.0
            if max_v <= 0.0:
                continue
            edges = [
                (kept_mal_ids[int(c_idx[p])], min(1.0, max(0.0, float(c_val[p]) / max_v)))
                for p in top_pos
                if float(c_val[p]) > 0.0
            ]
            if edges:
                neighbors[kept_mal_ids[global_i]] = edges

    return neighbors


def write_manifest(
    manifest_path: Path,
    model_path: Path,
    item_count: int,
    total_edges: int,
    built_at_sec: int,
    model_version: str | None = None,
    download_url: str = DEFAULT_DATA_CHANNEL_URL,
) -> Dict[str, object]:
    """Generate rec-cf-manifest.json with SHA-256 checksum for OTA verification without APK updates."""
    raw = model_path.read_bytes()
    sha256_hex = hashlib.sha256(raw).hexdigest()
    ver = model_version or datetime.fromtimestamp(built_at_sec, tz=timezone.utc).strftime("%Y-%m-%d")
    payload: Dict[str, object] = {
        "schemaVersion": FORMAT_VERSION,
        "modelVersion": ver,
        "builtAtEpochSec": int(built_at_sec),
        "itemCount": int(item_count),
        "totalEdges": int(total_edges),
        "sha256": sha256_hex,
        "sizeBytes": len(raw),
        "url": download_url,
    }
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return payload


def run_self_test() -> None:
    """Verify binary writer/reader and manifest round-trip without external datasets."""
    sample = {
        21: [(16498, 0.92), (5114, 0.85)],
        52991: [(5114, 0.97), (40748, 0.78), (21, 0.55)],
        5114: [(52991, 0.96), (16498, 0.81)],
    }
    hashes = {21: hash16("one-piece"), 52991: hash16("frieren"), 5114: hash16("fma")}
    with tempfile.TemporaryDirectory() as tmp:
        out_gz = Path(tmp) / "rec-cf-v1.bin.gz"
        manifest_path = Path(tmp) / "rec-cf-manifest.json"
        items_cnt, edges_cnt = write_ancf_v1(out_gz, sample, hashes, built_at_sec=1735555555)
        manifest = write_manifest(manifest_path, out_gz, items_cnt, edges_cnt, built_at_sec=1735555555)
        assert items_cnt == 3 and edges_cnt == 7, (items_cnt, edges_cnt)
        assert manifest["schemaVersion"] == 1 and len(str(manifest["sha256"])) == 64
        (r_items, r_edges, r_ts), parsed = read_ancf_v1(out_gz)
        assert (r_items, r_edges, r_ts) == (3, 7, 1735555555)
        assert sorted(parsed.keys()) == [21, 5114, 52991]
        assert abs(parsed[52991][0][1] - 0.97) < 0.001
        print(
            f"SELF-TEST OK: {out_gz.name} ({out_gz.stat().st_size} bytes, "
            f"{r_items} items, {r_edges} edges, sha256={str(manifest['sha256'])[:12]}...)"
        )


def main() -> int:
    parser = argparse.ArgumentParser(description="Build ANCF v1 CF binary model for AniStation TV")
    parser.add_argument("--interactions", type=Path, help="Path to MAL interactions CSV")
    parser.add_argument("--offline-db", type=Path, default=None, help="Optional anime-offline-database.json")
    parser.add_argument("--output", type=Path, default=Path("rec-cf-v1.bin.gz"), help="Output .bin or .bin.gz path")
    parser.add_argument(
        "--manifest-output",
        type=Path,
        default=None,
        help="Output manifest JSON path (defaults to rec-cf-manifest.json next to --output)",
    )
    parser.add_argument("--model-version", type=str, default=None, help="Optional model version string (default YYYY-MM-DD)")
    parser.add_argument("--download-url", type=str, default=DEFAULT_DATA_CHANNEL_URL, help="Download URL stored in manifest")
    parser.add_argument("--algorithm", choices=["bm25", "tfidf", "cosine"], default="bm25")
    parser.add_argument("--top-k", type=int, default=40)
    parser.add_argument("--min-rating", type=float, default=7.0)
    parser.add_argument("--min-item-users", type=int, default=20)
    parser.add_argument("--max-rows", type=int, default=None)
    parser.add_argument("--self-test", action="store_true", help="Run built-in binary format self-test and exit")
    args = parser.parse_args()

    if args.self_test:
        run_self_test()
        return 0

    if not args.interactions:
        parser.error("--interactions is required unless --self-test is set")

    t0 = time.time()
    print(f"Loading interactions from {args.interactions}...")
    triples = load_interactions_csv(args.interactions, min_rating=args.min_rating, max_rows=args.max_rows)
    neighbors = compute_item_neighbors_sparse(
        triples=triples,
        algorithm=args.algorithm,
        top_k=args.top_k,
        min_item_users=args.min_item_users,
    )
    franchise_hashes = load_franchise_hashes(args.offline_db)
    built_at_sec = int(time.time())
    n_items, n_edges = write_ancf_v1(args.output, neighbors, franchise_hashes, built_at_sec=built_at_sec)
    manifest_path = args.manifest_output or (args.output.parent / "rec-cf-manifest.json")
    manifest = write_manifest(
        manifest_path=manifest_path,
        model_path=args.output,
        item_count=n_items,
        total_edges=n_edges,
        built_at_sec=built_at_sec,
        model_version=args.model_version,
        download_url=args.download_url,
    )
    size_kb = args.output.stat().st_size / 1024.0
    print(
        f"Done in {time.time() - t0:.1f}s -> {args.output} "
        f"({n_items} items, {n_edges} edges, {size_kb:.1f} KiB) + {manifest_path} "
        f"(sha256={str(manifest['sha256'])[:12]}...)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
