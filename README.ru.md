<p align="center"><img src="assets/banner.svg" alt="Баннер mymusik" width="100%"></p>

<p align="center">🌐 <a href="README.md">English</a> · <a href="README.ru.md">Русский</a></p>

<h1 align="center">MyMusik</h1>

<p align="center"><strong>Музыкальный плеер для Android, который рекомендует треки из вашей локальной библиотеки по звучанию, с ONNX-эмбеддингами и оценками настроения на устройстве.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android%20(API%2026%2B)-3DDC84?style=flat-square&labelColor=1a1b27" alt="Платформа: Android (API 26+)">
  <img src="https://img.shields.io/badge/language-Kotlin-7F52FF?style=flat-square&labelColor=1a1b27" alt="Язык: Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&labelColor=1a1b27" alt="Интерфейс: Jetpack Compose">
  <img src="https://img.shields.io/badge/ML-ONNX%20Runtime-005CED?style=flat-square&labelColor=1a1b27" alt="ML: ONNX Runtime">
  <a href="https://github.com/FoxCoderGit/mymusik/stargazers"><img src="https://img.shields.io/github/stars/FoxCoderGit/mymusik?style=flat-square&labelColor=1a1b27&color=e3b341" alt="Звёзды на GitHub"></a>
  <img src="https://img.shields.io/badge/license-MIT%20(source)-blue?style=flat-square&labelColor=1a1b27" alt="Лицензия: MIT (исходники)">
</p>

<p align="center">
  <a href="#-что-он-делает"><strong>Что он делает</strong></a> ·
  <a href="#-сборка-и-тесты">Сборка и тесты</a> ·
  <a href="#-модели-и-необязательный-десктопный-анализ">Модели</a> ·
  <a href="https://github.com/FoxCoderGit/mymusik/issues">Задачи (Issues)</a>
</p>

Музыкальный плеер для Android, который строит рекомендации по звучанию вашей собственной локальной библиотеки. Kotlin, Jetpack Compose, Media3, Room и ONNX Runtime.

> Аккаунт в музыкальном каталоге не требуется. Модели встроены; инференс может выполняться локально после установки. Интерфейс и код — первоначальный публичный снимок исходников.

## ✨ Основные возможности

| Возможность | Описание |
| --- | --- |
| 📚 **Локальная библиотека** | Сканирует локальное аудио через MediaStore и воспроизводит его через сервис медиасессии. |
| 🧠 **Эмбеддинги на устройстве** | Вычисляет музыкальные эмбеддинги и оценки relaxed/happy/party на устройстве с помощью ONNX Runtime. |
| ❤️ **Обучение предпочтениям** | Обучает вектор предпочтений на избранном, оценках и недавности прослушивания. |
| 🎧 **Умная очередь** | Строит очередь с учётом релевантности, настроения, исследования (exploration) и разнообразия по MMR, включая штраф за повтор исполнителя. |
| 🔒 **Без аккаунта и каталога** | Аккаунт в музыкальном каталоге не требуется; модели встроены, и инференс может выполняться локально после установки. |

## 🏗️ Как это работает

```mermaid
flowchart LR
    A[Локальное аудио<br/>MediaStore] --> B[MusicEmbeddingEngine.kt<br/>аудио / log-mel патчи]
    B --> C[ONNX-графы<br/>эмбеддинги + оценки настроения]
    D[Избранное, оценки,<br/>недавность прослушивания] --> E[Вектор предпочтений]
    C --> F[MusicRecommender.kt<br/>релевантность · настроение · исследование<br/>разнообразие MMR · штраф за исполнителя]
    E --> F
    F --> G[Очередь]
    G --> H[Media3 медиасессия<br/>сервис воспроизведения]
```

## 🎵 Что он делает

- Сканирует локальное аудио через MediaStore и воспроизводит его через сервис медиасессии.
- Вычисляет музыкальные эмбеддинги и оценки relaxed/happy/party на устройстве.
- Обучает вектор предпочтений на избранном, оценках и недавности прослушивания.
- Строит очередь с учётом релевантности, настроения, исследования (exploration) и разнообразия по MMR, включая штраф за повтор исполнителя.

## 🛠️ Сборка и тесты

Используйте JDK 17, Android SDK 36 и Android Studio (или задайте `ANDROID_HOME`):

```sh
./gradlew testDebugUnitTest assembleDebug
```

В Windows используйте `gradlew.bat`. Минимальный API устройства — **26**. Выдайте доступ к аудиобиблиотеке, когда приложение попросит. Ключ подписи и локальные пути к SDK не коммитятся. `MusicRecommenderTest` проверяет поведение очереди на детерминированных треках.

## 🧠 Модели и необязательный десктопный анализ

См. [models/NOTICE.md](models/NOTICE.md) и манифест SHA-256.

> **Веса моделей — CC BY-NC-SA 4.0; исходники приложения — MIT.**

Необязательный `tools/generate_aimusic_analysis.py` вычисляет импортируемый отчёт на вашем компьютере; установите `tools/requirements-ai-analysis.txt`, затем используйте `--help`. Песни и личные истории прослушивания не включены.

## 🔧 Заметки о реализации

| Компонент | Роль |
| --- | --- |
| `MusicEmbeddingEngine.kt` | Готовит аудио/log-mel патчи и выполняет ONNX-графы |
| `MusicRecommender.kt` | Ранжирует и диверсифицирует кандидатов |
| `MusicRecommenderTest` | Проверяет поведение очереди на детерминированных треках |
| `tools/generate_aimusic_analysis.py` | Необязательный десктопный анализ, создающий импортируемый отчёт |

Стоимость анализа зависит от устройства и размера библиотеки; оценки настроения — это оценки, а не фактические метки.

## ⚠️ Статус и ограничения

- Интерфейс и код — **первоначальный публичный снимок исходников**.
- Оценки настроения (relaxed/happy/party) — это оценки, а не фактические метки.
- Стоимость анализа зависит от устройства и размера вашей библиотеки.
- Веса моделей лицензированы отдельно от исходников приложения (CC BY-NC-SA 4.0 против MIT) — см. [models/NOTICE.md](models/NOTICE.md).

## ❓ Частые вопросы

**Нужен ли аккаунт стриминга/каталога?**
Нет. Рекомендации строятся по вашей собственной локальной библиотеке, а инференс может выполняться локально после установки.

**Покидает ли история прослушивания устройство?**
Модели встроены, и инференс может выполняться локально; песни и личные истории прослушивания в репозиторий не включены.

**Какая версия Android требуется?**
Минимальный API устройства — 26.

## 📄 Лицензия

Исходники приложения — **MIT**. Веса моделей — **CC BY-NC-SA 4.0** — см. [models/NOTICE.md](models/NOTICE.md) и манифест SHA-256.

---

<p align="center">Русский: локальный музыкальный плеер с анализом звучания и рекомендациями по своей коллекции.</p>

### Другие проекты FoxCoderGit

- [AstraGram](https://github.com/FoxCoderGit/AstraGram) — неофициальный клиент Telegram для Android с плагинами на Python.
- [stream-browser](https://github.com/FoxCoderGit/stream-browser) — предрелизный браузер для Android на GeckoView с фоновой загрузкой медиа.
- [apk-inspector](https://github.com/FoxCoderGit/apk-inspector) — анализ APK локально в браузере, без загрузки на сервер.
- [waveform-lab](https://github.com/FoxCoderGit/waveform-lab) — офлайн-редактор в браузере для волновых форм голосовых сообщений в стиле Telegram.
