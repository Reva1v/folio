# Plan

Folio is the owner's main file viewer on Android: PDF, Word, Excel, PowerPoint and everything around them
opens on the phone, offline, in a beautiful dark glass interface.

The skills `stages` and `projects-progress` parse the table below: keep the heading `## Этапы` and the
row format. Stage names are in Russian, up to 44 characters with the number, no brackets; ✅ after the
name closes a stage.

## Этапы

### MVP

| # | Этап | Contents and spec |
|---|---|---|
| 1 | Основа проекта ✅ | Gradle, Compose, theme tokens, debug APK that installs |
| 2 | Просмотр документов | PDF, Word, Excel, PowerPoint, text, Markdown; zoom, find, night mode; `specs/001-viewer-mvp/` |
| 3 | Библиотека файлов ✅ | All files on the phone, recents, favourites, search, filters, sorting, grid and list, thumbnails |
| 4 | Основной просмотрщик в системе | «Открыть с помощью» from messengers, mail and browser; share, print, resume reading position |
| 5 | Проверка на телефоне | Owner's real files on the real phone; fix what breaks |

### Идеальный продукт

| # | Этап | Contents and spec |
|---|---|---|
| 6 | Дизайн из Claude Design | Apply the owner's design to every screen, motion, tablet and landscape |
| 7 | Точный вид через LibreOffice | LibreOfficeKit converts to PDF in a separate process, cached; button «Точный вид» |
| 8 | Больше форматов | EPUB, ODT/ODS/ODP, RTF, old DOC/XLS/PPT, archives, photos, video, audio |
| 9 | Удобства чтения | Tabs for open files, bookmarks, table of contents, page thumbnails, home screen shortcut |
| 10 | Редактирование файлов | `specs/003-editing/`. Word, Excel, slides, text; PDF: notes, signature, forms, pages. Starts after the owner's second design; engine choice first |
| 11 | Тесты и мутанты | Unit, screenshot and device tests for all the code, mutation check, CI |
| 12 | Релиз | Release signing, README in 3 languages, GitHub Release, updates over the installed app |

## Done means

- MVP: a file tapped in a messenger opens in Folio, and the owner keeps it as the default viewer.
- Product: the owner's difficult documents look right in «Точный вид», and the test gates are green.

## Decisions

- 2026-12-30: own Compose app that reuses Gander's web viewers (MIT), not a fork: Gander's interface is
  Android Views, and the interface is what we want to be different. Details: `docs/research.md`.
- 2026-12-30: two Office engines: fast (web) first, exact (LibreOfficeKit) in stage 7.
- 2026-12-30: code first, tests and mutants together in stage 11 (owner's request, for speed).
- 2026-12-30: editing is the next big task after the viewer (owner). Files open for reading, editing is
  switched on; the original is safe until the owner saves.
- 2026-12-30: the owner's design from Claude Design is approved: https://claude.ai/artifact/TTiDb2Ar8mxit7CVmo8enF ;
  its tokens and components are in `docs/design/folio.css`. The accent is amber, not blue.
- 2026-12-30: logo 3 «Закладка» chosen by the owner.
- 2026-12-30: the owner's phone runs Android 15 or newer.

## State on 2026-12-30, evening

- The design is applied and the release APK (7.8 MB) works on the emulator: library, folders, search, settings,
  light theme, PDF, Word, Excel, page strip, contents, file sheet.
- Not seen yet: resume position, damaged file, `.xlsx` with a password, old `.doc`, opening from a messenger, rename,
  trash, print, accent colours other than amber, a real phone. The laptop with the emulator lost power.
- Stage 7 is merged and wired in (button «Точный», engine choice in settings); it builds, but was never seen running inside the app. Cleanup of the laptop: `specs/002-exact-view/status.md`.
- Seen on the owner's phone (S23+, Android 17, arm64): the app starts in 0.2-0.3 s, a Word file opens well. Tapping
  «Точный» crashed the app: `PagePanel` ran `coerceIn(1, 0)` while sliding out. Fixed in code, not built or run yet.
  The phone has the build without the exact view (`Folio.apk`). `Folio-точный-вид.apk` on the desktop has the crash.
- Next: build, install over USB, check «Точный» on arm64. The library fills with photos and screenshots
  (JPG, PNG): leave images out of it, they have their own apps.
- The owner's editing design is ready: pages «Правка: …» of the same artifact; the main screens are saved in
  `docs/design/editing/` (`canvas.json` lists all of them). Stage 10 starts with the engine choice and a spec.
- Owner's feedback from the phone, not coded yet:
  1. A one-page PDF sits too low, it must be in the middle of the screen. Cause: `PdfView.minVerticalScrollPosition` centres
     without the padding and `contentPadding` is then added on top. Fix in `PdfScreen`: load the document first; if the
     page at fit width leaves room for the bar above it, use no padding and `VERTICAL_ALIGNMENT_CENTER`, else the padding
     and `VERTICAL_ALIGNMENT_TOP`. The library reads `contentPadding` once, when the view is created.
  2. Pinch out on a long PDF opens a grid of all pages (3 columns, `state.pagePicture` with an LruCache) with a slider for
     fast scrolling; a tap goes to the page. Set `minZoom` near half of the fit zoom and go back to fit after the pinch.
  Test file: `Folio-тест-300-страниц.pdf` on the desktop and in the phone's Download folder.
  3. The card «Открываю презентацию…» was cut to its padding (`100vh` is 0 in the WebView): fixed in code, not built.
     Better still, as in the design (`StOpening`): one loader of our own, kept until the document is really shown;
     now `state.loading` ends in `onPageFinished`, before the slides are drawn.
  4. Search opened with the keyboard pushed the whole window up and the field once more: `adjustResize` set, not built.
  5. A file copied over USB was missing until Android read its size (`_size` NULL): fixed, not built. Images are now
     left out of the library, not built.
  6. Tabs change with a slide and a fade, the dock colours flow: written, not compiled. The scroll position of a tab is
     still lost on a change (`rememberSaveableStateHolder` would keep it).

## State on 2026-12-30, 22:20

- Private repo: https://github.com/Reva1v/folio. Pushed after every step.
- All the feedback above is coded and builds (`Folio-новая.apk` on the desktop), none of it was seen on a screen yet. The PDF pages are now shown by our own
  `PagesView` and `PagesState` (`viewer/pdf/`), because `PdfView` of androidx.pdf stops every fling at a new touch.
  `androidx.pdf` only reads and renders. The scroll handle and the page grid are in `PageOverview.kt`.
- Stage 10: engines chosen (LibreOffice live editing for Office, PdfBox-Android for PDF, Compose for text), work goes in waves by
  `specs/003-editing/tasks.md` on `feat/editing`; defaults of the plan taken: one APK with the engine, "Править копию" first for
  complex files, old formats saved as they are. Worktree:

## State on 2026-12-30, 23:00

- Seen on the owner's S23+ and good: flings that add up, scroll handle, one page in the middle, page strip, find in a
  300-page PDF, resume, search screen with the keyboard, «Точный» for docx, damaged PDF, xlsx with a password (the
  card), old doc, file sheet.
- Not seen: page grid by pinch (adb has one finger), opening from Telegram, rename, trash, print, tab animation.
- Editing wave 1 runs in parallel: A `feat/editing`, B `feat/edit-text`, C `feat/edit-engine`, D `feat/edit-pdf`.
  Builds go one at a time through `tools/build.ps1`.

## State on 2026-12-30, 23:45

- Merged into `main` and installed on the owner's S23+ (19af63e): packages A, B, D, G1–G2 and I. Text and PDF editing
  work; Word, Excel and slides wait for the engine (C, `feat/edit-engine`) and its gate C5 on the phone.
- Seen on the phone and good: edit and save a note; CR LF, mixed endings and the byte order mark stay as they were; a guessed
  encoding only offers a copy; copy; leave without saving; draft offered after the app was killed; new note, second one gets
  «Заметка 2.md»; PDF marker (from the screen edge too), pen, text box, note, signature, delete and turn pages. MuPDF
  reads the saved PDF without warnings.
- Found and fixed there: an empty note opened without the keyboard; a marker stroke from the edge was taken for «Back»; a
  saved file kept its old date.
- Typing in a 1 MB text took 200 ms a key; with the platform's `EditText` it takes 7 ms (median). Saving stays byte-exact.
- Engine gate C5: a letter is on the screen in 17-18 ms (median; the limit was 150), documents open in 0.8-2 s, 180-233 MB. Not passed yet: a
  letter typed right before saving was missing from the file (`fix/engine-lost-letter`). F, G and H wait for this and for
  the canvas E (`feat/edit-canvas`).
- Also good: eraser, form fields and check boxes, a password PDF offers a copy only.
- Not seen: moving pages, two fingers while drawing, saving into another
  app's file, conflict and low space sheets, the formula bar.

## State on 2026-12-31, 00:25

- Gate C5 passed on the S23+. Key to tile, median / p95 in ms: docx 21 / 26, xlsx 15 / 18, pptx 14 / 17. Opening 0.7-0.9 s, the first
  document after a start 1.9 s; saving 62-160 ms; engine 109-242 MB PSS; alive after five minutes in the background.
- The lost letter: on Android Word keeps typed letters in a buffer for up to 20 ms, which save, paste and commands did not read. Fixed in
  `OpenDocument.kt`; 40 checks of 20 rounds each, none wrong (before the fix 20 of 20 were).
- The canvas (E, debug build 1c541d2) seen on the phone: docx, xlsx and pptx are edited and saved. Microsoft Word shows the same 84
  pages, tables, fonts and margins before and after; Excel keeps the formulas. The saved pptx was not opened in PowerPoint yet.
- Next: E finishes, then F, G and H in parallel, then J.

## State on 2026-12-31, 01:15

- F, G and H are written and merged on `try/office-all` (not in `main`: nothing of them was seen on a device). Test app:
  `folio-wt-engine/app/build/folio-office-all-3.apk`, installs beside Folio as `app.folio.debug`.
- An independent review of that branch for lost or damaged data is running; its findings are fixed before the merge into `main`.
- In `main` and not on the phone yet: the page number shows only in fast flight, neighbour pages are sharp earlier (288347f).
- Waiting for the phone: that scrolling, then Word, Excel, slides with files checked in Microsoft Office.

## State on 2026-12-31, 05:00

- In `main` and in release 0.3.0: editing of Word, Excel and PowerPoint, previews of Office files (specs/005), faster viewers, updates from the app
  (0.2.0 to 0.2.1 went through on an emulator), a baseline profile of our own code.
- Seen on the phone: Word (format, styles, list, table, replace, save), Excel (input, undo, format, save), scrolling of a long PDF, a PDF open in
  0.23 s. Seen on the emulator only: slides, sort, filter, rows, undo across sheets, protected sheet, hryvnia, previews. The saved docx,
  xlsx and pptx were right in Microsoft Office.
- 0.3.0 is published; the update from 0.2.1 went through on the emulator.
- Next: times on the phone for small docx and xlsx, memory with the library open, scans, a library of 1,000 files; then J and stage 11.
- Fixed after 0.3.0, seen on the emulator: another file for a viewer that is already open (`onNewIntent`), `.xls` files that are text or HTML in an old
  code page, search in a text over 5 MB (it reads up to 32 million letters).
- Measured on the S23+ after a profile compile, cold, from the tap to the page: PDF of 300 pages 0.28 s, small xlsx 0.37, small docx 0.65, docx of
  180 pages 0.55, pptx of 25 MB 0.61, text of 6.6 MB 0.29, xlsx of 2.9 MB 2.5 (the slow one, next to look at). Warm docx 0.14 s. Slides and a sheet edited
  and saved on the phone.
- Large workbooks (`xlsx-quick.js`): the engine unpacks the parts, SheetJS gets the first 200 rows of each sheet. A sheet of 25 MB: 0.2 s instead of 0.5 on
  the PC, the same cells; on the emulator about 1.8 s after the tap where 0.3.1 needed over 3. To measure on the phone (0.3.1: 2.5 s or more, the recording ended
  there). Left: when the rest arrives, the looks of the whole sheet are read on the page's thread (160 ms on the PC); a large `.ods` is slow (9 s on the PC).
