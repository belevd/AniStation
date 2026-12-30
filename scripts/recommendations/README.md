# AniStation TV — Офлайн-сборка CF-модели рекомендаций (`ANCF v1`)

Этот набор скриптов строит компактный бинарный индекс item-to-item Collaborative Filtering (`rec-cf-v1.bin.gz`, ~2–4 МБ) для локального рекомендательного движка AniStation TV ([ADR-0012](../../docs/adr/0012-personal-recommendations-engine.md)).

## Поддерживаемые датасеты
- **MyAnimeList Dataset 2023** (Kaggle: `users-score-2023.csv`) — основной кандидат (свежее покрытие).
- **Anime Recommendation Database 2020** (Kaggle/GitHub: `rating_complete.csv` или `animelist.csv`).
- Опционально: **Anime Offline Database** (`anime-offline-database.json`) для 16-битных хэшей франшиз.

## Быстрый старт (на ПК / macOS / Linux)

```bash
cd scripts/recommendations
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt

# 1. Быстрая самопроверка формата ANCF v1 (без датасета)
python3 build_model.py --self-test

# 2. Сравнение качества Popularity vs Cosine vs TF-IDF vs BM25 на holdout-сплите
python3 evaluate_model.py --interactions /path/to/users-score-2023.csv

# 3. Сборка финального бинарного индекса
python3 build_model.py \
  --interactions /path/to/users-score-2023.csv \
  --offline-db /path/to/anime-offline-database.json \
  --algorithm bm25 \
  --top-k 40 \
  --output rec-cf-v1.bin.gz
```

## Публикация модели
Прикрепите готовый `rec-cf-v1.bin.gz` как Release Asset к последнему релизу GitHub (`belevd/AniStation`).
Приложение автоматически скачивает и валидирует его по URL `https://github.com/belevd/AniStation/releases/latest/download/rec-cf-v1.bin.gz` через `CfModelStore`. При отсутствии файла приложение полноценно работает на живом Слое A (`YummyAnime /recommendations` + `Shikimori /similar`).
