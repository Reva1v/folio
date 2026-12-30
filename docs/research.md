# Research, 2026-12-30

Repository facts come from the GitHub API on this date; feature and size claims come from the projects'
READMEs and were not tested by us.

## Existing projects

| Project | Stars | License | APK | Engine | Use for us |
|---|---|---|---|---|---|
| [Gander](https://github.com/mokshablr/gander) | 1565 | MIT | 5 MB | pdf.js, docx-preview, SheetJS, PPTXjs in a sandboxed WebView; own DOC/ODT/RTF/EPUB readers | **Donor** of the web viewers |
| [Artefact](https://github.com/ArtefactApp/Artefact) | 1203 | MIT or Apache-2.0 | 100 MB arm64 | Rust engine, Compose, glass interface, editing | Interface ideas; too large to adopt |
| [OpenDocument.droid](https://github.com/opendocument-app/OpenDocument.droid) | 557 | MPL-2.0 | not checked | C++ to HTML, `odr-core-android` on Maven Central | Spare engine |
| [Fadocx](https://github.com/anonfaded/Fadocx) | 121 | GPL-3.0 | 348 MB | Flutter + LibreOfficeKit | GPL: do not copy code |
| [JZOfficeKit](https://github.com/donglua/JZOfficeKit) | 4 | Apache-2.0 | AAR 1.3 MB | Rust + Canvas | Young; spare engine |
| [Documents Viewer](https://github.com/aminechraibi/Documents-Viewer-Android) | 1 | none | 7 MB | Compose + the same JS libraries | No license: do not copy code |
| [office2pdf](https://github.com/ibrahimGhailani/office2pdf-libreoffice) | 0 | Apache-2.0 / MPL-2.0 | AAR 78 MB | LibreOfficeKit to PDF, isolated process | Base for «Точный вид»; not on Maven Central, build it ourselves |

## Engines

- **PDF:** `androidx.pdf` 1.0.0-beta01 (2026-08-26): search, selection across pages, minSdk 28. Its Compose
  `PdfViewer` is still `@ExperimentalPdfApi`. Compose use needs AGP 9.2+. Fallback: Gander's pdf.js.
- **DOCX in JS:** docx-preview is the usual choice; pages break only where the file records a break.
- **PPTX in JS:** the weakest spot, no library matches PowerPoint. Candidate to replace PPTXjs:
  [office-kit/pptx](https://github.com/office-kit/pptx) (MIT).
- **LibreOfficeKit:** desktop layout engine; about 80 MB per ABI, arm64 only.

## Android constraints

- All-files access (`MANAGE_EXTERNAL_STORAGE`) is needed for a library of every file; Google Play restricts
  it, which does not concern a sideloaded app.
- [Developer verification](https://developer.android.com/developer-verification/guides) goes global in 2027.
  ADB installs keep working; a free limited distribution account covers up to 20 devices.

## Stack check for speed, 2026-12-30

Vendor numbers, not ours. Our own measurements on the owner's phone belong to stage 5.

| Part | Evidence | What we do |
|---|---|---|
| Compose | [Google's benchmark](https://developer.android.com/develop/ui/compose/performance/herobenchmark), Compose 1.13: 0% excess jank against Views on a lazy image grid; cold start 148 ms against 153 ms; scroll frame 3.5 ms against 3.1 ms. No independent 2026 benchmark found | R8 full mode and a baseline profile in release; judge speed on release builds only |
| Haze | [Performance page](https://chrisbanes.github.io/haze/latest/performance/): cost depends on area and changing background | Blur on bars and sheets only, `HazePerformanceMode.Performance`, never over an open document's whole area |
| `androidx.pdf` | [Release notes](https://developer.android.com/jetpack/androidx/releases/pdf) of the first alphas: slow on files over 250 MB; no fix recorded | Test a large file; fall back to pdf.js |
| SheetJS | [Out of memory on workbooks of tens of MB](https://github.com/SheetJS/sheetjs/issues/1295) | Handle `onRenderProcessGone`, warn before opening a very large workbook |
| Thumbnails | Rendering a page per card is the heaviest part of the library screen | One at a time in the background, small, cached on disk |
