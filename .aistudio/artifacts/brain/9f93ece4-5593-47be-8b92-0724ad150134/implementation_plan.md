# BoiPoka Studio v11.0.0 — Mobile UI Polish & Feature Upgrade Plan

Upgrade **BoiPoka Studio** to **v11.0.0** while preserving its signature **Emerald Green + Deep Dark Slate + Amber Accent** literary aesthetic, 4 primary tabs (`Library`, `Wordbook`, `Flashcards`, `Account`), 100% bundled offline fonts/assets, Room local-first persistence, Firestore Cloud Sync, and Firebase AI Logic (`gemini-3.8-flash`, `gemini-3.5-flash-lite`, `gemini-3.1-flash-tts-preview`). Execution proceeds one phase at a time, starting strictly with **Phase 1 (Mobile UI Bug Fixes & Visual Polish)** so you can verify the updated APK on your phone before Phase 2 begins.

## User Review & Critical Decisions

> [!IMPORTANT]
> **Phase-Gated Rollout**: As requested, **Phase 1 ONLY** will be implemented and compiled into a real installable APK (`APK_DOWNLOAD/app-debug.apk` and `.build-outputs/app-debug.apk`) in the first execution step, verified with automated Robolectric UI regression tests across `360dp`, `390dp`, and `412dp` mobile viewports. Phases 2–5 will follow sequentially after you verify Phase 1 on your phone.

- **Confirmed Decision 1 (Reader Bottom Floating Toolbar & Back Handling)**: Use a **responsive compact capsule with an overflow/tools popover** on narrow mobile screens (`360dp–412dp`) so every primary control (`Prev`, `Page X/Y`, `Next`, `Zoom -/+`, `Fit`, `Tap`, and quick AI Page actions) fits inside `maxWidth - 24.dp` with zero horizontal clipping. Handle Android Back (`BackHandler`) cleanly when the bottom tools popover or Zen Mode is active.
- **Confirmed Decision 2 (5 Eye-Comfort Reading Themes in Phase 1)**: Upgrade `App Appearance` in Phase 1 to support all 5 eye-comfort themes immediately (`System`, `Paper Light`, `Warm Sepia` `#F4ECD8`, `Midnight`, and `AMOLED Night` `#000000`) arranged in a clean non-wrapping `FlowRow` so labels like `Midnight` never split mid-word.
- **Confirmed Decision 3 (Home Quick Action Pills & v11 Version Sync)**: Arrange the Library quick action pills (`+ Import PDF`, `বাংলা কণ্ঠ • অদিতি`, `Flashcards`, `Words`) into a clean **2x2 responsive grid / FlowRow** of non-wrapping pills so the 3rd pill is never cut off on the right edge, and update `versionName = "11.0.0"` in `app/build.gradle.kts` in sync with the `v11` UI badges.
- **Confirmed Decision 4 (Zero Double TopAppBar Insets & Jump-Free Zen Mode Overlay)**: Pass `windowInsets = WindowInsets(0, 0, 0, 0)` to `TopAppBar` (and `contentWindowInsets = WindowInsets(0, 0, 0, 0)` on nested `Scaffold`s) so `MainActivity`'s root `Scaffold` is the sole status-bar inset owner, and render the Reader `TopAppBar` as a top-aligned overlay inside the Reader `Box` so toggling Zen Mode smoothly slides the top and bottom bars in/out without causing the PDF canvas to jump vertically.

---

## 1. Overview & Core Concept

- **What It Does**: Eliminates every mobile layout defect on narrow handheld screens (`360dp–412dp`)—including duplicate status-bar top inset gaps, Reader top bar subtitle wrapping, vertical PDF jump when toggling Zen Mode, floating bottom toolbar clipping, `LinearProgressIndicator` stop-dot artifacts, mid-word chip wrapping in Settings, and bottom scroll cut-off—and lays out the complete v11 roadmap (Real PDF Cover Thumbnails, Smart Study Popover & Bilingual PDF/Markdown/Anki Export, Read-Along Neural Bangla Audiobook Mode, and "Ask Your Book" AI Companion).
- **Target Audience / Persona**: Bilingual Bengali/English readers and students studying full-length PDF books on Android phones and tablets.
- **Key Value**: Tight, distraction-free mobile ergonomics where every header, pill, floating bar, and bottom settings control fits cleanly on any screen width without clipping or dead space.

---

## 2. User Experience & Visual Design

- **Key User Flows (Phase 1 Mobile UI Fixes)**:
  1. **Single Safe-Area Top Inset Across All Views**: Eliminate stacked `Scaffold` and `TopAppBar` status-bar insets between the outer app shell and inner screens (`Library`, `Wordbook`, `Flashcards`, `Account`, and `Reader`). Only the outermost top container applies a single status-bar inset (`contentWindowInsets = WindowInsets(0, 0, 0, 0)` on nested child `Scaffold`s and `windowInsets = WindowInsets(0, 0, 0, 0)` on `TopAppBar`), removing the ~36–48dp dead empty gap below the Android status bar.
  2. **Non-Wrapping Reader Top Bar & Jump-Free Zen Overlay**:
     - The Reader header keeps the book title and `Page 10/253 • Night` subtitle on strict single lines (`maxLines = 1`, `overflow = TextOverflow.Ellipsis`) inside a flexible left column (`Modifier.weight(1f)`), paired with compact right-side controls (`AUTO→BN`, theme cycle, bookmark) that never wrap the subtitle onto a second line.
     - The Reader top bar overlays the top of the PDF canvas container (with top content padding on the PDF `LazyColumn` equal to the top bar height) so toggling Zen Mode smoothly slides the top bar and bottom floating bar off-screen without shifting or jumping the PDF page vertically.
  3. **Non-Clipping Reader Bottom Floating Bar, Zen Mode & Back Handling**:
     - On compact mobile widths (`360dp–412dp`), the floating bottom toolbar fits 100% within the screen (`fillMaxWidth()` bounded to `maxWidth - 24.dp`) using a clean responsive layout / compact zoom & AI studio overflow popover so zero buttons clip off the right edge.
     - The PDF scroll container maintains `112.dp` bottom content padding so the last lines of every page scroll cleanly above the floating bar.
     - Tapping empty PDF canvas space toggles **Zen Reading Mode**, smoothly animating both the top app bar and the bottom floating toolbar out of view (and back into view on tap). Pressing Android Back cleanly dismisses the overflow popover or exits Zen Mode as expected.
  4. **Account / Settings Non-Wrapping Pills & Full Bottom Clearance**:
     - `App Appearance` (`System`, `Paper Light`, `Warm Sepia`, `Midnight`, `AMOLED Night`), `Translation Engine`, `AI Thinking Speed`, `Translation Profile`, `Bengali Voice Engine`, and `Bangla Narrator Persona` use `FlowRow` with `maxLines = 1` (`softWrap = false`) chip labels so `Midnight` never breaks into `Midnig` / `ht`.
     - All tabbed screens add generous bottom scroll clearance (`padding(bottom = 96.dp)`) so the lowest settings and diagnostics cards scroll completely above the bottom navigation bar.
  5. **Library v11 Branding, 2x2 Action Dock & Clean Progress Bars**:
     - Update `versionName = "11.0.0"` in `app/build.gradle.kts` and update the brand version badge from `v9` to `v11` (and `About BoiPoka Studio v11`).
     - Replace the clipped single-line horizontal chip row with a balanced **2x2 responsive action grid** (`+ Import PDF`, `বাংলা কণ্ঠ • অদিতি`, `Flashcards`, `Words`).
     - Remove the Material 3 `LinearProgressIndicator` trailing stop-indicator dot (`drawStopIndicator = {}` and `gapSize = 0.dp`) on `Continue Reading` and `Bookshelf` cards so progress bars render as sleek continuous tracks without an orphan dot on the right.

- **Visual Identity & Theme**:
  - *Aesthetic Direction*: Editorial Literary Dark & Warm Parchment Studio.
  - *Color Palette & Mood*:
    - **Midnight (`dark`)**: Deep Slate background (`#0D131A`), Obsidian elevated surfaces (`#10161E`), Emerald accent (`#34D399`), and Antique Amber highlights (`#F5C16C`).
    - **AMOLED Night (`amoled`)**: True pitch-black OLED canvas (`#000000`) with deep charcoal cards (`#0A0E13`) and luminous emerald/amber accents for zero light bleed in dark rooms.
    - **Paper Light (`light`)**: Crisp editorial daylight paper (`#FAF7F0`) with deep Peacock Teal (`#0E6B5E`) and Terracotta (`#C85A32`).
    - **Warm Sepia (`sepia`)**: Eye-comfort vintage parchment (`#F4ECD8`) with warm espresso ink (`#2B2118`) and rich bronze/teal accents.
  - *Typography & Hierarchy*: Locally bundled `Sora` & `Outfit` for brand headers and numeric badges, `Plus Jakarta Sans` for UI controls, and `Hind Siliguri` for literary Bangla prose and captions.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Eliminating Double Status-Bar Insets in Nested Compose Scaffolds**
  - *Chosen Approach*: Configure inner screen `Scaffold`s (`LibraryScreen`, `WordbookScreen`, `FlashcardScreen`, `ProfileSyncScreen`, `ReaderScreen`) with `contentWindowInsets = WindowInsets(0, 0, 0, 0)` while the root `Scaffold` in `MainActivity` owns the system bar insets, paired with a tight `8.dp–10.dp` top content padding.
  - *Why*: In Material 3 Compose, nesting a `Scaffold` inside another `Scaffold` applies `WindowInsets.systemBars` twice by default, creating a ~36–48dp dead empty band above every screen header.
  - *Alternatives Considered*: Removing inner `Scaffold`s entirely was passed over because each screen uses its own `SnackbarHost` and/or `FloatingActionButton`.

- **Decision 2: Responsive Non-Clipping Reader Bottom Floating Bar + Zen Mode**
  - *Chosen Approach*: Synchronize `FloatingReaderBottomBar` visibility with `showTopChrome` (Zen Mode toggle on empty PDF tap) and structure the capsule with adaptive width constraints so all primary page, zoom, tap-mode, and AI Studio actions fit inside `360dp` viewports without horizontal overflow or right-edge clipping.
  - *Why*: Guarantees every control is immediately visible and tappable on compact phones while giving readers a true full-screen Zen mode with a single tap.

- **Decision 3: Multi-Phase Rollout Architecture (Phases 1 → 5)**
  - *Chosen Approach*:
    - **Phase 1 (Immediate Execution)**: All 5 Mobile UI Bug Fixes, 5 Eye-Comfort Themes (`System`, `Paper Light`, `Warm Sepia`, `Midnight`, `AMOLED Night`), `v11` version sync, 2x2 Home Action Grid, clean progress bars, and Robolectric viewport regression tests.
    - **Phase 2**: Real Page-1 PDF Cover Thumbnails cached on disk/Room, Bangla typography controls (font-size, line-height, serif/sans toggle), and deterministic local translation cache keys `(bookId, pageNumber, targetLang, glossaryHash)`.
    - **Phase 3**: Enhanced Selection Popover (`অর্থ দেখুন`, multi-color `Highlight`, `Note`, `+ Wordbook`, `শুনুন`), Flashcard streak & SM-2 spaced repetition bar, and Bilingual Export Studio (Side-by-Side Bilingual PDF, Highlights & Notes Markdown, Anki CSV).
    - **Phase 4**: Read-Along Neural Bangla Audiobook Mode with active-sentence highlighting, auto-advance next page, sleep timer (`15m`, `30m`, `End of Page`), and a docked mini audio strip.
    - **Phase 5**: "Ask Your Book" AI Companion sheet/tab with clickable `[Page N]` jump chips and daily AI quota indicator.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

- **Architecture & Component Diagram**:
```
┌───────────────────────────────────────────────────────────────────────────┐
│                   MainActivity (Edge-to-Edge Root Shell)                  │
│   • Single SystemBar WindowInsets Owner + Bottom NavigationBar / Rail     │
│   • BoiPokaTheme (System | Paper Light | Warm Sepia | Midnight | AMOLED)  │
└───────────────┬───────────────────┬───────────────────┬───────────────────┘
                │                   │                   │
                ▼                   ▼                   ▼
┌───────────────────────┐ ┌───────────────────┐ ┌───────────────────────────┐
│   LibraryScreen v11   │ │   ReaderScreen    │ │  ProfileSyncScreen v11    │
│ • Zero extra top gap  │ │ • 1-line TopBar   │ │ • Zero extra top gap      │
│ • BoiPoka v11 badge   │ │   (Title + Page)  │ │ • FlowRow non-wrapping    │
│ • 2x2 Action Pill Grid│ │ • Zen Mode Toggle │ │   5-Theme & AI chips      │
│ • Clean ProgressTrack │ │   (Top + Bottom)  │ │ • 96.dp bottom clearance  │
│   (no orphan dot)     │ │ • Non-clipping    │ │ • Real Phone Debug Token  │
│                       │ │   Bottom Capsule  │ │   + Cloud Sync & Metrics  │
└───────────┬───────────┘ └─────────┬─────────┘ └─────────────┬─────────────┘
            │                       │                         │
            └───────────────────────┼─────────────────────────┘
                                    ▼
┌───────────────────────────────────────────────────────────────────────────┐
│          Local-First Data & AI Layer (Room + DataStore + Firebase)        │
│ • UserPreferencesRepository (5 themeModes, AI speed, voice persona/rate)  │
│ • PdfDocumentManager & PdfBookSession (Page rendering + word hit-boxes)   │
│ • BoiPokaAiRepository (Firebase AI Logic Gemini 3.x + LRU/Room Cache)     │
│ • BanglaTtsManager (Gemini 3.1 Flash TTS Neural Voice + Offline Fallback) │
└───────────────────────────────────────────────────────────────────────────┘
```

- **Interactive Component & State Mapping (Phase 1)**:
  - **Window Insets & Header Alignment**: Inner `Scaffold`s set `contentWindowInsets = WindowInsets(0, 0, 0, 0)` so top headers render immediately beneath the root status-bar padding (`<= 12.dp` visual offset).
  - **Reader Zen Mode & Floating Bar**: `onEmptyAreaTapped` toggles `showTopChrome` when the lookup popover is closed; both `TopAppBar` and `FloatingReaderBottomBar` animate synchronously with `AnimatedVisibility`. On narrow screens (`< 420.dp`), the bottom capsule organizes page navigation, zoom/fit, tap mode, and AI Studio triggers into a clean two-tier or compact popover capsule that never clips horizontally.
  - **5 Eye-Comfort Themes**: `BoiPokaTheme(themeMode)` maps `"system"`, `"light"`, `"sepia"`, `"dark"`, and `"amoled"` to dedicated Material 3 `ColorScheme`s, persisted in `UserPreferencesRepository` and reflected across all screens and reader surfaces.
  - **Automated Verification Suite**: Robolectric + Compose UI tests (`BoiPokaV11Phase1UiTest`) verify header top bounds, single-line reader subtitle and appearance chips (`Midnight` never wraps), non-clipped bottom reader controls at `360dp`/`390dp`/`412dp`, and full scroll reachability on `ProfileSyncScreen`.
