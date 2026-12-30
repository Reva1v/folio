# Status, 2026-12-30

Module `:exact` is written and works on an emulator. The app does not call it yet: stage 7 stays open until the
button «Точный вид» is wired.

## Install the engine

`pwsh exact/fetch-payload.ps1` (arm64-v8a, for the phone); `-Abi arm64-v8a,x86_64` adds the emulator. About 90 MB of
download per ABI, verified by SHA-256.

## Wiring

```kotlin
val pdf: File = ExactView(context).toPdf(uri, name, size) // suspend; throws ExactViewException
// error.reason: ExactViewException.Reason = DAMAGED, PASSWORD, TIMEOUT, MEMORY, UNAVAILABLE
```

The result lies in `cacheDir/exact` and may be removed by a later conversion, so open it at once.

## Verified

Laptop, x86_64 emulator (API 36, 3 GB), release build with R8, through a temporary probe activity (not committed):

- `assembleDebug` and `assembleRelease` pass; with the engine folder removed they still pass.
- docx, doc, rtf, odt: 4 pages each, as in Microsoft Word. pptx, ppt, odp: 3 slides, as in PowerPoint. xlsx, xls,
  ods: 3 pages. Cyrillic and fills look right; Calibri, Arial and Times New Roman became Carlito and Liberation.
- Times: first conversion with engine start 1.8 s, then 0.1-0.9 s; cache hit 53 ms; 1000-page docx (79 KB) 44 s;
  xlsx of 200 000 rows (7.7 MB) 27 s, 4652 pages, 10.6 MB PDF.
- Memory of the engine process (RSS): about 230 MB after a large docx, up to 380 MB on the large xlsx.
- The engine process is gone after 75 s of idleness and after a cancel. `kill -9` during a conversion gives MEMORY,
  `kill -11` gives DAMAGED; the app survives and converts the next file.
- Password: docx, xlsx, pptx give PASSWORD; a docx locked only against changes converts. Broken and random files give
  DAMAGED.
- Release APK: 86.7 MB with the arm64 engine, 167.4 MB with both ABIs, 7.5 MB without the engine. No `INTERNET`
  permission.

## Not checked

- The real phone and arm64 at all (only built).
- TIMEOUT (a very slow document was prepared, not run) and UNAVAILABLE on a device (built, not installed).
- A debug build on a device; a phone with 16 KB pages.
- Whether `useLegacyPackaging` can be dropped (it is on: APK stays small, the engine finds its libraries as files).

## Known problems

- A password protected **.doc** (old Word format) ends the engine process (`SalAbort: 'Unspecified application
  error'`) and is reported as DAMAGED instead of PASSWORD. The app survives. Next step: log whether the password
  callback fires before the abort; if it does, have the service tell the app at once; otherwise read the encryption
  flag of the file header before the engine starts.
- Fonts with no free twin of the same widths (Aptos, the default of new Office documents) are replaced by another
  font, so line breaks can differ.
- F-Droid already suggests LibreOffice 26.8.4.1; 26.2.7.3 is pinned as the version whose layout is known.
