# Plan 003: editing

Evidence for every choice is in `research.md`. "Checked" there means run by us; the engine has not been run in editing
on a phone yet, so task C5 is a gate for all Office packages.

## Engines

| Format | Engine | Surface |
|---|---|---|
| Word, slides | LibreOfficeKit 26.2.7.3, already in `:exact`, live editing | our Compose canvas over its tiles |
| Excel | the same | the same canvas; input, formula bar and keypad are ours, the engine gets finished values |
| PDF | PdfBox-Android 2.0.27.0 (Apache-2.0) writes | our Compose overlay on the PDF viewer; `androidx.pdf` shows the page and gives text bounds and form fields |
| Markdown, text, csv | none | Compose `BasicTextField(TextFieldState)` |

## Modules and packages

```
:app   app.folio.edit            shell: EditActivity parts, bars, sheets, save, drafts, tools, tokens    (package A)
       app.folio.edit.text       text and Markdown                                                      (B)
       app.folio.edit.pdf        PDF                                                                    (D)
       app.folio.edit.office     tile canvas, selection, handles, loupe, keyboard, session glue         (E)
       app.folio.edit.word       Word tools and panels                                                  (F)
       app.folio.edit.sheet      grid, formula bar, keypad, formulas                                    (G)
       app.folio.edit.slides     objects, thumbnails, notes                                             (H)
       app.folio.edit.create     new files                                                              (I)
:exact app.folio.exact.edit      engine for editing: service, session, native bridge                    (C)
```

Each package owns its folder, its strings file (`values/strings_edit_<package>.xml`) and nothing else. Dependencies:
B, D, I use A. E uses A and C. F, G, H use A, C, E. Nobody imports from a sibling (F, G, H) package.

## Shell and editors (`app.folio.edit`, package A)

```kotlin
/** One open file being edited. Created for one opening, used from the main thread. */
interface Editor {
    val state: EditorState

    /** Opens a private copy of the file. The editor may write to [work] and beside it, never anywhere else. */
    suspend fun open(work: File)

    /** Writes the whole document in [work]'s format to [target], a new file. Throws [EditException]. Editing goes on meanwhile. */
    suspend fun write(target: File)

    fun undo()
    fun redo()

    /** Back was pressed: closes a panel, a selection, a mode. False when there is nothing left to close. */
    fun back(): Boolean = false

    /** Entries of the menu above the common ones («Сохранить копию», «Тёмный лист», «Свойства файла»). */
    fun menu(): List<EditMenuItem> = emptyList()

    /** The document, under the bars. [room] is what the bars and the keyboard cover. */
    @Composable fun Document(room: PaddingValues, night: Boolean, modifier: Modifier)

    /** What stands at the bottom: tools, and a panel in the keyboard's place. */
    @Composable fun Tools()

    suspend fun close()
}

/** Observable, written by the editor, read by the shell. */
class EditorState {
    var loading by mutableStateOf(true)
    var info by mutableStateOf("")                 // «DOCX · 2,4 МБ»
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    /** Grows with every change, also with undo. The shell compares it with the saved and drafted ones. */
    var revision by mutableLongStateOf(0)
    var failure by mutableStateOf<EditFailure?>(null)
    /** What [say] asked to show. The shell sets it back to null when the message has gone. */
    var message by mutableStateOf<EditMessage?>(null)
    /** «Страница 3 удалена» with «Отменить», which calls undo(). */
    fun say(text: String, undo: Boolean = false)
}

/** A new object for every call, so that the same words said twice are shown twice. */
class EditMessage(val text: String, val undo: Boolean)

/** [title] is a string resource. */
class EditMenuItem(val icon: ImageVector, val title: Int, val danger: Boolean = false, val run: () -> Unit)

/** One finger drawing or selecting instead of scrolling (PDF overlay, office canvas). Points are pixels of the surface. */
interface DragHandler {
    fun move(at: Offset)
    fun end()                          // the finger left the screen
    fun cancel()                       // a second finger came: take back what move did
}

enum class EditFailure { ENGINE_DIED, MEMORY, DAMAGED, PASSWORD, UNAVAILABLE }
class EditException(val failure: EditFailure, cause: Throwable? = null) : Exception(cause)

/** Knows a kind of files before anything is opened. One object per package, listed in [Editors]. */
interface EditorFactory {
    fun edits(name: String, format: Format): Boolean
    /** Reads [file] quickly, off the main thread. Runs before editing starts. */
    suspend fun check(context: Context, file: File): Precheck
    fun create(host: EditHost): Editor
}

class Precheck(val complex: List<ComplexPart> = emptyList(), val copyOnly: CopyReason? = null, val refuse: Int? = null)
class ComplexPart(val icon: ImageVector, val name: Int, val count: Int)
enum class CopyReason { READ_ONLY, PASSWORD, GUESSED_ENCODING, FORMAT_NOT_WRITABLE, MACROS }

/** What the shell gives an editor. */
interface EditHost {
    val context: Context
    val scope: CoroutineScope          // cancelled on close
    val file: OpenedFile
    suspend fun pickImage(): File?     // the system photo picker, copied into the draft folder
    suspend fun pickFile(vararg mimes: String): Uri?
    /** Saves a file the editor made (pages of a PDF) through the copy sheet. */
    suspend fun saveAside(file: File, name: String): Boolean
}

object Editors { fun of(name: String, format: Format): EditorFactory? }
```

`Editors` lists the factories of B, D, F, G, H: `text/TextEditors`, `pdf/PdfEditors`, `word/WordEditors`,
`sheet/SheetEditors`, `slides/SlidesEditors`. Package A creates each factory file as a stub whose `edits` returns false;
from then on the file belongs to its package. So nobody edits a common list.

**Shared components (A), as in `EditComp` and `EditMotion`:** `EditTopBar`, `SaveState`, `ToolBar`, `ToolButton`,
`ToolPanel` (in the keyboard's place, the keyboard's height), `Palette`, `Stepper`, `ContextMenuBar`, `UndoMessage`,
`ActionSheet`, `SelectionHandle`, `Loupe`, `ObjectFrame`, `EditHint`. Icons and tokens are in `app.folio.ui` and are all
there already, so that nobody else adds any: every symbol of the design in `Icons`, the bars' colours in `Folio`
(`accentLine`, `keyboard`, `key`, `keyDim`, `saved`), document colours and sizes in `EditTokens`/`EditSizes`, durations
in `Motion`. Colours offered to the user (text, marker, fill) belong to the package that offers them. Tools stand above the keyboard with
`WindowInsets.ime`; switching between keyboard and panel keeps the bar still.

**Where it lives:** the editor is a mode of `ViewerActivity`: `viewer` ⇄ `edit` in one `AnimatedContent` (300 / 200 ms).
On entering, the shell passes the page and place; on leaving, the viewer reopens the saved file at the same place. A
configuration change must not recreate the activity while editing (`configChanges` is already set); the shell keeps the
session in a `ViewModel` anyway.

## Saving and recovery (package A, `SaveStore`, `Drafts`)

The original is never opened for writing except in step 5.

1. **Start.** Copy the file to `noBackupFilesDir/drafts/<uuid>/work.<ext>`. Remember its fingerprint: size, modified time,
   SHA-256 (counted while copying). Write `meta.json`: uri, path, name, target kind, fingerprint, time, place.
   `cacheDir` is not used: Android may empty it.
2. **While editing.** When `revision` is ahead of the draft and nothing was typed for 3 s, or 20 s have passed, or the
   activity stops: `editor.write(draft.new)`, check it, rename to `draft.<ext>`, update `meta.json`. If a write took t,
   the next one comes no sooner than 10 t. One write at a time.
3. **Check of a written file** (`FileCheck`): exists, not empty, the format is right (zip with its main part, `%PDF` with
   `%%EOF`, text decodes back). The engine's own "success" is not trusted: it returned success for paths that did not
   exist (`research.md`).
4. **Before replacing.** Compare the original with the fingerprint (size and time, then the hash if they differ). Different:
   sheet `EwCf`. Free space under twice the new size: sheet `EwNs` with the missing amount.
5. **Replace**, by target:
   - `OnPhone(path)`: write `.<name>.folio-<uuid>` in the same folder, `fsync`, rename over the original (atomic on one
     volume), `fsync` the folder, `MediaScannerConnection.scanFile`. A volume that refuses the rename (some SD cards):
     treat as `Provider`.
   - `Provider(uri)`: another app's `content://`, only if we hold the write grant (`checkUriPermission`) and, for a document
     uri, it has `FLAG_SUPPORTS_WRITE`. Cannot be atomic. Copy the original to `drafts/<uuid>/before.<ext>`, write through
     `openFileDescriptor(uri, "rwt")`, `fsync`, read back and compare the hash; if it differs or throws, write `before`
     back and show `EwErr`. The draft folder stays until the comparison succeeds. A process killed in between is
     noticed at the next start by `meta.json` (`replacing: true`), and the library offers the draft.
   - `CopyOnly(reason)`: everything else, messengers first. Goes to the copy sheet.
   - `NewFile`: the copy sheet with «Сохранить новый файл».
6. **After.** The `FileRecord` key is name and size, so it changes with every save: move the record to the new key, or the
   file loses its star and place. Delete the draft folder. The viewer reopens the file.

**Copies** go to a folder on the phone by path (all-files access), name «… (копия).ext», never over an existing file: a
number is added. Without the access: the system «create document» picker.

**Recovery.** At start, off the main thread: every draft folder without a live editor and with a `draft.<ext>` newer than
the last save is offered in `LibRec`; «Не сейчас» keeps it, «Удалить черновик» removes it. Folders without a draft are
deleted. An engine crash does not close the editor: the shell shows `EditFailure.ENGINE_DIED`, opens the draft in a new
engine and says how old it is.

**Undo.** Office: the engine's own undo, state from its callbacks. PDF and pages: our list of operations. Text:
`TextFieldState.undoState`. Undo after a save is allowed and makes the file changed again.

## Office engine (`:exact`, `app.folio.exact.edit`, package C)

**Native bridge.** The JNI functions inside the library cover most of editing, but `paste` counts UTF-16 units instead of
bytes and cuts Cyrillic in half, strings with emoji go through `NewStringUTF`, and keyboard composition, moving slides and
load options have no JNI at all. So we add our own bridge: `exact/src/main/cpp/lok_bridge.cpp`, C++ of about 400 lines,
which takes the pointer from `LibreOfficeKit.getLibreOfficeKitHandle()` and calls the C table of `LibreOfficeKit.h`
(MPL-2.0 header, pinned to 26.2.7.3, unchanged, with its licence). It does not link to the library, so the build
without the payload still works. Strings cross as UTF-8 `byte[]`. NDK 28.2 and CMake 3.22.1 are installed on the PC.
Check `nSize` of both tables before use.

**Process.** `EditService` in a process of its own, `:edit`, not `:exact`: a conversion is cancelled by killing its
process. Both need a private profile, so the engine's home is `noBackupFilesDir/edit-engine` (`Engine.install` takes the
folder as a parameter). The app binds with `BIND_IMPORTANT`; the process ends 30 s after the last document closes.
Before starting it, ask the exact view's process to finish if it is idle.

**Threads.** All calls from one thread with a 16 MB stack. The order: input, then commands, then tiles, visible ones first,
then drafts. Painting is requested one tile at a time so that a key never waits for more than one tile.

**Transport.** AIDL. Tiles go through `SharedMemory` buffers (a pool of 512 × 512 × 4), the engine paints straight into them.
The colour order is asked with `getTileMode` and swapped if needed; colours are premultiplied.

```kotlin
package app.folio.exact.edit

/** A document open in the engine. Units are twips (1/1440 inch), parts count from 0. */
class OfficeSession {
    val kind: OfficeKind                                  // TEXT, SHEET, SLIDES
    val events: SharedFlow<OfficeEvent>                   // in the engine's order
    val died: Deferred<OfficeFailure>                     // the process is gone

    suspend fun size(): IntSize
    suspend fun parts(): List<OfficePart>                 // name, visible, hash
    suspend fun pages(): List<IntRect>                    // Word only
    suspend fun setPart(part: Int)

    suspend fun paint(part: Int, area: IntRect, into: Bitmap)
    fun zoom(pixels: Int, twips: Int)
    fun visible(area: IntRect)

    fun tap(at: IntOffset, count: Int = 1)
    fun drag(kind: DragKind, at: IntOffset)               // TEXT_START, TEXT_END, OBJECT_START, OBJECT_END
    fun key(key: OfficeKey, shift: Boolean = false)
    fun type(text: String)
    fun compose(text: String, done: Boolean)
    fun deleteAround(before: Int, after: Int)

    suspend fun run(command: Uno): Boolean                // waits for the engine's answer, false after 10 s
    suspend fun ask(command: String): String?             // getCommandValues, JSON
    suspend fun selected(mime: String = TEXT): ByteArray?
    suspend fun paste(mime: String, data: ByteArray): Boolean
    suspend fun moveParts(parts: List<Int>, before: Int)
    suspend fun setMode(mode: Int)                        // slides: 0 page, 2 notes
    suspend fun save(to: File, format: String)
    fun close()

    companion object {
        suspend fun open(context: Context, file: File, locale: String, password: String? = null): OfficeSession
    }
}

/** Only commands of [UnoCatalog] get to the engine: one that opens a dialog may end the process. */
class Uno(val name: String, val args: Map<String, UnoArg> = emptyMap())

sealed interface OfficeEvent {
    class Dirty(val part: Int, val area: IntRect?) : OfficeEvent       // null: everything
    class Cursor(val area: IntRect, val visible: Boolean) : OfficeEvent
    class Selection(val areas: List<IntRect>, val start: IntRect?, val end: IntRect?) : OfficeEvent
    class Object(val area: IntRect?, val angle: Int, val json: String) : OfficeEvent
    class Cell(val address: String, val area: IntRect) : OfficeEvent
    class Formula(val text: String) : OfficeEvent
    class Shown(val text: String) : OfficeEvent                        // what the current cell displays: «#DIV/0!»
    class CellRange(val area: IntRect?, val fillHandle: IntRect?) : OfficeEvent
    class State(val command: String, val value: String) : OfficeEvent  // ".uno:Bold" to "true"
    class Found(val json: String) : OfficeEvent
    class Size(val size: IntSize) : OfficeEvent
    class Parts(val current: Int) : OfficeEvent
    class Geometry(val part: Int) : OfficeEvent                        // rows or columns changed
    class Message(val text: String) : OfficeEvent                      // the engine complains
}
```

**What the engine demands** (found by the probe, easy to lose days on):

1. `setOptionalFeatures` must include `PART_IN_INVALIDATION` (4). Without it version 26.2.7 never reports a changed area,
   because it looks the painted tiles up under another part number.
2. Changed areas are reported only inside what was painted before: paint first, then expect `Dirty`.
3. The engine puts `.~lock.<name>#` beside the file, and a lock left by a killed process opens the file read-only without
   any error; then typing does nothing. Every opening uses a new file name, locks in the draft folder are deleted first,
   and after opening `.uno:EditDoc=true` is checked.
4. `saveAs` returns success for a folder that did not exist (it creates it). Trust the check of the file.
5. `"success": false` in a command's answer does not mean that it failed: `Color`, `Undo`, `InsertTable` answer so and
   work. Rely on the state and on `Dirty`.
6. Wrong arguments can end the process (a `TransformDialog` with position, size and an absolute angle together did).
   Keep to the argument sets in the table below.
7. Load with `Language=ru-RU` (`documentLoadWithOptions`): decimal comma, «;» between arguments. Function names stay
   English in this build.

**Found while writing package C** (Linux probe, `exact/probe`):

8. Keys, taps, composition and commands are carried out later, on the engine's own thread; paste, selection, tiles and
   saving act at once. Without waiting they change places: in 1-4 of 25 tries a paste landed before the letter typed
   before it, and so did a command. `OpenDocument.settle` sends a harmless command (`ModifiedStatus`) and waits for its
   answer, 0.1-0.4 ms on the PC. So input and commands are one queue in the order of the calls, not two.
9. A composition ends with `LOK_EXT_TEXTINPUT_END` = 2. The first probe used 1, which does nothing.
10. `setPartMode` takes 1 for notes, `getEditMode` and tiles say 2. `setMode(0 or 2)` of the session hides this.
11. `moveSelectedParts(n)` puts slides after n, so `moveParts(before)` sends `before - 1`.
12. An open chart (double tap) takes every command and answers none, so `run` returns false after 10 s: leave the chart
    with `ESCAPE`. Dialogs that the engine opens are closed at once.
13. A document opened with a password is saved without it.
14. The displayed value of a cell has no callback. The session reads it (about 1 ms on the PC) after the cell changes and
    after every command, and sends `Shown`, not while a range is selected or a cell is being typed in.
15. On Android, Word keeps typed letters (`type`) in a buffer for up to 20 ms while any event waits in its queue; saving,
    pasting, commands and composition do not look there. Letters typed right before saving were missing from the file, and
    «аб» typed before «вг» pasted became «вгаб». On the PC the buffer is emptied at once, so only the phone shows it. The
    session now sends the key 0 after typed letters, which empties the buffer and does nothing else
    (`OpenDocument.flushTyped`, `exact/probe/typed_buffer.py`). The gate step «order» covers it.
16. The F-Droid APK has no data of liblangtag. Without `share/liblangtag` in the engine's data directory every tag such
    as `ru-RU` is refused and `Language=` is silently ignored: «$», decimal point, month first. `fetch-payload.ps1` adds
    the data. The Linux build brings its own, so the probe never showed this.
17. A paste into a locked cell or into a part of an array formula opens a dialog inside `paste`: the engine stops for
    good, the dialog cannot be closed. Money's format is learned by a paste, so only into an empty cell past the data and
    never on a protected sheet (`edit/sheet/Money.kt`, also how a format gets its number for `NumberFormatValue`, which
    takes a `long`, not an `unsigned long`).

`OfficeFailure`: `ENGINE_DIED`, `MEMORY`, `DAMAGED`, `PASSWORD`, `UNAVAILABLE` as in `EditFailure`, and `READ_ONLY` (the
document is protected against changes), `NOT_SAVED` (the document is still open).

Cells, tried with `EnterString`: an empty value clears the cell; add-in functions work by their English names (`WORKDAY`,
`NETWORKDAYS`, `EDATE`, `EOMONTH`, `CONVERT`); `TRUE` without brackets is `#NAME?`, `TRUE()` works; another sheet is
`=Sheet.B2`, while `=Sheet!B2` and `='Sheet'!B2` are `#NAME?`; `01.02.2026` and `10%` are read as numbers.

### Commands known to work

See the table at the end of this file. Everything not marked there is to be tried in `probe/` first.

## Office surface (`app.folio.edit.office`, package E)

```kotlin
class OfficeCanvasState(val session: OfficeSession) {
    var zoom: Float; val offset: Offset               // pixels per twip
    val cursor: IntRect?; val selection: ...; val target: ObjectTarget?
    fun toDocument(at: Offset): IntOffset
    fun toScreen(area: IntRect): Rect
    suspend fun reveal(area: IntRect, room: PaddingValues)
    fun state(command: String): String?               // last value, observable
}

@Composable fun OfficeCanvas(
    canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, gestures: OfficeGestures,
    modifier: Modifier, over: DrawScope.() -> Unit = {},
)
/** Taps, holds and drags after scrolling and pinching took theirs. Word, Excel and slides differ here. */
interface OfficeGestures { fun tap(at: IntOffset, count: Int); fun hold(at: IntOffset); fun drag(start: Offset): DragHandler? }

@Composable fun Modifier.officeKeyboard(session: OfficeSession, on: Boolean): Modifier
```

- Scrolling and flings reuse the approach of `viewer/pdf/PagesState` (own code, do not import it: the PDF session changes
  it). Tiles 512 px at the zoom of the end of a gesture, stretched meanwhile; the screen plus one row around; the old tile
  stays until the new one is ready. Cache by memory, 96 MB.
- The cursor, selection, handles, loupe and frames are drawn by Compose, from events, so they move at once.
- Night sheet: colour matrix over the tiles only.
- Keyboard: `PlatformTextInputModifierNode` with our `InputConnection`. `setComposingText` → `compose(text, false)`,
  `commitText` → `compose(text, true)`, `deleteSurroundingText` → `deleteAround`. The connection keeps a mirror of the
  text around the cursor for autocorrection; the mirror is reset from the engine after every cursor jump. If the mirror
  proves unreliable, the fallback is an empty context, which only costs suggestions.

**Excel** draws its own column and row heads and frozen panes from `.uno:SheetGeometryData`; the engine gives tiles of the
cells. Input goes through our formula bar (`TextFieldState`) and reaches the engine as one `EnterString`, so typing speed
does not depend on the engine and undo works per cell. `Formulas.kt` translates function names both ways from a table
generated from LibreOffice's own Russian translation (MPL-2.0, `assets/edit/functions-ru.tsv`), finds ranges for
colouring, closes brackets, and gives hints.

## PDF (`app.folio.edit.pdf`, package D)

Our model is the truth while editing, in page points from the top left:

```kotlin
class PdfModel(val pages: List<PdfPageRef>, val marks: List<PdfMark>, val fields: Map<String, String>)
class PdfPageRef(val id: Int, val source: Int, val index: Int, val turn: Int)   // source: 0 this file, 1.. added files
sealed interface PdfMark { val id: Int; val page: Int }
// TextMark(kind, quads, colour), Ink(strokes, colour, width), TextBox(area, text, colour, size), Note(at, text),
// Signature(area, strokes, colour)
sealed interface PdfOp { fun apply(m: PdfModel): PdfModel }                     // undo keeps the previous model
```

- **Overlay contract with the viewer.** Two small additions to `viewer/pdf`, made in the PDF session or at the merge:
  `PagesView(…, over: DrawScope.(page: Int, corner: Offset, scale: Float) -> Unit)` drawn after each page and inside the
  night filter, and `PagesActions.drag: ((down: Offset) -> DragHandler?)?`: when it returns a handler, one finger draws
  and two fingers scroll and zoom. `PagesState.pointAt` and `scale` are already there. The editor builds its own
  `PagesState` on the working copy.
- Text under the finger: `PdfDocument.getSelectionBounds`, as the viewer's `textBetween` does. Fields:
  `getFormWidgetInfos`; on phones without that extension, PdfBox reads them.
- **Writing.** `PdfWriter` applies the model to `work.pdf` with PdfBox. Marks and fields only: `saveIncremental`, the
  original bytes stay first in the file. Pages changed: full `save`. `MemoryUsageSetting.setupTempFileOnly`, off the main
  thread, `PDFBoxResourceLoader.init` once.
- Marks are standard annotations with appearance streams, so every program shows them. Free text, signatures and fields use
  the app's `onest.ttf`, embedded: PDF's own Helvetica has no Cyrillic. Marks carry `NM = folio-…`; opening a file reads
  back highlights, underlines, ink, notes and ours, so they can be erased.
- Signatures: strokes in `filesDir/signatures/*.json`, never leaves the phone, excluded from backup.
- A signed file (`/ByteRange`): warn before page changes. An encrypted one: a copy only.

## Text (`app.folio.edit.text`, package B)

`TextFile` keeps encoding (reuse `viewer/web/TextEncoding`), byte order mark and line endings; `write` puts them back. Mixed
line endings are kept line by line. Preview of Markdown is the existing web viewer on the unsaved text. Csv goes here.

## Checks before editing (`Precheck`, in F, G, H; helper `ZipParts` in A)

By names in the package: `diagrams/` SmartArt, `embeddings/` in slides, `pivotTables/`, `slicers/`, `vbaProject.bin`,
`activeX/`, `media/` video, `_xmlsignatures/`, `extLst` with sparklines, `xl/charts/`, `xl/threadedComments/`; in slides
`p14:section` (sections) and `a:tableStyleId` (table styles). Counted, not parsed, under 100 ms.

## Risks

| Risk | What we do |
|---|---|
| Editing with this engine was never run by us on arm64 | Gate C5 on the owner's phone before F, G, H start; LibreOffice's own Android app edits with the same library, in an "experimental" mode |
| Android kills the engine or the phone is short of memory (208-290 MB measured on Linux) | a process of its own, drafts, reopening from the draft |
| Autocorrection and suggestions of keyboards | mirror of the text, fallback without context; check Gboard and Samsung |
| An Office file changes more than the owner expects | `EwCx` before editing, a copy as the first button; the list in `spec.md` |
| PdfBox-Android has had no release since January 2023 | it is only our writer, behind `PdfWriter`; the original bytes stay; Apache-2.0 lets us fix it |
| `androidx.pdf` is beta | we use only what the viewer already uses |
| The PDF viewer changes under us | D touches it only through the two hooks above |

## Command table

Seen working in the probe with this very version (Linux build). Arguments as in LibreOfficeKit: `{"Name":{"type":…,"value":…}}`.
`UnoCatalog` in package C holds these lists; a package that needs another command tries it in `probe/` first, then asks C's
owner (after wave 2: adds it itself, one line).

| Area | Commands |
|---|---|
| All | `Undo`, `Redo`, `SelectAll`, `Delete`; `InsertGraphic` {FileName: string, file URL in the draft folder}; `ExecuteSearch` {SearchItem.SearchString, SearchItem.ReplaceString, SearchItem.Backward, SearchItem.Command: long 0 find, 1 find all, 2 replace, 3 replace all, SearchItem.SearchStartPointX/Y: long, twips, where 0 starts}: 3 is one step of undo; after a find all, 0 goes on only from a start point |
| Letters | `Bold`, `Italic`, `Underline`, `Strikeout`, `Color` {Color: long}, `CharBackColor` {CharBackColor: long} (not `BackColor`, it did nothing), `CharFontName` {CharFontName.FamilyName: string}, `FontHeight` {FontHeight.Height: float} |
| Paragraphs | `LeftPara`, `CenterPara`, `RightPara`, `JustifyPara`, `SpacePara1`, `SpacePara15`, `SpacePara2`, `IncrementIndent`, `DecrementIndent`, `DefaultBullet`, `DefaultNumbering`, `StyleApply` {Style: string, FamilyName: "ParagraphStyles"} with English names («Heading 1», «Standard»), the list comes from `ask(".uno:StyleApply")` |
| Word inserts | `InsertTable` {Columns, Rows: long}, `InsertRowsAfter/Before`, `InsertColumnsAfter/Before`, `DeleteRows`, `DeleteColumns`, `DeleteTable`, `InsertPagebreak`, `SetHyperlink` {Hyperlink.Text, Hyperlink.URL} |
| Cells | `GoToCell` {ToPoint: "B2" or "B2:B10"}, `EnterString` {StringName: string}, `ClearContents`, `AutoFill` {EndCell: "B8"}, `FillDown`, `MergeCells`, `ToggleMergeCells` (over more than one filled cell they ask in a dialog, which is closed: clear the others first), `BackgroundColor` {BackgroundColor: long}, `SetBorderStyle` {OuterBorder, InnerBorder: `[]any` of `BorderLine2`, see `exact/probe/commands.py`} (not `BorderOuter`, it did nothing), `AlignLeft/HorizontalCenter/Right`, `NumberFormatDecimal/Currency/Percent/Date`, `NumberFormatIncDecimals`, `NumberFormatDecDecimals`, `NumberFormatValue` {NumberFormatValue: code} |
| Rows, columns | `InsertRowsBefore`, `InsertRowsAfter`, `InsertColumnsBefore`, `InsertColumnsAfter`, `DeleteRows`, `DeleteColumns`, `HideRow`, `HideColumn`, `ShowRow`, `ShowColumn`, `SortAscending`, `SortDescending`, `DataSort` {ByRows, HasHeader: boolean, Col1: long from 1, Ascending1: boolean}, `DataFilterAutoFilter` |
| Sheets (Index counts from 1) | `Insert` {Name, Index}, `Name` {Name, Index}, `Remove` {Index}, `DuplicateSheet`, `Move` {Copy: "false", UseCurrentDocument: "true", Index: before which}; `Hide` hides the current sheet and ignores its argument, so `setPart` first; `Show` {aTableName} |
| Slides | `InsertPage`, `DuplicatePage`, `DeletePage`, `NotesMode` and back with `setMode(0)`; order: `setPart(the slide)`, then `moveSelectedParts(position)`: the current slide always moves too; undone by `Undo`; `AssignLayout` {WhatLayout: long 0 title, 1 title and content, 3 two contents, 19 title only, 20 blank}. Notes: `OfficeSession.notes`/`setNotes` (`exact/probe/notes.py`); `presentation()` has them without line breaks |
| Objects | `Text?CreateDirectly:bool=true`, `Line?CreateDirectly:bool=true`, `BasicShapes.rectangle`, `BasicShapes.ellipse`, `ArrowShapes.right-arrow` with {CreateDirectly: "true"}; `FillColor`, `XLineColor` {same name: long, -1 none}; `Forward`, `Backward`, `BringToFront`, `SendToBack`, `Grow`, `Shrink`, `Copy`, `Paste` (at the same place) |
| Moving objects | drag: `setGraphicSelection(0, from)`, `(1, to)`, a handle of the frame resizes. Exact: `TransformDialog` {TransformPosX, TransformPosY} or with {TransformWidth, TransformHeight}, twips; turning alone: {TransformRotationDeltaAngle: 1/100 degree, TransformRotationX, TransformRotationY}. Never all together |

Search (probe, 369 pages): a «find all» is one piece of work that nothing can stop, 27 000 finds took 27 s; one find takes
7 ms (common letters) to 60 ms (a word met once). `SearchStartPointX/Y` is passed over while something is selected:
send `GoToStartOfDoc` first. A search from a start point does not go round to the start of the document. Replace all of
about 90 000 places leaves no undo step and empties the undo list. A text export (`saveAs` «txt») of a document that
ends with a table never ends.

Speaker notes: emptying the box makes no undo step, see `clearNotes` in `OpenDocument`.

All of them were run once more in package C and their effect seen in the undo list or in the state. `Forward` and
`BringToFront` were run on an object that was already on top. Also in the catalogue: `SubScript`, `SuperScript`,
`ResetAttributes`, `GoToStartOfDoc`, `GoToEndOfDoc`.
