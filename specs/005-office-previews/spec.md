# 005: previews of Office files in the library

Word, Excel and slide files get a small picture of their beginning, as PDF files have. Before, they had one only when
the file carried `docProps/thumbnail.jpeg`, which is rare.

## What is shown

- doc, docx, odt, rtf: the first page.
- xls, xlsx, ods, csv: the top left of the first visible sheet that has a value, from the first used row and column,
  with light grid lines, readable at the card's size. Right-to-left sheets are mirrored.
- ppt, pptx: the first slide that is not hidden. A landscape picture lies on the white card at the top, full width.
- A good `docProps/thumbnail.jpeg` stays the first choice for Word and slides.
- Night mode leaves previews as they are, like PDF previews.

## Rules

1. Opening a file stays instant: drawing happens only while the library is in front; a viewer, an exact view or an
   editor ends the drawing process at once.
2. Scrolling stays smooth: drawing is in the process `:preview` at lowered priority, one file at a time, only for
   cards on screen. The app's process only decodes a JPEG off the main thread.
3. Load: nothing is drawn in battery saver mode; the process ends a few seconds after the last picture.
4. A time limit and a size limit per file. A file that failed, has a password or nothing to show is not tried again
   until its path, size or date changes, also after a restart.
5. The file is never changed and nothing appears beside it.
6. The cache on disk is limited.

Without a picture the card keeps the format's own drawing.
