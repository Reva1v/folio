# Plan 005: previews of Office files

## Choice of engine

| | LibreOffice (in the APK) | Own drawing from XML |
|---|---|---|
| Looks like the document | yes, all formats | sheets: close enough; Word and slides: no |
| Old binary doc, xls, ppt | yes | no |
| Cost | a process of 110-240 MB, 1-2 s cold start | about 30 MB, tens of ms |
| Big sheets | loads the whole book (seconds, hundreds of MB) | reads the first rows and stops |

A mix, by what each is good at:

- **Word and slides: LibreOfficeKit**, one painted tile of the first page or slide. Nothing of ours would look like
  the document, and there is no other way to the binary formats. `ConversionService` was rejected: it turns the whole
  file into a PDF.
- **xlsx, xlsm, xltx, csv: our own grid.** The most common sheets, often long, and the wanted picture is not a page but
  the readable top left corner: a small reader and painter give that at a fraction of the load, without the engine.
- **xls, xlsb, ods: LibreOffice saves them as xlsx**, then the same grid. One look for all sheets, one place for
  "which sheet, from which cell", and no parser of BIFF. Only up to 5 MB.

## Process

`PreviewService` in `:preview` (denied the network in `<processes>`), not `:exact` or `:edit`: those are ended and
bound for their own reasons, and LibreOffice starts once per process. Its engine has folders of its own
(`preview-engine` in noBackupFilesDir, `preview-engine-tmp` in cacheDir), about 15 MB more on disk after the first
Word or slide preview.

It is bound without `BIND_IMPORTANT`, its worker thread has nice 5. Not the background scheduling group: it would keep
the engine on the small cores and the picture would come several times later.

The grid is 480 x 740 pixels, narrower than any card, so cutting it to a card does not cut its sides. A number that
does not fit its column is written up to 28 % smaller before it becomes `###`. Charts, pictures in sheets, table
styles and conditional formatting are not drawn.

## Giving way

Drawing is allowed (`Previewer.allowed`) between `MainActivity.onStart` and `onStop`. `ViewerActivity.onStart`
pauses it too, so it is paused before the viewer's first frame. Pausing kills the `:preview` process: LibreOffice cannot be
interrupted otherwise, and its memory is free at once. A picture that was interrupted is drawn when the library is
back. Nothing else is shared with the viewer, the exact view or the editors: no lock, no folder.

## Limits

| What | Limit |
|---|---|
| Engine start | 40 s (the first one unpacks the engine's data) |
| One file | 8 s |
| Word, slides | 30 MB |
| xlsx, xlsm, xltx | 60 MB |
| xls, xlsb, ods | 5 MB |
| csv | only the first 64 KB are read |
| Cache | 48 MB or 2000 files, the least recently shown go first |
| Engine that does not start | not tried again after two failures, until the app restarts |
| Idle process | ends 4 s after the last picture |

A card waits 250 ms before it asks for drawing, so cards flung past cost nothing. Started drawings are finished and
kept even when their card has left the screen.

## Failures

A marker file beside the pictures, keyed like the picture, so a changed file is tried again. Password files are
recognised from their headers before the engine starts. Markers are not written when the drawing was interrupted, the
engine did not start, or battery saver is on. `Thumbnails.DRAWING` in the key is to be raised when the drawing changes.

The engine gets a copy of the file in the cache (LibreOffice puts a lock file beside what it opens); the grid reads
the original read-only.
