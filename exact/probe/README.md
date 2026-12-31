# Probe of package C

Python scripts for LibreOffice 26.2.7.3 on Linux, in addition to `specs/003-editing/probe`. Copy them beside its
`lok.py` and start them as `setup.sh` there describes. They run on a PC and never get into the app.

`lok.py` there and `word.py` end a composition with type 1 (`LOK_EXT_TEXTINPUT_POS`), which does nothing: the end is 2.

## Previews of the library (specs/005)

`preview.py <folder>` makes documents of every kind, paints their first page or slide as the app does, tries password
files and saves the other spreadsheets as xlsx. It needs an empty folder: a second run stops at the lock files left by
the password-protected `.doc`, which ends the engine.

`Readers.kt` runs the readers of `app.folio.exact.preview` on a PC: what kind of preview each file gets and what the
grid of a table holds. Compile it with `kotlinc` together with `Grid.kt`, `XlsxReader.kt`, `CsvReader.kt`,
`CellFormat.kt`, `Colors.kt` and `Sources.kt`, then `java -cp <jar and stdlib> ReadersKt <files>`.
