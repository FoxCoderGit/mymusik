<p align="center"><img src="assets/banner.svg" alt="mymusik banner" width="100%"></p>

<p align="center">🌐 <a href="README.md">English</a> · <a href="README.ru.md">Русский</a></p>

<h1 align="center">MyMusik</h1>

<p align="center"><strong>Android music player that recommends from your local library by sound, with on-device ONNX embeddings and mood scores.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android%20(API%2026%2B)-3DDC84?style=flat-square&labelColor=1a1b27" alt="Platform: Android (API 26+)">
  <img src="https://img.shields.io/badge/language-Kotlin-7F52FF?style=flat-square&labelColor=1a1b27" alt="Language: Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&labelColor=1a1b27" alt="UI: Jetpack Compose">
  <img src="https://img.shields.io/badge/ML-ONNX%20Runtime-005CED?style=flat-square&labelColor=1a1b27" alt="ML: ONNX Runtime">
  <a href="https://github.com/FoxCoderGit/mymusik/stargazers"><img src="https://img.shields.io/github/stars/FoxCoderGit/mymusik?style=flat-square&labelColor=1a1b27&color=e3b341" alt="GitHub stars"></a>
  <img src="https://img.shields.io/badge/license-MIT%20(source)-blue?style=flat-square&labelColor=1a1b27" alt="License: MIT (source)">
</p>

<p align="center">
  <a href="#-what-it-does"><strong>What it does</strong></a> ·
  <a href="#-build-and-test">Build and test</a> ·
  <a href="#-models-and-optional-desktop-analysis">Models</a> ·
  <a href="https://github.com/FoxCoderGit/mymusik/issues">Issues</a>
</p>

An Android music player that builds recommendations from the sound of your own local library. Kotlin, Jetpack Compose, Media3, Room and ONNX Runtime.

> No music catalog account is required. The models are bundled; inference can run locally after installation. The UI and code are an initial public source snapshot.

## ✨ Highlights

| Feature | Description |
| --- | --- |
| 📚 **Local library** | Scans local audio using MediaStore and plays it through a media-session service. |
| 🧠 **On-device embeddings** | Computes music embeddings and relaxed/happy/party scores on the device with ONNX Runtime. |
| ❤️ **Preference learning** | Learns a preference vector from favorites, ratings and listening recency. |
| 🎧 **Smart queue** | Builds a queue with relevance, mood, exploration and MMR diversity, including an artist-repeat penalty. |
| 🔒 **No account, no catalog** | No music catalog account is required; models are bundled and inference can run locally after installation. |

## 🏗️ How it works

```mermaid
flowchart LR
    A[Local audio<br/>MediaStore] --> B[MusicEmbeddingEngine.kt<br/>audio / log-mel patches]
    B --> C[ONNX graphs<br/>embeddings + mood scores]
    D[Favorites, ratings,<br/>listening recency] --> E[Preference vector]
    C --> F[MusicRecommender.kt<br/>relevance · mood · exploration<br/>MMR diversity · artist penalty]
    E --> F
    F --> G[Queue]
    G --> H[Media3 media-session<br/>playback service]
```

## 🎵 What it does

- Scans local audio using MediaStore and plays it through a media-session service.
- Computes music embeddings and relaxed/happy/party scores on the device.
- Learns a preference vector from favorites, ratings and listening recency.
- Builds a queue with relevance, mood, exploration and MMR diversity, including an artist-repeat penalty.

## 🛠️ Build and test

Use JDK 17, Android SDK 36 and Android Studio (or set `ANDROID_HOME`):

```sh
./gradlew testDebugUnitTest assembleDebug
```

On Windows use `gradlew.bat`. Minimum device API is **26**. Grant audio-library access when prompted. No signing key or local SDK paths are committed. `MusicRecommenderTest` checks queue behavior with deterministic tracks.

## 🧠 Models and optional desktop analysis

See [models/NOTICE.md](models/NOTICE.md) and the SHA-256 manifest.

> **Model weights are CC BY-NC-SA 4.0; app source is MIT.**

The optional `tools/generate_aimusic_analysis.py` computes an importable report on your computer; install `tools/requirements-ai-analysis.txt`, then use `--help`. No songs or personal listening histories are included.

## 🔧 Implementation notes

| Component | Role |
| --- | --- |
| `MusicEmbeddingEngine.kt` | Prepares audio/log-mel patches and executes ONNX graphs |
| `MusicRecommender.kt` | Ranks and diversifies candidates |
| `MusicRecommenderTest` | Checks queue behavior with deterministic tracks |
| `tools/generate_aimusic_analysis.py` | Optional desktop analysis producing an importable report |

Analysis cost depends on the device and library size; mood outputs are estimates rather than factual labels.

## ⚠️ Status and limitations

- The UI and code are an **initial public source snapshot**.
- Mood scores (relaxed/happy/party) are estimates, not factual labels.
- Analysis cost depends on the device and the size of your library.
- Model weights are licensed separately from the app source (CC BY-NC-SA 4.0 vs MIT) — see [models/NOTICE.md](models/NOTICE.md).

## ❓ FAQ

**Do I need a streaming/catalog account?**
No. Recommendations are built from your own local library, and inference can run locally after installation.

**Does my listening history leave the device?**
The models are bundled and inference can run locally; no songs or personal listening histories are included in the repository.

**What Android version is required?**
Minimum device API is 26.

## 📄 License

App source is **MIT**. Model weights are **CC BY-NC-SA 4.0** — see [models/NOTICE.md](models/NOTICE.md) and the SHA-256 manifest.

---

<p align="center">Русский: локальный музыкальный плеер с анализом звучания и рекомендациями по своей коллекции.</p>

### More projects by FoxCoderGit

- [AstraGram](https://github.com/FoxCoderGit/AstraGram) — unofficial Telegram client for Android with Python plugins.
- [stream-browser](https://github.com/FoxCoderGit/stream-browser) — pre-release Android browser on GeckoView with background media downloads.
- [apk-inspector](https://github.com/FoxCoderGit/apk-inspector) — inspect APK files locally in your browser, no upload.
- [waveform-lab](https://github.com/FoxCoderGit/waveform-lab) — offline browser editor for Telegram-style voice-message waveforms.
