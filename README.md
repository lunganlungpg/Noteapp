# Noteapp 3.3

**Doodle maths with a pen. Google Gemini reads it and solves it; Noteapp rewrites it in beautiful handwriting fonts.**

A native Android tablet notebook (Kotlin, Jetpack Compose) built for stylus work on the Xiaomi Pad 8 with the Focus Pen Pro, and for any Android tablet with an active pen (Samsung S Pen, USI 2.0 pens).

[![Build and test](https://github.com/lunganlungpg/Noteapp/actions/workflows/build-apk.yml/badge.svg)](https://github.com/lunganlungpg/Noteapp/actions/workflows/build-apk.yml)
[![Download APK](https://img.shields.io/badge/download-APK-1D2B44)](https://github.com/lunganlungpg/Noteapp/releases/tag/v3.3-debug)

---

## What it does

| | |
|---|---|
| ✍️ **Writes like paper** | Pressure and tilt shaped ink, fountain/pencil/highlighter, prediction to hide lag, 144 Hz, palm rejection, hover cursor |
| 🖊️ **Uses your pen properly** | Eraser end, side button (hold to erase or click for an action), double tap and squeeze on Xiaomi pens, and a **Pen Lab** that learns any button your pen sends |
| 📳 **Haptics** | Ticks on tool changes and erasing, a click when a shape snaps, confirmation when maths is accepted. Follows the system touch-feedback setting |
| 🧠 **Reads handwritten maths with Gemini** | Fractions, powers, √, ∫ with limits, Σ, lim, matrices, cursive letters, several lines at once |
| ⚡ **Live maths** | Write `12 × 7 =` and Gemini's answer appears in calligraphy; tap it to keep it. Values, matrices and equations anywhere on the page are used |
| 🪄 **Doodle → calligraphy** | Lasso any handwriting → **Calligraphy**: Gemini reads it (words or maths, with optional spelling fix), every font previews *your* words, and it replaces the doodle or goes below it. Tap typeset writing → *Change font or words…* |
| 🔤 **Your own fonts** | Add any `.ttf` / `.otf` (your handwriting font or a calligraphy font) from the font picker; mark it *Use for maths* to typeset answers in it |
| ➗ **Plays with the maths** | Solve, simplify, expand, factor, differentiate, integrate, limits, Taylor series, plots, matrices, statistics tests and ANOVA, with worked steps |
| ✨ **Smart ink** | Scribble over ink to erase it; draw a line, circle, triangle or box and hold still to snap it perfect |
| 📄 **Notebooks** | Covers, grid/ruled/dotted/blank paper, continuous pages, pinch zoom, search, PDF export |

## The maths you can do

Write it on the page and end with `=`, or lasso it and tap **Read maths** for full working, follow-up actions and a free-form *Ask Gemini* box. The **Math Lab** keeps a typed, offline calculator.

| Area | Actions |
|---|---|
| Arithmetic | exact fractions, surds ($\sqrt{8} = 2\sqrt{2}$), multiples of $\pi$, decimals |
| Algebra | simplify, expand, factor, evaluate at values, solve for any variable |
| Equations | linear; quadratic with discriminant and exact roots $\frac{-b \pm \sqrt{b^2-4ac}}{2a}$; cubic and higher (rational roots + Durand–Kerner); any $f(x)=0$ numerically; inequalities as intervals; linear systems via RREF |
| Calculus | $\frac{d}{dx}$ (any order), antiderivatives (table, substitution $ax+b$, by parts, $\arctan$/$\arcsin$ forms), definite integrals (Gauss–Kronrod, infinite limits), limits, $\sum$ and $\prod$ (including convergent infinite series), Taylor series |
| Matrices | $\det$, $A^{-1}$, $A^T$, rank, RREF, trace, $A^n$, characteristic polynomial, eigenvalues and eigenvectors, $A \pm B$, $AB$, solve $Ax = b$ |
| Statistics | descriptive statistics and 95% CI; one-sample, Welch, pooled and paired $t$-tests; $z$-test; one-way and two-way ANOVA (with or without replication); $\chi^2$ goodness of fit and independence; linear regression with $R^2$ |
| Graphs | plot functions and both sides of equations; pan, pinch and tap to read values |

Statistics results are checked against SciPy and statsmodels in the unit tests (for example, one-way ANOVA $F = 16.9006$, $p = 7.39 \times 10^{-5}$).

## How it reads and solves: Google Gemini

All reading of handwriting and all solving is done by **Google Gemini** with your own API key. There is no on-device recogniser.

```mermaid
flowchart LR
    A[Pen strokes] --> B[Group into expressions<br/>lines, fractions, limits<br/>pure geometry, on device]
    B --> C{Ends with = ?}
    C -- yes --> D[Crop of the line<br/>+ whole page for context]
    D --> G[Gemini<br/>structured JSON reply]
    G --> H[Answer typeset in calligraphy<br/>after the =]
    L[Lasso → Read maths] --> D2[Crop + page + task] --> G2[Gemini] --> S[Working, answer,<br/>graph, tables, next actions]
```

* **Context-aware:** Gemini sees the whole page, so `x = 3, y = 4` written anywhere makes a later `x + y =` work, `A = [1 2; 3 4]` makes `|A| =`, `A⁻¹ =`, `adj A =` work, and two equations followed by `x =` solve the system.
* **Setup:** get a free key at [Google AI Studio](https://aistudio.google.com) → *Get API key*, then paste it in **Settings → Gemini** and press **Test**. The key is encrypted with the Android Keystore and only leaves the tablet in the request header to Google; it is never in the code or the repository.
* **Models:** `gemini-3.5-flash-lite` (default, fastest) or `gemini-4-hydrogen` (higher accuracy for calculus and matrices), switchable from the gear button in any note. Tapping a `?` retries once with `gemini-4-hydrogen` and the whole page.
* **Trigger:** when the last two strokes form an `=` (both flat, similar width, stacked) and the pen rests for 800 ms, the equation (strokes overlapping the `=` vertically, grown for fractions, integrals and matrices) is cropped onto white with 24 px padding and sent with the page above it as context. The reply follows a fixed JSON contract: `{"solved", "answer_text", "is_matrix", "matrix_rows", "error"}`.
* **One picture, red "=":** Gemini gets the page down to the equation with the target `=` drawn in red and answers you kept drawn in, so it knows which line to solve and can use earlier results. A fingerprint of the equation and everything above it avoids repeat requests and gives a fresh answer when a definition changes.
* **Speed and fallback:** Flash-Lite runs with minimal thinking, Hydrogen with low; the chosen model gets 25 s, then a timeout or temporary error falls back to the other model.
* **Answers:** a pulsing `?` while waiting, then a light-grey preview after the `=`; tap it to keep it in dark ink (that equation is then locked). Erasing any stroke of the equation removes its preview.
* **Limits:** the free tier has per-minute and per-day request limits. Live maths only calls Gemini for lines ending in `=`, one request at a time; if the limit is hit, the `?` says so and a tap retries.
* **Privacy:** images of the ink you ask about (and the page around it) are sent to Google. On the free tier Google may use them to improve its products.

## Pen buttons and system settings

Version 1 could not see the pen's system settings, for two reasons that 2.0 fixes:

1. **Pen key events only reached the canvas when it had focus.** 2.0 catches them in `MainActivity.dispatchKeyEvent`, so double tap, squeeze and buttons work everywhere in the editor.
2. **Android 12+ blocks apps from reading Xiaomi's private settings** (`stylus_double_click_status`, `stylus_pinch_status`) for apps targeting API 31+. The old code swallowed the error silently. 2.0 detects the block, says so in Settings, and uses your own choices instead. **Pen Lab** shows every key code and button the pen sends and lets you map it to an action.

| Pen input | Default action (change in Settings) |
|---|---|
| Eraser end | erase |
| Side button held | erase while held |
| Double tap (Focus Pen) | system choice if readable, else switch pen / eraser |
| Squeeze (Focus Pen) | system choice if readable, else lasso |
| Two-finger tap / three-finger tap | undo / redo |
| Scribble over ink | erase it |
| Draw a shape and hold | snap it |

## Installing updates

Every build is signed with the same debug key (`app/debug.keystore`, debug builds only), so new versions install over old ones. Builds before 3.2 used a random key per build: uninstall that version once before installing 3.2.

## Build and run

```bash
git clone https://github.com/lunganlungpg/Noteapp
cd Noteapp
./gradlew testDebugUnitTest   # maths engine, ink grouping and Gemini client tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

Every push builds and tests on GitHub Actions; pushes to `main` publish the APK under [Releases](https://github.com/lunganlungpg/Noteapp/releases).

## Project layout

```
app/src/main/java/com/lungan/noteapp/
├── math/        maths engine (pure Kotlin): parser, simplifier, calculus, solver, matrices, statistics
├── ai/         Gemini client, prompts and JSON schema, ink grouping, ink → PNG, encrypted key store
├── typeset/     TeX-like layout engine + Android painter for handwriting fonts
├── ink/         ink model, stroke geometry, shape snapping, the writing canvas view
├── pen/         system pen settings, pen keys, haptics, app settings
├── data/        Room database (notebooks, notes, pages; v4 adds typeset items)
└── ui/          Compose screens: library, editor, Math Lab, settings (Gemini key and model), Pen Lab
app/src/test/    JVM unit tests
third_party/     font licences
```

| Concern | Choice |
|---|---|
| Language / UI | Kotlin 2.0, Jetpack Compose (Material 3) |
| Storage | Room (existing notes migrate automatically), DataStore |
| Reading and solving | Google Gemini API (your key, structured JSON output) |
| Min SDK | 26 (Android 8.0); target 34 |

## Fonts

Caveat, Kalam, Patrick Hand, Dancing Script, Great Vibes, Allura, Parisienne, Alex Brush and Pinyon Script, all under the SIL Open Font License 1.1 (see `third_party/fonts/` and [Google Fonts](https://fonts.google.com)).

