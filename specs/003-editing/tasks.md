# Tasks 003

Rules for every package: work in your own worktree and branch from `feat/editing`; touch only the files listed; read
`spec.md`, `plan.md` (interfaces are fixed: a change goes through the coordinator) and your screens in
`docs/design/editing/`; gate = clean build and a look on a device; no automated tests now, they are stage 11 below. One
heavy build at a time.

## Order

| Wave | Packages in parallel | What reaches the phone |
|---|---|---|
| 0 | **A1** (interfaces and stubs, a few hours) | nothing visible |
| 1 | **A2** shell, **B** text, **C** engine, **D** PDF | notes edited; contracts signed and filled |
| gate | C5 on the owner's phone: type, paint, save docx | decides wave 2 |
| 2 | **E** canvas first; at the same time G1-G2, **I** | new notes, restored drafts |
| 3 | **F** Word, **G** Excel, **H** slides | the first Word fix, then the rest |
| 4 | J finish | everything in both themes, landscape |

B can be shown on the phone with A2 half done: the save sheet and «Готово» come first in A2.

## A. Shell (first)

Files: `app/src/main/java/app/folio/edit/*.kt`, `res/values/strings_edit.xml`, `viewer/ViewerActivity.kt`,
`viewer/ViewerScreen.kt` (pencil and mode only), `library/LibraryScreen.kt` (recovery card only), `gradle/`,
`app/build.gradle.kts`, `proguard-rules.pro`.

- [x] A1 Interfaces of `plan.md` (`Editor`, `EditorState`, `EditorFactory`, `EditHost`, `Editors`), factory stubs in
  `edit/text`, `edit/pdf`, `edit/word`, `edit/sheet`, `edit/slides`, empty strings files, all icons and tokens of the
  design, the PdfBox-Android dependency with its licence texts. Merge at once: everything else starts from here.
- [x] A2 `EditTopBar`, `SaveState`, `ToolBar`, `ToolButton`, `ToolPanel`, `ActionSheet`, `UndoMessage`; the bars above the
  keyboard; viewer to editing and back in 300 / 200 ms.
- [x] A3 `SaveStore`: working copy, fingerprint, check, atomic replacement, provider with a backup, copy, conflict, space,
  the record's new key.
- [x] A4 Sheets `EwSave`, `EwDis`, `EwCopy`, `EwRo`, `EwCx`, `EwErr`, `EwNs`, `EwCf`, state `EwSaving`; the first-time hint.
- [x] A5 `Drafts`: autosave, recovery at start (`LibRec`), cleaning, an editor whose engine died.
- [x] A6 The rest of `EditComp`: `Palette`, `Stepper`, `ContextMenuBar`, `SelectionHandle`, `Loupe`, `ObjectFrame`;
  `ZipParts` for the checks before editing.

## B. Text and Markdown

Files: `edit/text/`, `strings_edit_text.xml`. Screens: MdEdit, MdNoKb, MdView.

- [x] B1 `TextFile`: encoding, byte order mark, line endings; csv included.
- [x] B2 The editor with undo, keyboard, own handles and menu if the system ones do not match the design.
- [x] B3 Markdown: the row of symbols (also around a selection), «Текст / Просмотр» of unsaved text.

## C. Engine for editing

Files: everything in `exact/`; `strings` none. May change `Engine.kt` only to take the home folder as a parameter.

- [x] C1 `lok_bridge.cpp`, CMake, Java declarations; UTF-8 bytes both ways; the build passes without the payload.
- [x] C2 `EditService` in `:edit`, AIDL, the thread with priorities, tile pool in `SharedMemory`.
- [x] C3 `OfficeSession`, `OfficeEvent` with parsers of all payloads, `UnoCatalog` from the table in `plan.md`.
- [x] C4 The seven demands of `plan.md`; password; death of the process as `died`; save with a check.
- [x] C5 **Gate** passed on 31.12 (numbers in `docs/PLAN.md`). A debug-only activity on the owner's phone: open docx, xlsx, pptx, type 30 letters, save, reopen. Write
  down in `status.md`: opening time, key to painted tile (median, 95%), memory (`dumpsys meminfo`), and whether the
  process survives 5 minutes in the background. Median over 150 ms or a crash: stop wave 3 and report.

## D. PDF

Files: `edit/pdf/`, `strings_edit_pdf.xml`, `res/xml/` backup rules for signatures; two hooks in `viewer/pdf/PagesView.kt`
as described in `plan.md`. Screens: PdfEdit … PdfPagesDel.

- [x] D1 `PdfModel`, operations, undo; the overlay on `PagesState`; one finger draws, two scroll.
- [x] D2 Marker, underline, strike-out by text; pen with three widths; eraser.
- [x] D3 `PdfWriter`: marks with appearances, incremental saving, own font. Then «Сохранить» works: show it to the owner.
- [x] D4 Signature: drawing, keeping, placing, moving, resizing.
- [x] D5 Text box, note.
- [x] D6 Form fields and check boxes, moving to the next field from the keyboard.
- [x] D7 Pages: turn, delete, reorder, add from a file, save apart; the viewer reopens the result.
- [x] D8 Marks already in the file: read, erase. Signed and encrypted files: warning, copy only.

## E. Office canvas

Files: `edit/office/`, `strings_edit_office.xml`.

- [x] E1 `OfficeCanvas`: tiles, cache, scrolling, flings, zoom, night sheet. Seen on the phone (S23+, debug): docx, xlsx,
  pptx open, scroll, take typing and save. Not tried there: pinch, clipboard, dragging handles and objects, night sheet,
  a password file.
- [x] E2 Cursor, selection, handles, loupe, context menu, clipboard (plain text and HTML both ways).
- [ ] E3 `officeKeyboard`: composition, deletion, suggestions; checked with Gboard and Samsung's keyboard. Gboard typing
  seen on the phone; Samsung's keyboard not tried.
- [x] E4 `reveal`: the edited line stays above the bars and the keyboard.
- [x] E5 `ObjectFrame` glued to the engine: move, resize, turn, guides with a pull of 4 dp.
- [x] E6 `OfficeEditor`: the common half of F, G, H (open, write, undo, failure, checks before editing). Debug builds
  have it as a plain editor without tools (`PlainOfficeEditors`), to try the canvas.

## F. Word

Files: `edit/word/`, `strings_edit_word.xml`. Screens: WordEdit … WordNightNoKb.

- [x] F1 Typing, the tool bar with states from the engine. Show it to the owner. Not yet seen on a device.
- [x] F2 Panels «Текст» and «Абзац»; styles by name, fonts of the document and of the phone. Not yet seen on a device.
- [x] F3 Insert: picture, table, link, page break. Tools inside a table. Not yet seen on a device.
- [x] F4 Find and replace. Not yet seen on a device.

## G. Excel

Files: `edit/sheet/`, `strings_edit_sheet.xml`, `assets/edit/functions-ru.tsv` with the script that makes it. Screens:
XlEdit … XlLandKb. G1 and G2 need neither C nor E.

- [x] G1 `Formulas`: names both ways, ranges, brackets, hints, errors in words.
- [x] G2 Formula bar and the keypad, normal and number, coloured ranges, addresses by tapping.
- [x] G3 Grid: heads, frozen panes, cell and range selection, sum and average, fill handle.
- [x] G4 Input through `EnterString`; show it to the owner.
- [x] G5 Format panel, rows and columns, sort and filter, sheets. Merging several filled cells opens a dialog that the
  session closes, so nothing happens: clear the other cells first (`SheetCells.clear`).
- [x] G6 Landscape with the panel at the side.

## H. Slides

Files: `edit/slides/`, `strings_edit_slides.xml`. Screens: SlEdit … SlLandKb.

- [x] H1 Slide, thumbnails, text editing. Show it to the owner.
- [x] H2 Objects: select, move, resize, turn, layers, copy, delete, look; insert text, picture, shapes.
- [x] H3 Slides: add, duplicate, delete, reorder by dragging.
- [x] H4 Notes: engine's notes mode, shown as our text field under the slide.
- [x] H5 Landscape. H1-H5 by code and a clean build; the engine's side tried in the Linux probe, not yet seen on a device.

## I. New files

Files: `edit/create/`, `strings_edit_create.xml`, `assets/edit/new.*`, one call in `library/LibraryScreen.kt` after A5 is
merged. Screens: LibPlus, LibNew.

- [x] I1 «+» and the menu (note and text file now; the Office kinds appear with their editors). Not yet seen on a device.
- [x] I2 Empty docx, xlsx, pptx as assets, made by the probe's engine and opened in Microsoft Office on the PC.

## J. Finish

- [ ] J1 Both themes, night sheet, landscape, large font, TalkBack labels, a walk through all editing screens of the design.
- [ ] J2 The owner's real files; each lost thing goes to the table in `spec.md` and into the check before editing.
- [ ] J3 Files saved by Folio opened in Microsoft Office (it is installed on the PC).
- [ ] J4 `docs/PLAN.md`: stage 10 closed; `docs/research.md`: the engine choices.

## Stage 11: tests of all this (not now)

- [ ] T1 `SaveStore` on the JVM and a device: a kill, a full disk and an exception at every step; the original is always one
  of the two complete versions. Provider that cuts the write, that lies about its size, that refuses the grant.
- [ ] T2 Conflict: size same and time different, content same and time different, file gone, file renamed.
- [ ] T3 Drafts: recovery, several drafts, a broken draft, a new format of `meta.json`, cleaning.
- [ ] T4 `FileCheck`: empty, truncated, wrong format. Record's key after a save, a copy, a new file.
- [ ] T5 Text: UTF-8 with and without mark, UTF-16, windows-1251, CR LF, mixed endings, no last line end, empty file:
  only the edited line differs.
- [ ] T6 `Formulas`: every name both ways, names inside strings, sheet names with spaces, unfinished formulas, errors.
- [ ] T7 `OfficeEvent` parsers on payloads recorded by the probe, broken and empty ones.
- [ ] T8 `PdfModel`: each operation and its undo; `PdfWriter`: prefix unchanged, Cyrillic and Ukrainian, turned pages, crop
  boxes, encrypted, signed, 1000 pages.
- [ ] T9 Engine on a device: open, type, undo, save and reopen for each format; stale lock; the killed process; a password.
- [ ] T10 Round trip with a set of files made by Microsoft Office: list of parts and tags before and after, as in the probe.
- [ ] T11 Keyboard: composition, replaced word, deletion of emoji, fast typing while a draft is being written.
- [ ] T12 Screenshots of the shell components in both themes; the four scenarios of the design on a device.
- [ ] T13 Mutation check of `SaveStore`, `Drafts`, `Formulas`, `TextFile`, `PdfWriter`.
