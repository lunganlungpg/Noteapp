# Noteapp

A native **Android tablet** note-taking app designed for **mathematics** — write
with a stylus, recognize handwriting (with math-symbol post-processing), render
equations beautifully, compute results live, and plot functions. Everything
stored offline.

## Features

- **Pressure-sensitive stylus drawing** with **palm rejection** (only
  `TOOL_TYPE_STYLUS` events are accepted when palm rejection is on).
  Stroke width varies with `MotionEvent.getPressure()`.
- **Tilt-aware strokes** — pen tilt (via `AXIS_TILT`) widens the stroke in a
  calligraphic way; azimuth (`AXIS_ORIENTATION`) is captured for future
  elliptical stroke rendering.
- **Side-button eraser** — when the pen barrel button is held
  (`BUTTON_STYLUS_PRIMARY`) or the pen is flipped to its eraser end
  (`TOOL_TYPE_ERASER`), strokes under the cursor are erased on the fly.
- **Hover cursor** — a small ring follows the pen while it hovers above the
  glass (within the pen's hover range of ~12 mm).
- **High refresh rate** — the activity requests the highest available display
  mode (144 Hz on the Xiaomi Pad 8) so ink renders smoothly.
- **Four paper styles** per notebook: Ruled, Grid, Dotted, Blank. Set when
  creating a notebook; the editor canvas honours it.
- **Handwriting recognition** via ML Kit Digital Ink Recognition. The language
  model downloads automatically on first use. Ink is split into lines, each
  line is recognised separately, and in **math-aware mode** all ML Kit
  candidates are re-ranked with stroke geometry (see below) before
  `HandwritingPostProcessor` maps symbols such as `√ × ÷ π ²` and phrases such as
  `square root`, `times` to evaluator tokens (`sqrt * / pi ^2`).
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
- **Calligraphy typography** — recognised words and maths are shown in a
  bundled calligraphy font (default **Dancing Script**; also Great Vibes, Alex
  Brush, Allura, Parisienne, Pinyon Script), or a casual hand (Caveat, Kalam,
  Patrick Hand). Pick one with a live preview in *Settings → Typography*.
  All fonts are SIL OFL 1.1 (`third_party/fonts/`).
- **Offline by default** — Room + on-device ML Kit model + bundled KaTeX.

## Math-aware handwriting recognition

ML Kit has no maths model; its text models carry a strong letter prior, so a
hand-drawn `+` between letters is often read as `t` (`x+y` → `xty`). Noteapp
adds the missing structure in `core/MathInk.kt`:

1. **Line split** — strokes are grouped into lines by vertical overlap; each
   line gets its own `WritingArea` and the text before the cursor as pre-context.
2. **Symbol clusters** — strokes whose $x$-ranges overlap by $\ge 50\%$ of the
   narrower one form one symbol.
3. **Plus test** — a cluster $\{h, v\}$ is a `+` iff both strokes are straight
   ($\lVert p_n - p_0\rVert / L \ge 0.85$), $h$ is within $30^\circ$ of horizontal and
   $v$ within $30^\circ$ of vertical, $0.45 \le |h| / |v| \le 2.2$, and the chords
   cross at $t_h \in [0.25, 0.75]$, $t_v \in [0.30, 0.70]$. A handwritten `t`
   fails because its bar is short and crosses near the top of the stem.
4. **Candidate ranking** — each ML Kit candidate is repaired with the plus
   evidence and scored by
   $S = S_{\text{math}} - 0.6\,r$, where $r$ is ML Kit's rank and
   $S_{\text{math}}$ rewards operator–operand alternation and balanced
   brackets, and penalises non-function letter runs.

Turn it off in *Settings → Handwriting recognition* when writing prose.
Covered by JVM tests in `app/src/test/.../MathInkTest.kt`
(`./gradlew testDebugUnitTest`).

### Why not another engine?

| Engine | Maths quality | On-device | Cost |
|---|---|---|---|
| ML Kit Digital Ink (current) | text model only, needs the fixes above | yes | free |
| MyScript iink SDK | purpose-built maths recogniser, LaTeX/MathML output | yes | commercial licence |
| Mathpix API | strong | no (cloud) | paid per request |
| Open research models (WAP, CoMER, PosFormer) | good on CROHME | needs TFLite port | free, heavy |

`HandwritingRecognizer` is the single integration point, so MyScript iink can
be swapped in later if a licence is obtained.

## Tested target hardware

Built and tuned for the **Xiaomi Pad 8** + **Xiaomi Focus Pen Pro** but works
with any Android tablet that ships a USI 2.0 / Wacom-style active stylus.

| Spec | Xiaomi Pad 8 | Noteapp behaviour |
|------|--------------|-------------------|
| Display | 11.65" 2880×1800 3:2, 144Hz | `MainActivity.requestHighRefreshRate()` picks the highest refresh rate at the current resolution |
| DPI | ~360 (≈800dp smallest width) | `values-sw720dp/dimens.xml` enlarges chips, toolbar icons, recognised panel |
| Pen pressure | up to 8192 levels | `MotionEvent.getPressure()` normalised 0..1 → stroke width 2..14 px |
| Pen tilt | yes | `AXIS_TILT` (rad) widens stroke by up to +4 px |
| Pen azimuth | yes | `AXIS_ORIENTATION` (rad) captured per point |
| Pen barrel button | single | `BUTTON_STYLUS_PRIMARY` → temporary eraser mode |
| Pen hover | ~12 mm range | `ACTION_HOVER_MOVE` → on-screen ring cursor |
| Palm rejection | n/a | only `TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER` events accepted |

The Focus Pen Pro's Bluetooth pairing is handled by HyperOS / Android at the
system level — the app does not need to manage it. The pen works in standard
MotionEvent mode even without pairing (just with slightly higher latency).

### Other supported pens

- **Samsung S Pen** (Galaxy Tab S series) — same MotionEvent API.
- ** Lenovo Precision Pen 3 / 2** — USI 2.0.
- **USI 2.0 certified pens** (HP, Dell, ASUS tablet pens).
- **Apple Pencil** — not supported (different platform).

## Tech stack

| Concern        | Choice                                                  |
|----------------|---------------------------------------------------------|
| Language       | Kotlin 2.0.20                                            |
| UI             | Jetpack Compose (Material3, BOM 2024.09.03)             |
| Build          | Android Gradle Plugin 8.5.2 / Gradle 8.9                |
| Min SDK        | 26 (Android 8.0); tilt + side-button require API 21+    |
| Storage        | Room 2.6.1 (DB v2, with migration from v1)              |
| Handwriting    | ML Kit Digital Ink Recognition 18.1.0                   |
| Math eval      | exp4j 0.4.8                                             |
| Math rendering | KaTeX 0.16.11 (WebView; bundled or CDN)                 |

## Prebuilt APK

A full signed debug APK (including bundled offline KaTeX `0.16.11` and Caveat, Kalam, and Patrick Hand fonts) is committed at [`apk/Noteapp-v1.0-debug.apk`](apk/Noteapp-v1.0-debug.apk) and can be sideloaded directly onto Android 8.0+ tablets.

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
5. Plug in your Xiaomi Pad 8 (enable USB debugging in Developer Options) or
   start a tablet emulator with stylus support.
6. Click **Run ▶**.

### First-launch steps on the Pad 8

1. Make sure the Focus Pen Pro is paired via Bluetooth in HyperOS Settings
   → Bluetooth (this enables the low-latency mode).
2. Disable "Palm touch" under HyperOS → Pen settings if you want stricter palm
   rejection, or leave it enabled if you'd rather use your finger too.
3. Launch Noteapp and start writing — ML Kit will download the English
   handwriting model on first stroke.

## Project structure

```
app/
└── src/main/
    ├── AndroidManifest.xml           # tablet + stylus features, resizeable
    ├── assets/katex/                  # populated by tools/setup_assets.sh
    ├── res/
    │   ├── drawable/                  # adaptive icon
    │   ├── font/                      # handwritten TTFs (populated by setup script)
    │   ├── mipmap-anydpi-v26/
    │   ├── values/                    # default dimensions + colors + themes
    │   ├── values-sw720dp/dimens.xml  # tablet-specific sizes
    │   └── xml/                       # backup, file_paths
    └── java/com/lungan/noteapp/
        ├── MainActivity.kt            # requests high refresh rate
        ├── NoteApp.kt
        ├── core/
        │   ├── Stroke.kt              # Point/Stroke with pressure + tilt + orientation
        │   ├── StylusCanvas.kt        # Compose-only canvas (legacy)
        │   ├── StylusPressureView.kt  # AndroidView + MotionEvent + tilt + eraser + hover
        │   ├── HandwritingRecognizer.kt
        │   ├── HandwritingPostProcessor.kt
        │   ├── MathRenderer.kt
        │   ├── ExpressionEvaluator.kt
        │   ├── GraphPlotter.kt        # pan/zoom plotter
        │   └── Exporter.kt
        ├── data/                      # Room entities, DAOs, migration
        └── ui/
            ├── theme/
            ├── state/
            ├── navigation/AppNavigation.kt
            └── screens/
                ├── NotebookListScreen.kt
                ├── NotesListScreen.kt
                ├── NoteEditorScreen.kt
                └── GraphScreen.kt

tools/setup_assets.sh
```

## Usage

1. **Create a notebook** from the home screen — pick a name and a paper style
   (Ruled / Grid / Dotted / Blank).
2. **Open the notebook → New note**.
3. In the editor:
   - **Write** on the paper surface with your stylus. Stroke width responds
     to pen pressure; tilt widens the stroke further; resting your palm on the
     screen is ignored while the pen is in contact.
   - **Hold the pen side button** (or flip the pen if it has an eraser end) to
     switch to eraser mode — a red ring follows the pen and strokes under it
     are removed.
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
- [ ] **Calligraphic elliptical strokes** — currently tilt only widens the
      stroke. Render an ellipse oriented by `AXIS_ORIENTATION` and sized by
      `AXIS_TILT` for true brush behaviour (skeleton code in
      `StylusPressureView.orientToVector`).
- [ ] **Predicted motion events (Android 14+)** — use
      `MotionEvent.FLAG_PREDICTED` for ink that arrives before the actual
      sample, reducing perceived latency at 144Hz.
- [ ] **Multi-page notes** — currently each note is a single canvas.
- [ ] **PNG export** — rasterise the canvas.
- [ ] **Cloud sync** — Google Drive / GitHub Gist export.

## License

Released into the public domain under CC0.
