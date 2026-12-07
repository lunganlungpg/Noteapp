# LiveMaths Note — Real-Time Handwritten Math Note App

A full-screen handwritten note-taking Android app built with Jetpack Compose and Canvas that automatically detects handwritten math expressions ending in `=`, solves them in real time with Gemini (including multi-line variable and matrix context), and renders handwritten-style answers directly inline on the page.

---

## User Review & Critical Decisions

> [!IMPORTANT]
> The four key product choices below were confirmed during clarification and shape the design and architecture of the app. Review the plan and click **Proceed** to begin building.

- **Confirmed Decision 1 — Hybrid Gemini Connectivity**: Built-in Gemini via Firebase AI Logic works immediately out of the box with zero setup, paired with an optional **Custom API Key** mode in Settings (with encrypted local storage and a **Test Connection** check) for direct Gemini REST API usage.
- **Confirmed Decision 2 — Crisp Studio White Aesthetic**: High-contrast drafting-paper canvas (`#FBFBFC` paper, crisp hairline grid/ruled/blank backgrounds) with floating white pill controls, slate ink (`#1E293B`), cobalt accents (`#2563EB`), and a dark status pill.
- **Confirmed Decision 3 — Canvas-First Launch & Notes Library**: App launches directly into the active handwritten canvas so you can start writing immediately; tapping the top-left Back button opens the visual Notes Library with live miniature previews of saved multi-page notes.
- **Confirmed Decision 4 — Full Freeform Lasso + Clear Page**: The Lasso tool lets you circle strokes to **Move**, **Delete**, or **Re-solve** math expressions on demand, alongside a dedicated **Clear Page** action with confirmation.
- **Firebase AI Logic Consent Gate (During Build)**: Because Built-in Gemini uses Firebase AI Logic (`ai_logic`), the build phase will prompt you once to approve Firebase AI Logic provisioning (no sign-in or cloud database required—all notes stay strictly local on device).

---

## 1. Overview & Core Concept

- **What It Does**: LiveMaths Note transforms an Android phone or tablet into an intelligent digital scratchpad. Write arithmetic, algebra, trigonometry, calculus, or linear algebra matrices naturally with a finger or stylus. Whenever you draw an `=` sign, the app detects it geometrically on pen lift, clusters the equation along with earlier variable/matrix definitions on the page, solves it via Gemini, and displays a light-gray handwritten preview right after the `=` sign. Tap the preview to accept it as permanent dark ink, or tap `?` to re-solve with the higher-accuracy model.
- **Target Audience / Persona**: Students, engineers, tutors, and problem-solvers who think faster on paper than with a calculator keypad and want live verification without breaking handwriting flow.
- **Key Value**: Zero mode-switching between writing and calculating—expressions, multi-step variable definitions (`A = [[1, 2], [3, 4]]`, `A^-1 =`), and multi-page scratchpads all live on one continuous, responsive ink canvas.

---

## 2. User Experience & Visual Design

### Key User Flows

1. **Instant Writing & Auto-Solve Flow**:
   - Launch opens directly onto the most recent note canvas (or a fresh `"Notes 5 Dec 2026"` page on first run).
   - Write an expression (e.g., `2x + 4 = 10` or `∫ x^2 dx =`) with smooth quadratic Bézier ink.
   - Lifting the pen after the second horizontal bar of `=` immediately triggers the geometric detector → debounce timer (default 750ms) → pulsing `?` indicator at the right edge of `=`.
   - The solved answer fades in beside `=` in light-gray handwritten lettering (or formatted inside crisp square brackets `[ ... ]` for matrices) with a subtle `?` button beside it.
   - **Tap the gray preview** → converts into permanent dark ink (`#1A1A1A`) locked onto the page.
   - **Tap `?`** → re-solves using the high-accuracy model (`gemini-4-hydrogen`) with full-page context; if an error occurred, shows a brief feedback toast explaining why before retrying.
   - **Erase** either bar of `=` or any stroke in the clustered equation → immediately removes the inline preview overlay.

2. **Canvas Tools, Navigation & Multi-Page Flow**:
   - **Top Floating Pill Toolbar**:
     - *Left*: Back button (to Notes Library) and tappable Note Title + Date header (inline rename dialog).
     - *Center*: Undo, Redo, Pen (opens floating popover with curated ink color swatches + stroke width slider), Highlighter (translucent wide chisel stroke), Stroke Eraser, Freeform Lasso (draws dashed cobalt selection loop → shows compact floating action bar: **Move**, **Re-solve**, **Delete**, and **Clear Page**), plus Paper Pattern switcher (**Grid**, **Ruled**, **Blank**).
     - *Right*: Settings gear button.
   - **Gestures & Stylus Handling**:
     - Single-finger or stylus draws smooth ink; when `TOOL_TYPE_STYLUS` is detected, finger touches prioritize navigation and oversized palm contacts are rejected.
     - Two-finger pinch-to-zoom (`0.5x` to `3.0x`) and pan smoothly across the drafting sheet, with a quick zoom-reset pill when zoomed away from `100%`.
   - **Bottom Floating Chrome**:
     - Centered dark pill status bar: `"Live maths by Gemini: end a line with = and the answer appears · tap it to keep it · tap ? to retry or fix"` (with live contextual feedback when solving or retrying).
     - Bottom-right page switcher pill displaying `1/1` with previous/next page arrows and a `+` button to append a new blank page.

3. **Settings & Hybrid AI Setup Modal**:
   - Clean Material 3 sheet/dialog housing:
     - **Connection Mode** segmented toggle: **Built-in Gemini** (ready immediately) vs. **Custom API Key**.
     - When **Custom API Key** is active: secure masked key input, setup link/instructions for Google AI Studio, and a live **Test Connection** button with inline success/error status.
     - **Default Solver Model** selector: `gemini-3.5-flash-lite` (Fast default) or `gemini-4-hydrogen` (High accuracy; also always used on `?` retry).
     - **Auto-Solve** toggle switch and **Debounce Delay** slider (`300ms`–`2000ms`, default `750ms`).
     - **Paper Background** selector (`Grid`, `Ruled`, `Blank`).

4. **Notes Library Screen (via Back Button)**:
   - Responsive adaptive grid (2 columns on phones, 3–4 columns on tablets) of Crisp Studio White note cards.
   - Each card renders a crisp miniature vector preview of page 1's actual handwritten strokes over the note's paper style, alongside editable title, date, page count chip (`3 pages`), and delete action.
   - Top search bar to filter notes by title and a cobalt Floating Action Button (`+ New Note`) to create and jump straight into a new notebook.

### Visual Identity & Theme

- **Aesthetic Direction**: **Crisp Studio White** — inspired by tactile architectural drafting paper and precision studio tools. Minimal visual noise so handwritten ink and live math answers remain the hero.
- **Color Palette & Mood** (Material 3 light-first drafting studio palette):
  - `--paper-surface`: `#FBFBFC` (crisp studio white canvas)
  - `--grid-line`: `#E5E9F0` (hairline 24dp square grid / horizontal rules)
  - `--toolbar-surface`: `#FFFFFF` at 94% opacity with `1dp` `#E2E8F0` border and subtle tonal lift
  - `--ink-primary`: `#1A1D23` (deep slate-black default pen & accepted math ink)
  - `--accent-cobalt`: `#2563EB` (active tool pill, lasso marquee, primary buttons)
  - `--preview-ink`: `#888888` (light-gray handwritten preview answers)
  - `--target-equals-red`: `#E53935` (used strictly inside the offscreen AI bitmap to highlight the target `=` and for error indicators)
  - `--status-pill`: `#181C24` dark charcoal pill with crisp `#F1F5F9` text
  - Curated Pen Palette: Slate Black (`#1A1D23`), Cobalt (`#2563EB`), Crimson (`#DC2626`), Emerald (`#059669`), Violet (`#7C3AED`), Amber (`#D97706`).
- **Typography & Hierarchy** (bundled locally via `font-util`):
  - **UI & Headings**: `Plus Jakarta Sans` — sharp, modern geometric sans-serif for toolbar labels, Notes Library titles, and Settings sheets.
  - **Handwritten Math Answers**: `Caveat` — natural, expressive yet high-legibility handwriting font scaled dynamically to each equation's detected `lineHeight`, used for both gray previews and accepted dark-ink answers (including matrix cells).
  - **Technical & Counters**: `JetBrains Mono` — clean tabular figures for page counters (`1/3`), zoom level (`100%`), debounce milliseconds (`750 ms`), and model identifiers.
- **Component Styling & Layout**:
  - Full edge-to-edge canvas (`enableEdgeToEdge()`) with safe-area `statusBarsPadding()` on the top floating pill toolbar and `navigationBarsPadding()` on the bottom status pill and page switcher.
  - Adaptive width handling so the top toolbar wraps cleanly on compact phones (scrolling/overflowing secondary controls gracefully) and expands into a single airy floating dock on tablets/landscape.
  - All interactive buttons maintain a minimum `48dp` touch target with Material ripple feedback.

### Interactive Feedback & Motion

- Smooth spring animations (`spring()`) for tool popovers (pen colors/width, lasso actions) and page transitions.
- Gentle rhythmic pulse on the `?` badge while `SOLVING`, followed by a crisp `220ms` fade-in when transitioning to `PREVIEW`.
- Instant tactile ink transition (light gray `#888888` → solid slate `#1A1D23` with subtle confirmation bounce) when accepting a preview answer.
- Clear non-blocking snackbars/toasts for API errors (invalid key, 10s timeout, rate limit HTTP 429, unreadable expression) so the canvas never freezes or crashes.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Dual-Engine Gemini Client (`MathSolverEngine` abstraction)**
  - *Chosen Approach*: Route all math solving behind a single `MathSolverEngine` interface with two concrete providers: (1) **Firebase AI Logic** (`Firebase.ai` with App Check, structured `Schema.obj` JSON output, streaming response collection, and split-timeout failover) as the zero-friction default, and (2) **Direct OkHttp3 Gemini REST Client** (`generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`) when the user activates Custom API Key mode.
  - *Why*: Lets the user test real-time handwritten math immediately on launch while still honoring the full bring-your-own-key REST workflow, encrypted key storage, and "Test Connection" modal.
  - *Alternatives Considered*: Direct REST only (blocks first-run testing until a key is manually pasted into the emulator) or Firebase AI Logic only (would omit the user-entered key workflow).

- **Decision 2 — On-Device Local Storage (Room + Android Keystore Encryption)**
  - *Chosen Approach*: Persist multi-page notes, strokes, accepted answers, and active `MathRegion` metadata locally in **Room** (SQLite via KSP) using Moshi-serialized page payloads, and store settings plus the optional custom API key in **SharedPreferences encrypted with Android Keystore AES-256-GCM**.
  - *Why*: Meets the explicit local-only, `INTERNET`-only, no-login requirement while ensuring notes persist reliably across restarts and the optional API key is encrypted at rest without deprecated third-party crypto wrappers.
  - *Alternatives Considered*: Flat JSON files on disk (slower querying/indexing for a multi-note library) or cloud Firestore (would require user login, contradicting the prompt's no-login requirement).

- **Decision 3 — Offscreen Red-Equals Context Bitmap Rendering**
  - *Chosen Approach*: Combine iterative connected-cluster bounding-box expansion (up to 3 passes within `0.4 * lineHeight`) for accurate stroke hashing and erase invalidation with a full-context offscreen white Bitmap (`maxWidth = 800px`, `24px` white margin) covering everything above and including the target equation, rendering normal strokes (plus previously accepted answers!) in pure black `#000000` and the target `=` sign in bright red `#E53935`.
  - *Why*: Ensures Gemini always sees earlier variable or matrix definitions (`A = [[1, 2], [3, 4]]`) AND previously accepted results above the current line, while unequivocally knowing which `=` expression to solve.
  - *Alternatives Considered*: Cropping only a single horizontal band (breaks fractions, integrals, matrices, and multi-line variable references).

- **Decision 4 — Accepted Answers as First-Class Canvas Elements**
  - *Chosen Approach*: When a user taps a gray preview to accept it, transition the `MathRegion` to `ACCEPTED` (dark ink `#1A1A1A`) and draw it both on the live Compose Canvas (participating in zoom/pan, erase, lasso move/delete, and undo/redo) and onto future offscreen context bitmaps so downstream equations can reference accepted results.
  - *Why*: Makes accepted answers feel native to the handwritten page and enables chained multi-step calculations seamlessly.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```text
┌──────────────────────────────────────────────────────────────────────────┐
│                         UI Layer (Jetpack Compose)                       │
│  ┌────────────────────────────────┐  ┌────────────────────────────────┐  │
│  │        CanvasScreen            │  │       NotesLibraryScreen       │  │
│  │  • Interactive Ink Canvas      │  │  • Search Bar & New Note FAB   │  │
│  │    (Bezier, Zoom/Pan, Stylus)  │  │  • Adaptive Grid of Note Cards │  │
│  │  • Top Floating Pill Toolbar   │  │    (Live Miniature Canvas Art) │  │
│  │  • Tool Popovers & Lasso Bar   │  └───────────────┬────────────────┘  │
│  │  • Inline Math Preview/Matrix  │                  │                   │
│  │  • Bottom Pill & Page Switcher │                  │                   │
│  │  • Settings & API Key Modal    │                  │                   │
│  └───────────────┬────────────────┘                  │                   │
└──────────────────┼───────────────────────────────────┼───────────────────┘
                   │ StateFlow / UI Events             │
                   ▼                                   ▼
┌──────────────────────────────────────────────────────────────────────────┐
│                    Presentation Layer (ViewModels)                       │
│  ┌────────────────────────────────────┐  ┌────────────────────────────┐  │
│  │           CanvasViewModel          │  │     NotesLibraryViewModel  │  │
│  │  • Active Note, Page, Tool State   │  │  • Notes List & Search     │  │
│  │  • Undo / Redo Snapshot Stack      │  │  • Create / Rename / Delete│  │
│  │  • Debounce Scheduler & Hash Cache │  └─────────────┬──────────────┘  │
│  │  • Lasso Selection & Transform     │                │                 │
│  └──────┬───────────────────┬─────────┘                │                 │
└─────────┼───────────────────┼──────────────────────────┼─────────────────┘
          │                   │                          │
          ▼                   ▼                          ▼
┌───────────────────┐ ┌──────────────────────┐ ┌───────────────────────────┐
│   Math Pipeline   │ │   MathSolverEngine   │ │   Local Persistence Layer │
│ • EqualsDetector  │ │  ┌────────────────┐  │ │ • NoteRepository          │
│   (Algorithm A)   │ │  │ FirebaseAi     │  │ │ • Room DB (Note & Page    │
│ • StrokeClusterer │ │  │ SolverProvider │  │ │   Entities + Moshi JSON)  │
│   (Algorithm C)   │ │  │ (Default)      │  │ │ • SettingsRepository      │
│ • ContextBitmap   │ │  ├────────────────┤  │ │   (Keystore AES-GCM       │
│   Renderer (800px │ │  │ DirectRest     │  │ │    Encrypted Prefs)       │
│   white + red =)  │ │  │ OkHttpProvider │  │ └───────────────────────────┘
└───────────────────┘ │  │ (Custom Key)   │  │
                      │  └────────────────┘  │
                      └──────────────────────┘
```

### Data Model & State

- **Note & Page Entities (Room)**:
  - `NoteEntity`: `id`, `title`, `createdAt`, `updatedAt`, `paperStyle` (`GRID`, `RULED`, `BLANK`), `pageCount`.
  - `PageEntity`: `id`, `noteId`, `pageIndex`, `strokesJson`, `mathRegionsJson` (indexed by `noteId`, cascading delete).
- **Canvas Ink & Math Domain Models**:
  - `Point(x, y, timestamp)` and `Stroke(id, points, color, width, bounds, isHighlighter, isSolvedInk)`.
  - `SolveState`: `IDLE`, `DETECTED`, `DEBOUNCING`, `SOLVING`, `PREVIEW`, `ACCEPTED`, `ERROR`.
  - `MathRegion(id, equalsStrokeIds, clusteredStrokeIds, anchorPoint, lineHeight, state, answerText, isMatrix, matrixRows, strokeHash, errorMessage)`.
- **Settings State (`AppSettings`)**:
  - `connectionMode` (`BUILTIN_GEMINI` vs `CUSTOM_API_KEY`), `customApiKey` (encrypted), `defaultModel` (`gemini-3.5-flash-lite` or `gemini-4-hydrogen`), `autoSolveEnabled` (`true`), `debounceMs` (`750L`), `paperStyle` (`GRID`).

### Interactive Component & State Mapping

- **Drawing & Stylus Input**: Pointer events filter palm touches (`touchMajor` threshold & active stylus priority), build live paths via quadratic Bézier midpoint interpolation, commit completed `Stroke` on `ACTION_UP`, push to Undo stack, schedule auto-save to Room, and invoke `EqualsDetector`.
- **Geometric `=` Detection & Debounce**: On `ACTION_UP`, inspect last two non-highlighter strokes (`S1`, `S2`) against horizontal aspect (`w > 2.2h`, `w >= 18dp`), width similarity (`>= 0.55`), center-X alignment (`<= 0.35 * maxW`), vertical gap (`0 < G <= 1.2 * maxW`), and zero intervening stroke overlap. On match, register/update `MathRegion`, start cancellable coroutine debounce (`debounceMs`), hash clustered stroke IDs + bounds, skip if cached, else render context bitmap and invoke `MathSolverEngine`.
- **Inline Preview & `?` Retry**: Tapping a `PREVIEW` bounding box flips state to `ACCEPTED` (dark ink) and persists. Tapping the adjacent `?` badge invokes `MathSolverEngine` with `gemini-4-hydrogen` and full-page context (showing the error toast first if in `ERROR` state).
- **Stroke Eraser**: Dragging over any stroke removes it from the active page, immediately removes any `MathRegion` whose `equalsStrokeIds` or `clusteredStrokeIds` contained that stroke (or erases an `ACCEPTED` math answer if tapped directly), and records an undo snapshot.
- **Freeform Lasso**: Drawing a closed loop computes point-in-polygon selection across strokes and accepted math regions, revealing floating actions to **Drag/Move** selected items (updating coordinates & invalidating moved equations), **Re-solve** (forces a fresh solve for a selected expression), or **Delete**.
- **Settings Modal & Test Connection**: Toggling Connection Mode, model, debounce, or auto-solve updates `SettingsRepository` reactively; **Test Connection** sends a lightweight ping to the selected Gemini REST model using the entered key (10s OkHttp timeout) and displays clear status feedback (Success, Invalid Key 400/403, Rate Limited 429, or Offline/Timeout).

### Key Sequences & Integrations

- **Built-in Gemini Request (Firebase AI Logic)**:
  - `configureAppCheck(this, intent)` runs in `MainActivity.onCreate()` before UI/ViewModels.
  - `gemini-3.5-flash-lite` configured with `ThinkingLevel.MINIMAL`, `responseMimeType = "application/json"`, `responseSchema = mathSolutionSchema`, `maxOutputTokens = 4096`.
  - Retry / high-accuracy `gemini-4-hydrogen` configured with `ThinkingLevel.LOW` (never `MINIMAL`), same structured `Schema.obj`, with automatic transient failover to `gemini-3.5-flash-lite` on timeout / 429 / 503.
  - Multimodal `content { image(contextBitmap); text(instruction) }` streamed via `generateContentStream()` and parsed directly as JSON.
- **Custom API Key Request (Direct OkHttp3 REST)**:
  - `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={API_KEY}` with 10s connect/read/write timeout, `temperature = 0.0`, `responseMimeType = "application/json"`, Base64 PNG inline data (`24px` white margin, `maxWidth = 800px`), and exact system instruction prompt returning `{"solved", "answer_text", "is_matrix", "matrix_rows", "error"}`.
