# Prompt: build Opensung Notes

Copy everything below the line into the new repository's agent (or keep this file as
`docs/SPEC.md` in that repo and point the agent at it).

---

You are building **Opensung Notes**, an open-source notes app for **Android tablets with
an S Pen**, as a *1:1 feature remake of Samsung Notes* — same features, same places —
rebuilt in **Material 3**. Target device: Samsung Galaxy Tab S7 FE (SM‑T733) running
LineageOS/Android 17, S Pen (passive EMR) hovering and drawing. Assume **no Samsung
SDK, no One UI, no Samsung account, no network**.

Read this whole brief before writing code. Then reply with a plan and start at
milestone M1. Do not ask questions you can answer from the brief.

## Non-negotiables

1. **Material 3 only.** Every screen uses `androidx.compose.material3`, `Scaffold`,
   `TopAppBar`, `NavigationBar`/`NavigationRail`, `FloatingActionButton`, M3 dialogs,
   bottom sheets and menus. No Material 2 widgets, no hardcoded stock-Android widgets.
2. **Icons are Material Symbols.** Google removed `material-icons-extended` from
   Material 3 1.5.0 and now recommends Vector Drawable XML from
   `fonts.google.com/icons` (Android tab). Generate `res/drawable/ic_*.xml` from the
   `@material-symbols/svg-400` npm package with a small script (`tools/make_icons.py`
   in the sibling *PalmRejectionFix* repo is a working example, viewBox
   `0 -960 960 960`, `android:fillColor="#FF000000"` so Compose can tint).
3. **Never obscured by system bars.** Edge-to-edge (`enableEdgeToEdge()`), and every
   screen pads itself with `WindowInsets.safeDrawing` / `Scaffold` contentWindowInsets.
   No control may sit under the status bar, nav bar, gesture area or a cutout.
4. **No AI-generated artwork.** Icons and illustrations are Material Symbols vectors or
   your own geometry. State the AI involvement in the README.
5. **Offline only.** No network calls, no cloud, no analytics, no account.
6. **No jank.** Ink must track the pen with no visible lag (see “Ink performance”).

## Stack

- Kotlin, Jetpack Compose, single-module Gradle app, AGP + Gradle current at the time of
  writing, `compileSdk` matching the newest installed platform, `minSdk 29`.
- androidx only for libraries; no heavyweight third-party dependencies. PDF rendering is
  the framework's `android.graphics.pdf.PdfRenderer`.
- Storage: local files, `kotlinx`-free JSON via `org.json` is fine; no Room unless you
  argue for it.
- CI: GitHub Actions that builds a **signed** release APK and publishes it when the
  workflow is run manually with a `release` input (or on a `v*` tag). Releases are only
  ever published by that run — never commit build output.
- Every build must be reproducible from `./gradlew assembleRelease`.

## Where everything goes (parity map)

Match Samsung Notes’ **placement**, in Material 3 dress. Left column is what the user
expects because that is where Samsung puts it.

| Samsung Notes control | Placement | Material 3 version |
| --- | --- | --- |
| Note list, grid/list toggle | home, top right | `TopAppBar` action icon button |
| Search | home, top bar | search icon → `SearchBar` / full-screen search |
| Sort, filter, folder picker | home, overflow | `DropdownMenu`, `ModalBottomSheet` |
| Favourites, tags, trash, “recently deleted” | home, left drawer or Rail | `NavigationRail`/`ModalNavigationDrawer` |
| New note (pen / text / import PDF) | home, floating bottom-right | `ExtendedFloatingActionButton` opening a bottom sheet with the three choices |
| Multi-select | home, long-press | selection `TopAppBar` with contextual actions |
| Note title | editor, top bar, editable in place | inline `BasicTextField` in `TopAppBar` |
| Undo / redo | editor, top bar right | two icon buttons, disabled when the stack is empty |
| Page menu (template, size, background, add/duplicate/move/delete page) | editor, overflow | `DropdownMenu` + `ModalBottomSheet` pickers |
| Pen, highlighter, eraser, lasso | editor, bottom tool strip, **in this order** | `Surface` tool strip with icon buttons, selected tool tinted |
| Pen styles panel (pen type, size, colour, presets) | appears above the strip when a pen tool is chosen | bottom sheet or an inline row above the strip: swatches + 3 sizes + pen-type chips |
| Eraser types (stroke / area) | inside the eraser popup | sheet with two chips |
| Text tool, keyboard, handwriting-to-text | strip | text tool → `BasicTextField` overlay boxes; handwriting-to-text needs an engine (see “Impossible”) |
| Insert (image, PDF, audio recording, sticker) | strip “＋” | sheet with the options; images/PDF via `ActivityResultContracts` |
| Shapes, ruler, laser pointer | strip “more tools” | sheet with shape types; ruler as a straight-line constraint |
| Page thumbnails / scrolling view | editor, toggle + side strip | icon toggles a page rail; `LazyColumn` of page thumbnails |
| Maths solver (“Solve maths” on a selection) | selection toolbar and strip | selection action “Solve maths” → sheet showing steps, “Insert” puts the result on the page |
| Zoom / pan | two-finger gestures | `detectTransformGestures`, double-tap to fit width |
| Export (PDF, PNG, share) | overflow | sheet; PDF export via `PdfDocument` |

## Feature spec and acceptance criteria

### M1 — Notes and ink (the core)

- Home: list of notes with title, first-line preview or page thumbnail, modified date,
  page count; grid and list modes; create, rename, delete (to trash), favourite.
- Editor: multi-page canvas, pen and highlighter with **real pressure** (stroke taper
  from `MotionEvent`/`PointerInputChange` pressure, plus tilt if the driver reports it),
  eraser (whole stroke, and area mode), undo/redo per page, zoom/pan.
- Autosave on every change with a debounce; a crash must lose at most one second.
- **Acceptance:** draw on page 1, add page 2, draw, force-stop, reopen → everything
  intact, in the same place, and strokes look identical.

### M2 — Pages and looks

- Templates: blank, ruled, grid, dotted, and coloured page backgrounds.
- Page sizes: A4, Letter, Square, 16:10, and a custom aspect ratio.
- Add, insert before/after, duplicate, move, delete page; page rail with thumbnails.
- **Acceptance:** a note with 5 pages of different sizes and templates reopens
  pixel-identically at any zoom.

### M3 — Selection, text, objects

- Lasso and rectangle selection: move, scale, recolour, restyle (change pen type, width,
  colour), copy/cut/paste, delete, and “bring to front / send to back” for objects.
- Text boxes: font size, colour, alignment, bullets; edit in place; move and resize.
- Insert images (crop, rotate, resize), shapes (line, arrow, rectangle, ellipse, triangle)
  and stickers.
- **Acceptance:** select three strokes, move them to page 2 by cut/paste, restyle them to
  a different width, undo all of it step by step.

### M4 — PDF and export

- Open a PDF: every page renders into the note as a page background (writable on top),
  or is imported as annotations-only over the document.
- Export a note as PDF (vector where possible) and as PNG per page; share via
  `ACTION_SEND` with a `FileProvider` URI.
- **Acceptance:** import a 20-page PDF, annotate page 3, export, and the exported PDF
  contains both the page and the ink.

### M5 — Maths, audio, search

- Maths: typed **and** handwritten input. Typed must be a real parser (implicit
  multiplication, `sqrt abs sin cos tan log ln exp floor ceil round`, `pi`, `e`) with
  per-operation steps for arithmetic, exact solutions for linear equations and numeric
  root-finding otherwise; show the working, then offer to insert the answer.
- Audio: record and attach a recording to a page, play it back with a timestamp; the
  recording survives export of the note container.
- Search: title and text; handwriting search only if an on-device recogniser is
  available (see “Impossible”).
- **Acceptance:** solve `2x + 3 = 11` from handwriting, get `x = 4` with steps, insert it;
  record 10 s of audio, reopen the note, play it.

### M6 — Polish

- Dark/light theme following the system with a manual override.
- Tablet layouts: `NavigationRail` in landscape, list-detail (`ListDetailPaneScaffold`)
  where it helps; never a phone layout stretched.
- Accessibility: content descriptions on icon-only buttons, 48 dp targets, scalable text.
- Performance: 10 000 strokes in a note, 60 fps while scrolling thumbnails.

## Ink performance (do this properly from the start)

- Collect points with `requestUnbufferedDispatch` on the view and read them in
  `onTouchEvent`/`awaitPointerEvent` at the full digitiser rate; keep the whole gesture
  in one coroutine and never round-trip through Compose state per sample.
- Draw the wet stroke with a low-latency path: `androidx.ink` `InProgressStrokesView`
  (Jetpack Ink 1.0 is stable) or `androidx.graphics-core` `GLFrontBufferedRenderer` /
  `LowLatencyCanvasView` for the in-progress stroke, committing to the normal canvas on
  `ACTION_UP`, cancelling on `ACTION_CANCEL`.
- Optionally apply `androidx.input:input-motionprediction` `MotionEventPredictor` to hide
  the remaining latency.
- Store strokes as immutable point lists in page-fraction coordinates with pressure,
  timestamps and tool id; render with smoothing (quadratic or Catmull-Rom) and per-segment
  width from pressure. Repaint only the dirty rect.
- Page backgrounds (PDF pages, images) are stored compressed inside the note, decoded at
  display resolution, never the full sheet.

## Data model (start here, extend deliberately)

```
Note      id, title, created, modified, pageSize, pages[], thumb, favourite, tags[], folderId
Page      strokes[], objects[] (text/image/shape/audio), template, background, sizeOverride
Stroke    points[(x, y, pressure, tilt, t)], tool (pen|highlighter|eraser), color, width
Note file .osnote = zip:  note.json + assets/ (images, audio, thumbnails)
```

Rules: page coordinates are fractions of the page (0..1) so a note is resolution
independent; writes are atomic (temp file + rename); a schema `version` field exists from
day one with a migration path; the note container is a single file so sharing and backup
are trivial.

## Impossible or needs a decision — say so instead of faking it

- **Samsung’s handwriting recognition and “S Pen to text”** are Samsung/One UI services.
  Offline handwriting-to-text needs an on-device model (e.g. a bundled TFLite/ONNX
  recogniser). Decide: bundle one, or offer typed maths/text only, and document it.
- **`.sdocx` compatibility** (Samsung Notes’ own format) is not documented. Do not claim
  it. Offer `.osnote` plus PDF/PNG export/import.
- **Screen-off memo, Air Command, smart select** are Samsung framework features; without
  One UI they need root-level integration and are out of scope unless you add a separate
  optional module (the *PalmRejectionFix* repo shows the pattern: a Magisk module plus an
  app that share `/data/adb`).
- **Cloud sync** is out of scope; local folders and backups only.

## Engineering rules

- Small, focused files; no thousand-line classes. Public API of the ink engine documented
  with KDoc: it is the part others will reuse.
- Unit-test the maths parser, the note serialiser (round-trip a note with every object
  type) and the geometry (selection hit-testing, zoom transforms). Instrumented test for
  “draw → save → reopen → identical”.
- One commit per meaningful step with a message that explains the *why*; no “wip”.
- README: what it is, screenshots, how to build, how to release, what is not implemented,
  credits (Material Symbols Apache-2.0; Jetpack Ink; anything else you use) and an
  explicit AI-disclosure line.
- Ask before adding a dependency that is bigger than a few hundred KB or that phones home.

## Definition of done for this brief

1. Every row of the parity map above exists and behaves.
2. M1–M6 acceptance criteria pass on the tablet, written into the README as a checklist.
3. A manual workflow run with `release` ticked produces a signed APK attached to a
   GitHub release; the app installs and runs on LineageOS 24 / Android 17 with an S Pen.
4. The README states honestly what is missing, and why.
