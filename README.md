# Noteapp

A native **Android tablet** note-taking app designed for **mathematics** — write
with a stylus, recognize handwriting (with math-symbol post-processing), render
equations beautifully, compute results live, and plot functions. Everything
stored offline.

## Features

- **Pressure-sensitive stylus drawing** with **palm rejection** (only
  `TOOL_TYPE_STYLUS` events are accepted when palm rejection is on).
  Stroke width varies with `MotionEvent.getPressure()`. See
  `core/StylusPressureView.kt`.
- **Four paper styles** per notebook: Ruled, Grid, Dotted, Blank. Set when
  creating a notebook; the editor canvas honours it.
- **Handwriting recognition** via ML Kit Digital Ink Recognition, piped through
  `HandwritingPostProcessor` so symbols like `√ × ÷ π ²` and spoken-math phrases
  like `square root`, `times`, `natural log` are mapped to evaluator-friendly
  tokens (`sqrt * / pi ^2 ln`).
- **Math rendering** with KaTeX inside a WebView. Loads KaTeX from bundled
  assets at `file:///android_asset/katex/` if present (run
  `tools/setup_assets.sh`); falls back to the jsDelivr CDN otherwise.
- **Live calculation** using exp4j:
  `+ - * / ^ %`, `sqrt cbrt sin cos tan cot sec csc log log10 ln exp abs asin acos atan`,
  constants `pi e tau`, user variables. Auto-formats results as **integer**,
  **fraction** (close rationals up to denom 1000), **fixed decimal**, or
  **scientific notation**.
- **Function plotter** with **pinch-to-zoom** and **one-finger pan**,
  "nice" grid steps (1/2/5 × 10^k) that adapt to the zoom level.
- **Notebooks & notes** stored locally via Room (`noteapp.db`, v2).
- **Export** to PDF / Markdown / LaTeX via Android `PdfDocument` and `FileProvider`.
- **Handwritten typography** — uses the platform `Cursive` family by default.
  Run `tools/setup_assets.sh` to fetch Caveat, Kalam, and Patrick Hand TTFs and
  swap them in by editing `ui/theme/Type.kt`.
- **Offline by default** — Room + on-device ML Kit model + bundled KaTeX.

## Tech stack

| Concern        | Choice                                                  |
|----------------|---------------------------------------------------------|
| Language       | Kotlin 2.0.20                                            |
| UI             | Jetpack Compose (Material3, BOM 2024.09.03)             |
| Build          | Android Gradle Plugin 8.5.2 / Gradle 8.9                |
| Min SDK        | 26 (Android 8.0)                                         |
| Storage        | Room 2.6.1 (DB v2, with migration from v1)              |
| Handwriting    | ML Kit Digital Ink Recognition 18.1.0                   |
| Math eval      | exp4j 0.4.8                                             |
| Math rendering | KaTeX 0.16.11 (WebView; bundled or CDN)                 |

## Build & run

1. Clone:
   ```bash
   git clone https://github.com/lunganlungpg/Noteapp.git
   cd Noteapp
   ```
2. (Optional but recommended) Fetch offline KaTeX + handwritten fonts:
   ```bash
   bash tools/setup_assets.sh
   ```
3. Open in **Android Studio Koala / Ladybug or newer**.
4. Let Gradle sync — it will download the Compose BOM, ML Kit, exp4j, etc.
5. Plug in your Android tablet (enable USB debugging) or start a tablet emulator.
6. Click **Run ▶**.

### First-launch steps

The ML Kit English handwriting model is **not** bundled in the APK — it is
downloaded on first use via ML Kit's `RemoteModelManager`. To trigger download
explicitly, call `HandwritingRecognizer.ensureModelDownloaded()`. The editor
screen calls recognition lazily, so you can also just start writing — ML Kit
will fetch the model on demand.

## Project structure

```
app/
└── src/main/
    ├── AndroidManifest.xml
    ├── assets/katex/         # populated by tools/setup_assets.sh (optional)
    ├── res/
    │   ├── drawable/         # adaptive icon
    │   ├── font/             # handwritten TTFs (populated by setup script)
    │   ├── mipmap-anydpi-v26/
    │   ├── values/           # colors, strings, themes
    │   └── xml/              # backup, file_paths
    └── java/com/lungan/noteapp/
        ├── MainActivity.kt
        ├── NoteApp.kt
        ├── core/
        │   ├── Stroke.kt
        │   ├── StylusCanvas.kt             # Compose-only canvas (legacy)
        │   ├── StylusPressureView.kt       # AndroidView + MotionEvent
        │   ├── HandwritingRecognizer.kt
        │   ├── HandwritingPostProcessor.kt # symbol/word mapping
        │   ├── MathRenderer.kt             # KaTeX (asset or CDN)
        │   ├── ExpressionEvaluator.kt      # exp4j + formats
        │   ├── GraphPlotter.kt             # pan/zoom plotter
        │   └── Exporter.kt
        ├── data/                            # Room entities, DAOs, migration
        └── ui/
            ├── theme/                       # paper palette + handwritten type
            ├── state/                       # ViewModels
            ├── navigation/AppNavigation.kt
            └── screens/
                ├── NotebookListScreen.kt   # with paper-style picker
                ├── NotesListScreen.kt
                ├── NoteEditorScreen.kt     # uses PressureStylusCanvas
                └── GraphScreen.kt

tools/setup_assets.sh   # downloads KaTeX + fonts into the project
```

## Usage

1. **Create a notebook** from the home screen — pick a name and a paper style
   (Ruled / Grid / Dotted / Blank).
2. **Open the notebook → New note**.
3. In the editor:
   - Tap a math operation chip (+, ×, √, π, ∫, Σ, sin, cos, log, frac…) to
     see what's available (full insertion via keyboard IME is a future task).
   - **Write** on the paper surface with your stylus. Stroke width responds to
     pen pressure; resting your palm on the screen is ignored while the pen is
     in contact.
   - When you lift the pen, strokes go to ML Kit → post-processed → recognized
     text appears in the **Recognized** panel below, rendered with KaTeX.
   - If the recognized text contains a math expression, the **result** appears
     below it in orange. The format auto-switches between integer, fraction,
     decimal, and scientific.
   - Tap **Plot** (functions icon) to graph `y = f(x)` — pinch to zoom, drag to
     pan.
   - Tap **Save** to persist; tap **Share** to export as PDF.

## What's still TODO

- [ ] **Operation chip insertion** — currently chips are visual only. Wire
      them to insert their LaTeX snippet at the cursor in an editable math text
      field (or insert into the recognized text buffer).
- [ ] **Cloud sync** (optional) — export to Google Drive / GitHub Gist.
- [ ] **Multi-page notes** — currently each note is a single canvas.
- [ ] **Math-aware ML Kit model** — the default English model handles digits
      and Latin letters well; for heavier math, swap in a domain-specific model
      or improve the post-processor.
- [ ] **Eraser tool** — toggle that uses `TOOL_TYPE_ERASER` to delete strokes.
- [ ] **Export to image (PNG)** — rasterise the canvas.

## License

Released into the public domain under CC0.
