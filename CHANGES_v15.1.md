# BoiPoka Studio — v15.1 patch (Smart Summary Engine) + Pass 1 wiring

Extract this zip over the project root (same relative paths). Nothing is deleted.
NOT built or run here (no Android SDK): build with GitHub Actions / Android Studio and send me any compiler error.

## A. Pass 1 wiring (the previously dead code is now used)
- FullBookSummaryEngine: beat-sheet Pass 1 now runs through `runAdaptiveParallel` + `Pass1AdaptiveConcurrency`
  (starts at 1, scales to 3 after 3 clean successes, drops to 1 on any 429, >=1500 ms cooldown at concurrency 1).
- Every finished batch is saved with `SummaryStorage.saveBeatSheetBatch`; Resume loads `loadBeatSheetBatches`
  and skips completed batches. One failed batch no longer cancels finished siblings. Checkpoints are deleted
  after the blueprint is saved.

## B. v15.1 features
1. Settings -> "Summary Engine Model" card (5 presets, Custom/Edit Model ID, Sync OpenRouter Models with live
   per-token pricing cached locally, Fast Pass 1 toggle, Fast Summary Mode toggle, BDT/USD rate). SharedPreferences.
2. Prompt caching: static Pass 2 prefix (rules + locked glossary + genre/tone) is sent as ONE system block with
   `cache_control: {type: ephemeral}`. Chapter 1 runs alone (cache priming), chapters 2..N run in parallel (3 permits,
   adaptive), assembled strictly in index order; out-of-order finished chapters are parked on disk.
3. Fast Summary Mode: `reasoning: {effort: low, exclude: true}` for non-Anthropic models (Anthropic only thinks when
   asked, so the field is omitted there on purpose).
4. Launch dialog: 3-pill quick model override + live "Est. Cost: ~$0.44 (≈ ৳53) • Est. Time: ~5 min" badge.
5. Pass 1 emits `endingRecap` per section; Pass 2 gets ONLY the previous section's recap + its own page-scoped moments.
6. Author voice (fiction dialogue / non-fiction KEY TAKEAWAY lines) added to the static system prompt.
7. Cache schema bumped to v4 (v1-v3 blueprints/summaries are discarded automatically).

## Behavior notes
- Everything above routes through OpenRouter ONLY when an OpenRouter key is saved. Without one, summaries use the
  old provider path, Pass 2 stays sequential (free-tier safe), and the selector shows a hint.
- Default preset is Gemini 2.5 Flash (cheapest). `gemini-4-hydrogen` / `gemini-4-neon` slugs on OpenRouter are
  unverified: use "Sync OpenRouter Models"; a 400/404 now shows a clear Bangla message.
- versionName/versionCode were NOT bumped (CI file names still reference 14.1.0).

## Tests
- New: Phase15SummaryEngineTest (priming order, cache_control, cost math, thinking flag, prompt isolation,
  persistence, pricing sync, pending-section storage). Updated V13 regression test for schema v4.
- Verified standalone with kotlinc: runner + estimator + prefs logic (all checks passed). Android code is
  syntax-checked only.
