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

## Автообновление модели без обновления APK (`cf-model-latest`)
Модель распространяется через **выделенный постоянный prerelease-тег `cf-model-latest`** (он не затрагивает `releases/latest` для OTA-обновлений APK):
- `rec-cf-manifest.json` — лёгкий манифест (~300 байт) с `schemaVersion`, `modelVersion`, `builtAtEpochSec`, `itemCount`, `totalEdges`, `sha256`, `sizeBytes`, `url`.
- `rec-cf-v1.bin.gz` — сжатый бинарный индекс `ANCF v1`.

В репозитории настроен GitHub Actions workflow [`.github/workflows/update-cf-model.yml`](../../.github/workflows/update-cf-model.yml), который:
1. Автоматически запускается 1-го числа каждого месяца (`cron: '0 3 1 * *'`) или вручную через `workflow_dispatch`.
2. Берёт датасет через секреты репозитория `CF_INTERACTIONS_URL` либо `KAGGLE_USERNAME` + `KAGGLE_KEY`, и свежую `anime-offline-database-minified.json`.
3. Собирает `rec-cf-v1.bin.gz` + `rec-cf-manifest.json` и обновляет ассеты в теге `cf-model-latest`.

Приложение на ТВ проверяет `rec-cf-manifest.json` через периодический `WorkManager` (`CfModelSyncWorker`, раз в 7 дней) и тихо при обновлении рекомендаций (cooldown 24ч), сверяет `SHA-256` и обновляет локальный файл **без переустановки APK** (также доступна ручная кнопка в Настройках → «Обновления» → «База рекомендаций (CF)»).

