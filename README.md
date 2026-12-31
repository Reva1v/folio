<div align="center">

<img src="docs/readme/icon.svg" width="96" height="96" alt="Folio">

# Folio

**A fast viewer and editor of documents for Android 12+.**

PDF, Word, Excel, PowerPoint, Markdown and text files open on the phone itself; a LibreOffice engine builds the exact view.

**English** · [Українська](README.uk.md) · [Русский](README.ru.md)

[![Download](https://img.shields.io/badge/Download-Releases-F0912B?logo=github&logoColor=white)](https://github.com/Reva1v/folio/releases)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)
[![Licence](https://img.shields.io/badge/Licence-MIT-blue)](LICENSE)

</div>

---

## Features

| | |
|---|---|
| 📚 **All documents in one place** | Every document on the phone with a picture of its first page, with folders, search by name, recent files, favourites, sorting, grid or list. Rename, share, move to the trash. |
| 📖 **Comfortable reading** | Zoom, find in the document, table of contents, page strip and page grid, return to where you stopped. |
| 🎯 **Exact view** | Word documents, spreadsheets and presentations laid out by LibreOffice, closer to what you see on a computer. |
| ✏️ **Text and Markdown editing** | Edit notes, code and CSV as text, with a Markdown preview. Encoding and line endings stay as they were. |
| 🖊️ **PDF marks and signature** | Highlight, underline, strike out, draw, add text boxes and notes, sign, fill in forms. |
| 📝 **Word, Excel and PowerPoint editing** | Text, styles, lists, tables and find and replace in documents; cells, formulas, formats, sorting and rows in spreadsheets; text, shapes, pictures and notes on slides. |
| 🗂️ **PDF pages** | Turn, delete, reorder, add pages from another PDF, save some as a separate file. |
| 🛟 **Drafts** | Editing starts with the pencil, and the original does not change until you save. Unsaved work is kept as a draft. |
| 🌙 **Look** | Dark, light or system theme, five accent colours, night mode for documents. |

The interface is in Russian only.

## Formats

| Kind | Extensions |
|---|---|
| PDF | `pdf` |
| Word and text documents | `docx`, `docm`, `dotx`, `doc`, `dot`, `odt`, `ott`, `fodt`, `rtf` |
| Spreadsheets | `xlsx`, `xlsm`, `xlsb`, `xltx`, `xls`, `ods`, `csv` |
| Presentations | `pptx`, `pptm`, `ppsx`, `potx`, `ppt`, `pps`, `pot` |
| Books | `epub` |
| Markdown | `md`, `markdown` |
| Web pages | `html`, `htm` |
| Text and code | `txt`, `log`, `json`, `xml`, `yaml`, `yml`, `toml`, `ini`, `cfg`, `conf`, `properties`, `gradle`, `kt`, `java`, `py`, `js`, `ts`, `css`, `sh`, `c`, `cpp`, `h`, `hpp`, `rs`, `go`, `rb`, `php`, `sql`, `swift`, `dart`, `tex`, `srt`, `vtt`, `nfo` |
| Images | `jpg`, `jpeg`, `png`, `webp`, `bmp`, `gif`, `svg`, `avif`, `ico` — shown by the viewer, not listed in the library |

## Editing Office files

`docx`, `docm`, `doc`, `odt`, `rtf`, `xlsx`, `xlsm`, `xls`, `ods`, `pptx`, `ppt` and `odp` are edited by the LibreOffice engine; `xltx` and `xlsb` only as an `xlsx` copy. When a file holds something that saving may change (macros, charts, comments in threads and the like), Folio says so first and offers to work on a copy. Keep a copy of important files: this editing is new.

## Installation

You need a phone with Android 12 or newer and a 64-bit ARM processor (`arm64-v8a`).

1. Download `Folio-X.Y.Z.apk` from **[Releases](https://github.com/Reva1v/folio/releases)**.
2. Open the file. Android asks you to allow installing apps from this source (the browser or file manager you used); allow it.
3. On first start, give Folio access to all files. The library needs it to find documents in Downloads, in your folders and in messengers' folders.

A file can also be opened from another app through «Открыть с помощью» ("Open with") or sent to Folio with "Share".

## Updates

Folio installs new versions from the releases of this repository.

- Once a day, when the library is opened, it asks GitHub for the latest release. The request carries no account, no token and nothing about you or your phone; GitHub sees the network address it comes from, as any site does. The daily check can be turned off in the settings, and «Проверить сейчас» ("Check now") asks at once.
- A newer version appears as a card in the library and in the settings, with its size and release notes. Nothing is downloaded until you press «Обновить» ("Update"). «Позже» ("Later") hides the card of that version.
- The download goes on after a break in the connection and when you leave the app.
- Before installing, Folio checks the file's size and SHA-256 against the release, its package name, that the version is higher, and that it is signed with the same certificate as the installed app.
- The first time, Android asks you to allow installing apps from Folio and to confirm. The app closes while it is replaced; open it again. Nothing is installed while a file you are editing has unsaved changes.

A build from source is signed with your own key, so the published releases cannot be installed over it.

## Usage

1. Tap a file in the library.
2. For a Word document, spreadsheet or presentation, tap «Точный вид» ("Exact view") when the layout has to match. The default engine is chosen in the settings.
3. To edit a text, Markdown or PDF file, tap the pencil, then «Готово» ("Done") to save the file or a copy.
4. «+» in the library starts a new note or text file.

Files over 2 MB open for reading only in the text editor.

## Privacy

Documents never leave the phone. Android is told to give network access only to the update process; the processes that open documents are denied it.

## Building from source

You need:

- JDK 21 or newer
- Android SDK with platform 37.2, NDK `28.2.13676358` and CMake `3.22.1`
- [PowerShell 7](https://github.com/PowerShell/PowerShell) on Windows, to fetch the LibreOffice engine (optional)

```sh
git clone https://github.com/Reva1v/folio.git
cd folio
pwsh exact/fetch-payload.ps1          # LibreOffice engine for arm64, about 90 MB, checked by SHA-256
./gradlew assembleRelease             # app/build/outputs/apk/release/app-release.apk
```

The build also works without the engine: the APK is much smaller and has no exact view. For an emulator, add the second ABI: `pwsh exact/fetch-payload.ps1 -Abi arm64-v8a,x86_64`.

## Architecture

The library and the viewer are Compose screens. LibreOffice runs in a process of its own, so that its crash or lack of memory does not take the app down. Updates are checked and downloaded in one more process, the only one given the network.

```mermaid
flowchart LR
    A["Library, or a file<br/>from another app"] --> B["Viewer"]
    B --> C["PDF pages<br/>androidx.pdf"]
    B --> D["Web viewers<br/>WebView"]
    B --> E["Exact view<br/>LibreOffice, own process"]
    B --> F["Editors<br/>text, PDF"]
```

| Layer | Technologies |
|---|---|
| Interface | Kotlin, Jetpack Compose, Material 3, Haze |
| Library data | MediaStore, Room, DataStore |
| Viewing | androidx.pdf; JavaScript viewers in a WebView |
| Exact view | LibreOfficeKit, C++ bridge |
| Editing | Compose and Android text field; PdfBox-Android |

## Project layout

```
app/          the application: library, viewer, data, editing, updates, theme
exact/        the LibreOffice engine as a module; fetch-payload.ps1 installs its files
tools/        build.ps1 (one Gradle build at a time), release.ps1 (publishes a release), a generator of Russian function names
specs/        specifications of the viewer, the exact view, editing and updates
docs/         plan, research, design sources
```

## Development

There are no automated tests yet; they are a later stage of the [plan](docs/PLAN.md). On Windows, `pwsh tools/build.ps1 . assembleDebug` runs one build at a time across worktrees.

## Documentation

- [`docs/PLAN.md`](docs/PLAN.md) — stages, decisions, what was seen on a phone
- [`docs/research.md`](docs/research.md) — choice of engines and licences of other projects
- [`specs/`](specs/) — feature specifications
- [`CLAUDE.md`](CLAUDE.md) — rules for working on the code

## Credits and licences

Folio itself is under the [MIT](LICENSE) licence. The parts below keep their own licences.

| Project | Used for | Licence |
|---|---|---|
| [Gander](https://github.com/mokshablr/gander) | web viewers of documents | MIT ([text](app/src/main/assets/viewer/GANDER-LICENSE.txt)) |
| [LibreOffice](https://www.libreoffice.org/) 26.2.7.3, used unmodified | exact view; Russian function names | MPL-2.0, some parts under other licences ([notice](exact/src/main/assets/licenses-exact/NOTICE.txt)); [source](https://git.libreoffice.org/core), tag `libreoffice-26.2.7.3` |
| [PDF.js](https://github.com/mozilla/pdf.js), [SheetJS](https://sheetjs.com/), docx-preview, PPTXjs, marked, KaTeX, JSZip and others | inside the web viewers | [full list with licences](app/src/main/assets/viewer/GANDER-LIBRARIES.md) |
| [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) | PDF editing | Apache-2.0 ([text](app/src/main/assets/licenses/PdfBox-Android-LICENSE.txt), [notice](app/src/main/assets/licenses/PdfBox-Android-NOTICE.txt)) |
| [Bouncy Castle](https://github.com/bcgit/bc-java) | comes with PdfBox-Android | [licence](app/src/main/assets/licenses/BouncyCastle-LICENSE.txt) |
| [AndroidX](https://developer.android.com/jetpack/androidx) | interface and data | Apache-2.0 |
| [Haze](https://github.com/chrisbanes/haze) | blur of the bars | Apache-2.0 |
| [Onest](https://fonts.google.com/specimen/Onest) | interface font | SIL OFL 1.1 ([text](app/src/main/assets/licenses/Onest-OFL.txt)) |
| Liberation Sans | font that comes with PdfBox-Android | SIL OFL 1.1 ([text](app/src/main/assets/licenses/LiberationSans-OFL.txt)) |
