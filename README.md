# AniStation TV

[![Latest Release](https://img.shields.io/github/v/release/belevd/AniStation?label=Release&color=FF3B5C)](https://github.com/belevd/AniStation/releases/latest)
[![CI](https://github.com/belevd/AniStation/actions/workflows/ci.yml/badge.svg)](https://github.com/belevd/AniStation/actions/workflows/ci.yml)

Нативное Android TV приложение для просмотра аниме на **Яндекс ТВ Станции** (YaOS / Android TV) с модульной поддержкой нескольких каталогов.

## Документация проекта
- 📦 Последний релиз и APK: [GitHub Releases](https://github.com/belevd/AniStation/releases/latest)
- 📋 История версий: [CHANGELOG.md](CHANGELOG.md)
- 📐 Архитектурные решения (ADR): [docs/adr/README.md](docs/adr/README.md)
- 🛠 Руководство разработчика: [CONTRIBUTING.md](CONTRIBUTING.md)
- 📌 Бэклог задач и баги: [GitHub Issues](https://github.com/belevd/AniStation/issues)

## Возможности
- **Мульти-источники (`AnimeProvider` + `ProviderRegistry`)**:
  - **YummyAnime (`api.yani.tv`)** — полный каталог (включая длинные сериалы на 1000+ серий), выбор озвучек и плееров (Kodik, Alloha, CVH), таймкоды опенингов, двусторонняя синхронизация аккаунта.
  - **AniLibria (`aniliberty.top/api/v1`)** — прямые HLS-потоки 1080p/720p/480p с таймкодами опенингов и эндингов.
  - **Shikimori + Kodik** — каталог, жанры, связи и рекомендации с воспроизведением через Kodik/YummyAnime.
  - Переключение источника прямо с карточки аниме, расширенные фильтры каталога (жанры, тип, год), расписание онгоингов по дням недели, порядок просмотра (`viewing_order`) и похожие аниме.
- **Прогресс, профили и ТВ-экосистема**:
  - Локальная база Room с поддержкой **нескольких профилей** (`Основной`, `Гость`, пользовательские профили) сохраняет серию, озвучку и точную секунду остановки.
  - Лента **«Продолжить просмотр»** с трекером новых серий (`+N нов.`), системная полоса **Android TV Watch Next** с deep-link переходом, облачная синхронизация истории и списков (`Смотрю`, `В планах`, `Просмотрено`, `Избранное`) с `yummyani.me`.
- **TV-плеер на базе Media3 / ExoPlayer**:
  - Чистый TV HUD и боковая панель **«Настройки»**: смена озвучки и качества (`Авто` / отдельные потоки / HLS-дорожки), формат экрана (`Fit / Zoom / Fill`), скорость, стиль субтитров (размер и фон), таймер сна (по времени или сериям).
  - Пропуск опенингов и эндингов, ускоряющаяся перемотка (`◄ / ►`) и кнопка `+85с`, автопереход на следующую серию, база филлеров (`One Piece`, `Наруто`, `Блич`) с опцией автопропуска и быстрый переход **«К серии №…»** с пульта.
  - Гибридный движок: прямой Kodik HLS-экстрактор + WebView HLS-сниффер + резервный WebView-плеер.
- **Сеть, вход и обновления без компьютера**:
  - **Вход по QR-коду** с телефона по локальному Wi-Fi + ввод с пульта.
  - **Встроенный DNS-over-HTTPS (DoH)** (`Системный`, `Cloudflare`, `Google`, `AdGuard`) для API, видеопотоков и обложек + экран диагностики доступности источников.
  - **Обновление напрямую с GitHub Releases** в 1 клик с пульта + резервная загрузка `.apk` с телефона/ПК по Wi-Fi (QR).

## Установка и обновление на Яндекс ТВ Станции
1. **Прямо на ТВ с GitHub (для уже установленного приложения)**: откройте раздел **«Аккаунт» → «Проверить обновления на GitHub» → «Скачать и установить»**.
2. **По Wi-Fi с телефона или ПК (QR)**: откройте **«Аккаунт» → «Загрузить APK по Wi-Fi (QR)»**, отсканируйте QR-код и выберите скачанный файл из [GitHub Releases](https://github.com/belevd/AniStation/releases/latest).
3. **Через USB-флешку**: скачайте последний `AniStation-v*.apk` из [GitHub Releases](https://github.com/belevd/AniStation/releases/latest), скопируйте на флешку и установите через файловый менеджер ТВ.
4. **По Wi-Fi через `adb`**:
   ```bash
   adb connect <IP_Яндекс_ТВ_Станции>:5555
   adb install -r AniStation-v*.apk
   ```
