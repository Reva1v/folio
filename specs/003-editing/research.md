# Research 003: engines for editing, 2026-12-30

"Run" = we did it and saw the result. "Source" = read in the code of the pinned version. "Said" = somebody else's words.
Probe scripts: `probe/`, how to start them: the head of `probe/setup.sh`.

## 1. LibreOfficeKit, the engine we already ship: chosen for Word, Excel, slides

### What the bundled library can do

Read from the arm64 `liblo-native-code.so` of the payload with `llvm-nm` and from its data files:

- It exports JNI functions for editing: `paintTileNative`, `postKeyEvent`, `postMouseEvent`, `postUnoCommand`,
  `setTextSelection`, `setGraphicSelection`, `getTextSelection`, `paste`, `getCommandValues`, `setPart`, `saveAs`,
  `bindMessageCallback` and others.
- It has no JNI for keyboard composition, moving slides, load options, painting by part, clipboard, setting the language.
  The C table behind the handle has them all ([LibreOfficeKit.h](https://github.com/LibreOffice/core/blob/libreoffice-26.2.7.3/include/LibreOfficeKit/LibreOfficeKit.h)),
  and `getLibreOfficeKitHandle` returns the pointer to it, so a small bridge of ours reaches everything.
- `services.rdb` registers the exporters for docx, xlsx and pptx, the registry marks these filters `EXPORT`.
- Russian locale data is inside. Russian function names are not: only the `en-US` language pack is there.
- The library's segments are aligned to 16 KB.
- LibreOffice's Android app, from whose APK we take the library, edits with it: its code sends `.uno:Bold`,
  `InsertTable`, `InsertGraphic`, `DeleteRows` and others ([sources](https://github.com/LibreOffice/core/tree/libreoffice-26.2.7.3/android/source/src/java/org/libreoffice)).
  Said by [F-Droid](https://f-droid.org/packages/org.documentfoundation.libreoffice/): editing there is experimental and
  not suited to production use. Its interface is a thin layer; Collabora builds on the same kit.

### Faults in the ready JNI ([lokandroid.cxx](https://github.com/LibreOffice/core/blob/libreoffice-26.2.7.3/desktop/source/lib/lokandroid.cxx))

- Source: `paste` passes `GetStringLength` (UTF-16 units) as the size of UTF-8 data: Cyrillic is cut in half.
- Source: all text returns through `NewStringUTF`, which expects modified UTF-8: an emoji in a document is an error.
- Source: every C string made for a call to load or a password leaks; the callback target is one global.

Hence the bridge. This changes a decision of plan 002 ("no C++ and no NDK"), for editing only.

### The live run

LibreOffice 26.2.7.3 for Linux x86_64, driven through the same C table from Python, in a container with 4 cores of the PC
and 2 GB. This shows behaviour and what a saved file keeps. It does not show speed on the phone.

| What | Result |
|---|---|
| Start, open a 21-page docx | 0.2-1.4 s, 0.5-2.1 s |
| Memory of the process | 208 MB with the docx open, 271-292 MB with other files |
| Key to "this area changed" | median 1.2-2.1 ms, worst 14 ms, 27 of 27 keys |
| Painting a tile 1024 × 512 | median 2.8-5.5 ms; a page 1024 × 1448 23-116 ms |
| Saving docx | 0.03-0.10 s; xlsx of 20 000 rows 0.38 s |
| Cyrillic, «Ї», emoji by paste | correct |
| Keyboard composition (`postWindowExtTextInputEvent`), deleting before the cursor (`removeTextContext`) | correct |
| Selection by double tap, handles by `setTextSelection` | correct, with rectangles and text |
| Replace all, 900 places, one undo | correct |
| Styles, fonts, colours, lists, table, picture, page break | work, their state arrives by callback |
| Cell address, formula, sum and average of a range, fill handle, row and column sizes | arrive by callback or `getCommandValues` |
| `=СУММ(B2:B5)` | `#NAME?`: names must be translated by us. `=SUM(B2;B3)` works, `=SUM(B2,B3)` is Err:501, `1234,56` is a number (`Language=ru-RU`) |
| Slides: add, duplicate, delete, reorder, undo, notes; objects: insert, move, resize, turn | work |
| One set of arguments (`TransformDialog` with position, size and absolute angle) | ended the process |

If the phone is five times slower than the PC, a key still costs about 25-40 ms with its tiles. That is an estimate.

**What a saved file keeps** (files made with python-docx, openpyxl, python-pptx, opened and saved without changes):

- docx: comments, tracked changes, a content control with its name, an equation, a text box, a field, header, picture,
  table all remain. Gone: `webSettings.xml`, `stylesWithEffects.xml`, the preview picture, a custom XML part that nothing
  referred to.
- xlsx: formulas including `XLOOKUP`, `LET`, `IFS`, conditional formats, validation, names, comment, chart, hidden sheet
  remain. The chart gains style parts.
- pptx: transitions, layouts, notes, chart, table remain. Gone: the workbook inside the chart, `tableStyles.xml`,
  printer settings, view settings, theme colour maps of slides (`clrMapOvr`), language-specific fonts of runs.
- Not tried: SmartArt, pivot tables, slicers, sparklines, macros, OLE, video, files made by Microsoft Office itself.
  The saved files were read back by python-pptx, zipfile and the engine; Microsoft Office did not open them.

**Traps found**: the seven points "What the engine demands" in `plan.md`. The two costliest: without
`LOK_FEATURE_PART_IN_INVALIDATION` no changed area is ever reported (seen, and explained by
[init.cxx](https://github.com/LibreOffice/core/blob/libreoffice-26.2.7.3/desktop/source/lib/init.cxx):
`libreOfficeKitViewInvalidateTilesCallback` looks the painted area up under the part `INT_MIN`, `tilePainted` stores it
under the real one), and a stale lock file opens a document read-only without a word.

Licence: MPL-2.0, already shipped. New: our bridge includes the unchanged header, and the table of function names is
generated from the project's translations, both MPL-2.0.

### Still a risk

Editing on arm64 Android, its speed, memory limits, and how Android keyboards behave with our connection. The laptop with
the emulator did not answer (`ssh laptop`: timed out), so nothing was run on Android.

## 2. Editing OOXML directly under the web viewers: rejected

- For: everything untouched stays byte for byte; small; no engine.
- Against: our web viewers are one-way. docx-preview gives HTML with no link to the source runs, and pages break only where
  the file says; SheetJS's free edition loses styles and charts on writing; PPTXjs is the weakest viewer. We would write a
  layout engine, a formula engine and three editors.
- Worth keeping in mind: a patcher that replaces only cell values in the sheet XML would save a workbook with pivot tables
  without loss. Possible later behind the same `Editor.write`.

## 3. PDF

**`androidx.pdf` 1.0.0-beta01** ([releases](https://developer.android.com/jetpack/androidx/releases/pdf),
[EditablePdfDocument](https://developer.android.com/reference/kotlin/androidx/pdf/EditablePdfDocument)): `applyEdit` for
forms is public, `applyEdits` for annotations is experimental. Below it the system knows three annotation types: free
text, highlight, stamp ([PdfAnnotationType](https://developer.android.com/reference/android/graphics/pdf/component/PdfAnnotationType),
Android 16.1 or extension 18). No underline, strike-out, ink as ink, notes, and nothing for pages. Its ready editor is a
Fragment with Google's look. Used for showing, text bounds and finding fields only.

**PdfBox-Android 2.0.27.0** ([repository](https://github.com/TomRoush/PdfBox-Android), Apache-2.0, AAR 3.3 MB plus Bouncy
Castle): chosen for writing. Last release January 2023, last commit March 2024, 129 open issues: treat it as finished
software. Run with the desktop PDFBox 2.0.27 that it ports (`probe/PdfProbe.java`):

- highlight, underline, ink, note, a stamp with our own drawing and a form field, saved with `saveIncremental`: the
  original bytes are the unchanged beginning of the new file; 0.2-0.25 s; all of it is visible when rendered;
- a Cyrillic value in a field fails with the field's Helvetica and works with the app's `onest.ttf`, although that font is
  variable; the same for text in a stamp;
- turning, deleting, moving, importing a page: correct.
- Not run: the Android port itself, encrypted and signed files, large files.

**pdfium with our own JNI** (BSD-3): could do all of it and is what the system uses inside, but it needs a library of ours
per ABI and has no incremental save as convenient. A spare.

**LibreOffice for PDF**: rejected, it turns the page into drawing objects and writes a different file.

## 4. Text and Markdown

Compose `BasicTextField` with `TextFieldState` has selection, undo and keyboard support. One field lays out the whole
text, so very large files stay for reading; the limit of 2 MB in the spec is a guess to be checked on the phone.

## 5. Keyboard in a canvas

[`PlatformTextInputModifierNode`](https://developer.android.com/reference/kotlin/androidx/compose/ui/platform/PlatformTextInputModifierNode)
(Compose 1.6+) lets a canvas own an `InputConnection`. LibreOffice's Android app sends only key events, so words chosen
from suggestions are its weak spot; we send composition instead.

## Off limits

Fadocx (GPL-3.0) and Documents-Viewer-Android (no licence): their code was not opened.
