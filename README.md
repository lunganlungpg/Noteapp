# Noteapp

A native **Android tablet** note-taking app designed for **mathematics** — write
with a stylus, recognize handwriting, render equations beautifully, compute
results live, and plot functions. Everything stored offline.

> Project status: scaffold — builds in Android Studio, but expects you to wire
> real models / fonts and extend UI. See [TODO](#todo).

## Features

- **Stylus-first drawing surface** with paper-themed ruled lines (pressure
  capture requires hooking `MotionEvent.getPressure()` — see `StylusCanvas.kt`).
- **Handwriting recognition** via [ML Kit Digital Ink Recognition](https://developers.google.com/ml-kit/vision/digital-ink-recognition).
  Writes the recognized text inline, similar to autocorrect on a keyboard.
- **Math rendering** with [KaTeX](https://katex.org/) inside a WebView
  (`$...$`, `$$...$$`, `\(...\)`, `\[...\]`).
- **Live calculation** using [exp4j](https://www.objecthunter.net/exp4j/):
  `+ - * / ^ %`, `sqrt`, `sin/cos/tan`, `log/ln`, `exp`, `abs`, `pi`, `e`, and
  user variables.
- **Function plotter** built on Compose `Canvas` — y = f(x), pan/zoom not yet
  implemented (see TODO).
- **Notebooks & notes** stored locally via Room (`noteapp.db`).
- **Export** to PDF / Markdown / LaTeX via Android `PdfDocument` and `FileProvider`.
- **Handwritten typography** — uses the platform `Cursive` family by default;
  swap in a real font (Caveat, Kalam, Patrick Hand) by dropping `.ttf` files
  into `app/src/main/res/font/` and editing `ui/theme/Type.kt`.
- **Offline by default** — Room + on-device ML Kit model. KaTeX currently loads
  from CDN; bundle it locally for full offline math rendering.

## Tech stack

| Concern        | Choice                                                  |
|----------------|---------------------------------------------------------|
| Language       | Kotlin 2.0.20                                            |
| UI             | Jetpack Compose (Material3, BOM 2024.09.03)             |
| Build          | Android Gradle Plugin 8.5.2 / Gradle 8.9                |
| Min SDK        | 26 (Android 8.0)                                         |
| Storage        | Room 2.6.1                                               |
| Handwriting    | ML Kit Digital Ink Recognition 18.1.0                   |
| Math eval      | exp4j 0.4.8                                             |
| Math rendering | KaTeX 0.16.11 (WebView)                                 |

## Build & run

1. Clone:
   ```bash
   git clone https://github.com/lunganlungpg/Noteapp.git
   cd Noteapp
   ```
2. Open the project in **Android Studio Koala / Ladybug or newer**.
3. Let Gradle sync — it will download the Compose BOM, ML Kit, exp4j, etc.
4. Plug in your Android tablet (enable USB debugging) or start a tablet emulator.
5. Click **Run ▶**.

### First-launch steps

The handwriting model is **not** bundled in the APK — it is downloaded on
first use via ML Kit's `RemoteModelManager`. To trigger download explicitly,
call `HandwritingRecognizer.ensureModelDownloaded()` (the editor screen calls
recognition lazily, so you can also just start writing — ML Kit will fetch the
model on demand).

## Project structure

```
app/
└── src/main/
    ├── AndroidManifest.xml
    ├── res/
    │   ├── drawable/            # adaptive icon
    │   ├── mipmap-anydpi-v26/   # adaptive icon XML
    │   ├── values/              # colors, strings, themes
    │   └── xml/                 # backup, file_paths (FileProvider)
    └── java/com/lungan/noteapp/
        ├── MainActivity.kt
        ├── NoteApp.kt             # Application
        ├── core/
        │   ├── Stroke.kt          # serializable stroke + codec
        │   ├── StylusCanvas.kt    # pressure-aware drawing canvas
        │   ├── HandwritingRecognizer.kt  # ML Kit wrapper
        │   ├── MathRenderer.kt    # KaTeX WebView
        │   ├── ExpressionEvaluator.kt    # exp4j wrapper
        │   ├── GraphPlotter.kt    # Compose Canvas plotter
        │   └── Exporter.kt        # PDF / Markdown / LaTeX
        ├── data/
        │   ├── Entities.kt        # NotebookEntity, NoteEntity
        │   ├── Daos.kt            # NotebookDao, NoteDao
        │   ├── NoteDatabase.kt    # Room
        │   └── NoteRepository.kt
        └── ui/
            ├── theme/             # Color, Theme, Type (handwritten)
            ├── state/             # NotebookListViewModel, NoteEditorViewModel
            ├── navigation/AppNavigation.kt
            └── screens/
                ├── NotebookListScreen.kt
                ├── NotesListScreen.kt
                ├── NoteEditorScreen.kt
                └── GraphScreen.kt
```

## Usage

1. **Create a notebook** from the home screen (top-right + button).
2. **Open the notebook → New note**.
3. In the editor:
   - Tap a math operation chip (+, ×, √, π, ∫, Σ, sin, cos, log, frac…) to
     insert LaTeX.
   - **Write** on the paper surface with your stylus.
   - When you lift the pen, the strokes are sent to ML Kit → recognized text
     appears in the **Recognized** panel below, rendered with KaTeX.
   - If the recognized text contains a math expression, the **result** appears
     below it in orange (e.g. `= 42`).
   - Tap **Plot** (functions icon) to graph `y = f(x)` in a separate screen.
   - Tap **Save** to persist; tap **Share** to export as PDF.

## TODO

- [ ] **Stylus pressure** — host the `StylusCanvas` inside an `AndroidView`
      reading `MotionEvent.getPressure()` so stroke width varies with pen
      pressure. Currently all strokes use fixed width.
- [ ] **Palm rejection** — reject touch events while stylus is active
      (`MotionEvent.TOOL_TYPE_STYLUS`).
- [ ] **Offline KaTeX** — copy `katex.min.css`, `katex.min.js`, and `fonts/*`
      into `app/src/main/assets/katex/`, change `baseUrl` in `MathRenderer.kt`
      to `file:///android_asset/katex/`.
- [ ] **Real handwritten font** — drop Caveat / Kalam TTFs into `res/font/`
      and update `ui/theme/Type.kt`.
- [ ] **Math-aware ML Kit model** — the default model is for English text;
      swap to a math-trained recognizer or add a post-processor that maps
      common handwriting mistakes (`√` → `sqrt`, `×` → `*`).
- [ ] **Graph pan / zoom** — `Modifier.transformable` with `detectTransformGestures`.
- [ ] **Multiple result formats** — fractions, scientific notation, units.
- [ ] **Notebook theming** — per-notebook paper colour, grid vs ruled vs dotted.
- [ ] **Cloud sync** (optional) — export to Google Drive / GitHub Gist.

## License

This project is released into the public domain under the terms of CC0.
See [LICENSE](LICENSE) if present, otherwise treat as unrestricted for personal
use.
