# Noteapp 2.0

**Doodle maths with a pen. Noteapp reads it, solves it, and rewrites it in beautiful handwriting fonts.**

A native Android tablet notebook (Kotlin, Jetpack Compose) built for stylus work on the Xiaomi Pad 8 with the Focus Pen Pro, and for any Android tablet with an active pen (Samsung S Pen, USI 2.0 pens).

[![Build and test](https://github.com/lunganlungpg/Noteapp/actions/workflows/build-apk.yml/badge.svg)](https://github.com/lunganlungpg/Noteapp/actions/workflows/build-apk.yml)
[![Download APK](https://img.shields.io/badge/download-APK-1D2B44)](https://github.com/lunganlungpg/Noteapp/releases/tag/v2.1-debug)

---

## What it does

| | |
|---|---|
| ✍️ **Writes like paper** | Pressure and tilt shaped ink, fountain/pencil/highlighter, prediction to hide lag, 144 Hz, palm rejection, hover cursor |
| 🖊️ **Uses your pen properly** | Eraser end, side button (hold to erase or click for an action), double tap and squeeze on Xiaomi pens, and a **Pen Lab** that learns any button your pen sends |
| 📳 **Haptics** | Ticks on tool changes and erasing, a click when a shape snaps, confirmation when maths is accepted. Follows the system touch-feedback setting |
| 🧠 **Reads handwritten maths** | Fractions, powers, subscripts, √ and ⁿ√, ∫ with limits, Σ, lim, matrices, several lines at once |
| 🎯 **Learns your handwriting** | *Teach my handwriting* screen plus every correction you make; your samples outweigh the built-in shapes |
| ⚡ **Live maths** | Write `12 × 7 =` and the answer appears in calligraphy; tap it to keep it. Write `a = 3` and later lines use `a` |
| 🪄 **Handwriting correction** | Lasso your scribble → *Replace ink with neat version* rewrites it, aligned like LaTeX, in Caveat, Kalam, Dancing Script, Great Vibes and more |
| ➗ **Plays with the maths** | Solve, simplify, expand, factor, differentiate, integrate, limits, Taylor series, plots, matrices, statistics tests and ANOVA, with worked steps |
| ✨ **Smart ink** | Scribble over ink to erase it; draw a line, circle, triangle or box and hold still to snap it perfect |
| 📄 **Notebooks** | Covers, grid/ruled/dotted/blank paper, continuous pages, pinch zoom, search, PDF export |

## The maths you can do

Write it on the page, lasso it, tap **Read maths**, or type it in the **Math Lab**.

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

## How the handwriting recogniser works

```mermaid
flowchart LR
    A[Pen strokes] --> B[Group strokes into symbols<br/>overlap, crossings, dots]
    B --> C[Classify each symbol]
    C --> C1[Shape rules<br/>bars, dots, √, ∫, brackets]
    C --> C2[$P point-cloud match<br/>built-in templates]
    C --> C3[Your calibration samples]
    C --> C4[ML Kit Digital Ink<br/>on-device, optional]
    C1 & C2 & C3 & C4 --> D[Context fix<br/>sin, cos, log, lim]
    D --> E[2-D layout<br/>fractions, roots, Σ ∫ limits,<br/>matrices, scripts, lines]
    E --> F[Presentation tree]
    F --> G[Typeset in calligraphy]
    F --> H[Maths engine]
```

Everything runs offline on the tablet. The optional Google handwriting model is a one-time 20 MB download that improves letters and digits.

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

## Build and run

```bash
git clone https://github.com/lunganlungpg/Noteapp
cd Noteapp
./gradlew testDebugUnitTest   # maths engine, recogniser and ink geometry tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

Every push builds and tests on GitHub Actions; pushes to `main` publish the APK under [Releases](https://github.com/lunganlungpg/Noteapp/releases).

## Project layout

```
app/src/main/java/com/lungan/noteapp/
├── math/        maths engine (pure Kotlin): parser, simplifier, calculus, solver, matrices, statistics
├── recog/       handwriting recogniser (pure Kotlin) + ML Kit adapter and calibration store
├── typeset/     TeX-like layout engine + Android painter for handwriting fonts
├── ink/         ink model, stroke geometry, shape snapping, the writing canvas view
├── pen/         system pen settings, pen keys, haptics, app settings
├── data/        Room database (notebooks, notes, pages; v4 adds typeset items)
└── ui/          Compose screens: library, editor, Math Lab, calibration, settings, Pen Lab
app/src/test/    JVM unit tests
third_party/     font licences
```

| Concern | Choice |
|---|---|
| Language / UI | Kotlin 2.0, Jetpack Compose (Material 3) |
| Storage | Room (existing notes migrate automatically), DataStore |
| Handwriting | own recogniser + ML Kit Digital Ink (optional) |
| Min SDK | 26 (Android 8.0); target 34 |

## Fonts

Caveat, Kalam, Patrick Hand, Dancing Script, Great Vibes, Allura, Parisienne, Alex Brush and Pinyon Script, all under the SIL Open Font License 1.1 (see `third_party/fonts/` and [Google Fonts](https://fonts.google.com)).

