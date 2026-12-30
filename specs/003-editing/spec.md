# Spec 003: editing (stage 10)

The owner fixes a file on the phone, often with one hand and the keyboard open: a typo in a thesis, a number in a
budget, a signature on a contract, a slide before a talk. Folio stays a reader: a file opens for reading, editing is
switched on by the pencil, and the original does not change until the owner saves.

The approved design is `docs/design/editing/` (`canvas.json` lists all screens). Where this spec and the design differ,
the design decides how a thing looks, this spec decides what it does. Engines, interfaces, saving: `plan.md`.

## User stories, by priority

### US1 (P1). Edit safely, whatever the format

The pencil in the viewer turns the bars into the editing bars: «Готово», undo, redo, menu, and the state «Сохранено /
Есть изменения / Сохраняю / Не сохранено».

1. Given an unchanged file, when I tap «Готово», then I am back in the viewer and the file was not written.
2. Given changes, when I tap «Готово» or Back, then the sheet «Сохранить изменения?» offers «Сохранить», «Сохранить
   копию», «Не сохранять»; the last one asks once more (`EwSave`, `EwDis`).
3. Given a file from a messenger that cannot be written, then the pencil opens `EwRo` and only a copy can be saved, with a
   name and a folder (`EwCopy`).
4. Given the process died with changes, when Folio starts, then the library offers to restore the draft (`LibRec`). At
   most the last 20 seconds of typing are lost.
5. Given another app changed the file meanwhile, when I save, then `EwCf` asks which version to keep; nothing is
   overwritten silently.
6. Given too little space or a write error, then the original is intact, the draft is kept, and the sheet offers to
   retry or save a copy (`EwNs`, `EwErr`).
7. Every action that removes something shows a message with «Отменить» for 6 seconds.
8. The first time in each kind of editor a short hint is shown, once.

### US2 (P1). Fix a note or a text file

1. Given a `.md` or a text file, when I edit, then typing, selection, the keyboard and undo work as in any Android text
   field; Markdown has «Текст / Просмотр» and the row of quick symbols.
2. When I save, then only what I typed is different: the encoding, the byte order mark and the line endings stay.
3. Given a file whose encoding was guessed, or a file over 2 MB, then I am told before editing (a guess: only a copy;
   too large: reading only).

### US3 (P1). Sign and mark a PDF

1. Marker, underline and strike-out follow the text I drag over; the pen draws; the eraser removes marks made in Folio
   and, after saving, those that other programs can edit too.
2. A text box and a note stay where I put them and can be moved, changed, deleted.
3. I draw a signature, keep it for later (on this phone only), put it on a page, move and resize it.
4. Form fields and check boxes are filled in place, Cyrillic included.
5. Pages: turn, delete, reorder, add from another PDF, save some as a separate file.
6. When I save marks or a form, then the bytes of the original stay as they were and the changes are appended, so an
   electronic signature that was in the file still covers its own version.

### US4 (P1). Correct a Word document

1. Tap puts the cursor, a second tap selects the word, handles extend the selection, the menu cuts, copies and pastes.
2. Typed text appears at once, in the font of its place, and the page flows as in the exact view.
3. Bold, italic, underline, strike-out, colour, marker, font, size, styles, alignment, line spacing, indent, lists.
4. Insert a picture, a table, a link, a page break; in a table add and delete rows and columns.
5. Find and replace, one or all; «Заменить все» is undone by one tap.

### US5 (P1). Change a budget in Excel

1. A tap selects a cell; the bar shows its address and formula; a second tap or the bar starts input with the number
   pad or the normal keyboard.
2. Formulas are typed with Russian names (СУММ, ЕСЛИ) and «;», with hints; the ranges are coloured in the sheet; a tap
   on a cell while a formula is typed inserts its address.
3. A selected range shows sum and average and can be filled by dragging.
4. Number formats, fill, borders, alignment, merging; insert, delete, hide rows and columns; sort and filter; sheets:
   add, rename, duplicate, move, hide, delete.
5. An error in a cell (#ДЕЛ/0!, #ИМЯ?) is explained in words with «Исправить».

### US6 (P2). Prepare slides

1. Tap an object to select it; move, resize, turn it, with guides; edit its text; colour, fill, order of layers.
2. Insert text, a picture, a rectangle, circle, line, arrow.
3. Slides: add, duplicate, delete, reorder by dragging the thumbnail. Speaker notes are edited under the slide.

### US7 (P2). Start a new file

«+» in the library creates a document, table, presentation or note, opened in editing. It gets a name and a folder at
the first save (`LibNew`, `EwCopy` with «Сохранить новый файл»); before that it exists only as a draft.

### US8 (P3). Landscape, light theme, night sheet

Excel and slides in landscape as designed; all editors in both themes and with the night sheet.

## What each format can and cannot do

The app says these things in words before editing, in the sheet `EwCx`, when the file contains the element.

| Format | Saved as | Kept (checked, see `research.md`) | Changes or is lost |
|---|---|---|---|
| docx | docx | text, styles, tables, pictures, headers, comments, tracked changes, content controls, equations, text boxes, fields | the package is written anew: `webSettings`, `stylesWithEffects`, the preview picture go; fonts that the phone lacks are shown by another font but keep their name; SmartArt becomes a picture or shapes |
| xlsx | xlsx | values, formulas with new functions, formats, charts, conditional formats, validation, names, comments, frozen panes, hidden sheets | written anew; expected to suffer: pivot tables, slicers, sparklines, chart styling |
| pptx | pptx | text, pictures, tables, charts, notes, transitions, layouts | written anew; a chart loses the Excel table inside it, so its data can no longer be edited in PowerPoint; table styles become plain formatting; expected to suffer: SmartArt, complex animation, video |
| docm, xlsm, pptm | a copy without macros is the first choice | not checked | macros may not survive |
| doc, xls, ppt, odt, ods, odp, rtf | the same format | not checked | a copy in the new format is offered beside «Сохранить» |
| xlsb | an xlsx copy | not checked | the engine cannot write xlsb |
| csv | as text, in the text editor | everything | no table editing in this stage |
| pdf | pdf | everything (appended) | after page changes the file is written anew; the text itself is never edited |
| md, txt, code | the same | everything | nothing |

"Expected" means known from the engine's nature or not tried by us; the tests of stage 11 turn it into "checked".

## Rules

- Offline, no new permissions. Pictures come through the system photo picker, files through the system file picker.
- A file with a password: a PDF or Office file opened with its password is edited as a copy only in this stage.
- A signature in a PDF is a drawing, not an electronic signature. The app never calls it that.
- Editing Office files needs the engine in the APK (87 MB). A build without it hides the pencil for them.
- Tap targets from 48 dp, the edited line is never covered by the keyboard, glass on bars only.

## Success criteria

- A letter is on the screen within 100 ms of the key on the owner's phone, in a 100-page document (median; 95% within
  200 ms).
- Entering Office editing takes under 3 s for a usual file, with a loader of our own.
- No sequence of kill, full disk or another app's write loses or damages the original. This one has no exceptions.
- Files saved by Folio open in Microsoft Office without the repair prompt.

## Out of scope

Editing PDF text, electronic signatures, comments and tracked changes as a feature, macros, chart editing, pivot tables,
Word sections and columns, animation, working on one file with other people.
