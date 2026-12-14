# BoiPoka Studio

**BoiPoka Studio** is a free, open-source Android book reader, 24-language literary translator, audiobook studio, and 500-page AI PDF converter (default **English → Bangla**) built with Kotlin and Jetpack Compose.

## Key Features

- **PDF & EPUB Reader:** Smooth page rendering, word/sentence tap-to-translate, bookmarks, highlights, reading themes (AMOLED, Paper, Sepia), and Bangla typography controls.
- **500-Page 24-Language AI PDF Converter (Default: English → বাংলা):**
  - Convert PDFs between any of **24 supported languages** (with searchable picker, one-tap Swap, Auto-Detect source, and RTL BiDi typesetting for Arabic & Persian).
  - Generates clean single-language or side-by-side Bilingual publication-grade PDFs.
  - Smart sub-page paragraph chunking (zero truncation on long pages) + multi-page smart batching for short pages.
  - Sequential queue with adaptive pacing, automatic `429` exponential backoff retry (`4s → 9s → 18s → 32s`) with live countdown, Room per-page checkpointing per language, and instant Pause/Resume.
  - Automatic on-device ML Kit OCR fallback for scanned / image-only PDFs.
- **100% Free Forever Architecture (3-Tier AI + Offline):**
  1. **Zero-Setup Offline Mode:** Google ML Kit on-device English↔Bangla translation, OCR, and Android TTS — works completely offline with no API key required.
  2. **Optional Free BYOK (Bring Your Own Key):** Use your own free **Google Gemini API Key** (active **Gemini 4 Hydrogen**, **Gemini 3.8 Flash**, and **Gemini 3.5 Flash-Lite** models + **BYOK Gemini Neural Audiobook TTS** with `gemini-3.8-flash-tts` / `gemini-3.8-flash-lite-tts` / `gemini-3.1-flash-tts-preview`) or **OpenRouter API Key** (`openrouter/free` Auto Free Router + live free model discovery), encrypted locally with Android Keystore AES-256-GCM.
  3. **Built-in Default AI & Optional Cloud Sync:** Supported via Firebase AI Logic (Gemini 4 Hydrogen & Gemini 3.5 Flash-Lite) and Firebase Firestore when configured with your own Firebase project.
- **Study Companion & Full-Book Audiobook Studio:** Wordbook, spaced-repetition Flashcards, Full Book Summary Engine, document glossary lock, and hands-free Bangla Read-Along neural audiobook narration (Built-in Firebase TTS, **Gemini BYOK Neural TTS**, and offline Android TTS fallback).

## Security & Privacy

- User-supplied BYOK API keys are encrypted on-device using hardware-backed Android Keystore (`AES/GCM/NoPadding`), excluded from Android cloud backups, never logged, and never synced to Firestore.
- No broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_*`) — uses Android's Storage Access Framework and Photo Picker.
- Includes in-app account and cloud data deletion under **Account → Delete Account & Cloud Data**.

## Building Locally

1. Clone the repository and open it in **Android Studio** (JDK 11+, Android SDK 36).
2. *(Optional — for Firebase Cloud Sync / Built-in AI)*: Add your own Firebase project's `google-services.json` inside `app/`. If you only want offline ML Kit + BYOK free API keys, the project still compiles without `google-services.json`.
3. Build and test:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:assembleDebug
   ```
4. For release publishing on Google Play, sign the Android App Bundle (`./gradlew :app:bundleRelease`) with your own release keystore.

## Using Free BYOK API Keys Inside the App

1. Open **Settings → AI & Translation → AI প্রোভাইডার ও ফ্রি API Key (BYOK)** (or tap the **🔑 BYOK** chip inside the Bangla PDF Converter).
2. Choose **Google Gemini Key** (get a free key at `https://aistudio.google.com/apikey` — supports both text/PDF translation with Gemini 4 / 3.8 / 3.5 and **Gemini BYOK Neural Audiobook TTS**) or **OpenRouter Key** (get a free key at `https://openrouter.ai/keys` and use `openrouter/free`).
3. Tap **লাইভ মডেল রিফ্রেশ** to fetch currently supported live models directly from Google Gemini or OpenRouter, tap **Test Key** to verify, and tap **Save**.

## License

Licensed under the [MIT License](LICENSE).
