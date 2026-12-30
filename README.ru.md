<div align="center">

<img src="docs/readme/icon.svg" width="96" height="96" alt="Folio">

# Folio

**Быстрый просмотрщик и редактор документов для Android 12+.**

PDF, Word, Excel, PowerPoint, Markdown и текстовые файлы открываются на самом телефоне; точный вид строит движок LibreOffice.

[English](README.md) · [Українська](README.uk.md) · **Русский**

[![Скачать](https://img.shields.io/badge/%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C-Releases-F0912B?logo=github&logoColor=white)](https://github.com/Reva1v/folio/releases)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)

</div>

---

## Возможности

| | |
|---|---|
| 📚 **Все документы в одном месте** | Каждый документ на телефоне: папки, поиск по названию, недавние, избранное, сортировка, сетка или список. Переименование, отправка, перемещение в корзину. |
| 📖 **Удобное чтение** | Масштаб, поиск в документе, оглавление, лента и сетка страниц, возврат туда, где вы остановились. |
| 🎯 **Точный вид** | Документы Word, таблицы и презентации верстает LibreOffice — ближе к тому, что видно на компьютере. |
| ✏️ **Правка текста и Markdown** | Заметки, код и CSV правятся как текст, есть просмотр Markdown. Кодировка и концы строк не меняются. |
| 🖊️ **Пометки и подпись в PDF** | Маркер, подчёркивание, зачёркивание, перо, текстовые блоки и заметки, подпись, заполнение форм. |
| 🗂️ **Страницы PDF** | Повернуть, удалить, переставить, добавить из другого PDF, сохранить часть отдельным файлом. |
| 🛟 **Черновики** | Правка включается карандашом, оригинал не меняется, пока вы не сохраните. Несохранённая работа остаётся в черновике. |
| 🌙 **Оформление** | Тёмная, светлая или системная тема, пять акцентных цветов, ночной режим документов. |

Интерфейс приложения пока только на русском.

## Форматы

| Тип | Расширения |
|---|---|
| PDF | `pdf` |
| Word и текстовые документы | `docx`, `docm`, `dotx`, `doc`, `dot`, `odt`, `ott`, `fodt`, `rtf` |
| Таблицы | `xlsx`, `xlsm`, `xlsb`, `xltx`, `xls`, `ods`, `csv` |
| Презентации | `pptx`, `pptm`, `ppsx`, `potx`, `ppt`, `pps`, `pot` |
| Книги | `epub` |
| Markdown | `md`, `markdown` |
| Веб-страницы | `html`, `htm` |
| Текст и код | `txt`, `log`, `json`, `xml`, `yaml`, `yml`, `toml`, `ini`, `cfg`, `conf`, `properties`, `gradle`, `kt`, `java`, `py`, `js`, `ts`, `css`, `sh`, `c`, `cpp`, `h`, `hpp`, `rs`, `go`, `rb`, `php`, `sql`, `swift`, `dart`, `tex`, `srt`, `vtt`, `nfo` |
| Изображения | `jpg`, `jpeg`, `png`, `webp`, `bmp`, `gif`, `svg`, `avif`, `ico` — просмотрщик их показывает, в библиотеке их нет |

## В работе

Правка документов Word, таблиц Excel и слайдов написана в отдельной ветке и ещё не проверена. В приложение, описанное здесь, она не входит.

## Установка

Нужен телефон с Android 12 или новее и 64-битным процессором ARM (`arm64-v8a`).

1. Скачайте `Folio-X.Y.Z.apk` из **[Releases](https://github.com/Reva1v/folio/releases)**. Первый релиз ещё не опубликован; пока [соберите из кода](#сборка-из-кода).
2. Откройте файл. Android попросит разрешить установку приложений из этого источника (браузера или файлового менеджера, которым вы воспользовались) — разрешите.
3. При первом запуске дайте Folio доступ ко всем файлам. Без него библиотека не найдёт документы в загрузках, ваших папках и папках мессенджеров.

Файл можно открыть и из другого приложения через «Открыть с помощью» или отправить в Folio через «Поделиться».

## Обновления

Обновление из релизов GitHub прямо в приложении сейчас пишется и будет в первом релизе.

## Использование

1. Нажмите на файл в библиотеке.
2. Если вёрстка документа Word, таблицы или презентации должна совпадать, нажмите «Точный вид». Движок по умолчанию выбирается в настройках.
3. Чтобы править текстовый, Markdown- или PDF-файл, нажмите карандаш, а затем «Готово», чтобы сохранить файл или копию.
4. «+» в библиотеке создаёт новую заметку или текстовый файл.

Текстовый редактор открывает файлы больше 2 МБ только для чтения.

## Приватность

Документы никогда не покидают телефон. Сетью будет пользоваться только проверка обновлений, в отдельном процессе; у процессов, которые открывают документы, нет доступа к сети.

## Сборка из кода

Нужно:

- JDK 21 или новее
- Android SDK с платформой 37.2, NDK `28.2.13676358` и CMake `3.22.1`
- [PowerShell 7](https://github.com/PowerShell/PowerShell) в Windows — чтобы скачать движок LibreOffice (необязательно)

```sh
git clone https://github.com/Reva1v/folio.git
cd folio
pwsh exact/fetch-payload.ps1          # движок LibreOffice для arm64, около 90 МБ, проверяется по SHA-256
./gradlew assembleRelease             # app/build/outputs/apk/release/app-release.apk
```

Сборка работает и без движка: APK намного меньше, точного вида в нём нет. Для эмулятора добавьте второй ABI: `pwsh exact/fetch-payload.ps1 -Abi arm64-v8a,x86_64`.

## Архитектура

Библиотека и просмотрщик — экраны Compose. LibreOffice работает в отдельном процессе, поэтому его падение или нехватка памяти не роняют приложение.

```mermaid
flowchart LR
    A["Библиотека или файл<br/>из другого приложения"] --> B["Просмотрщик"]
    B --> C["Страницы PDF<br/>androidx.pdf"]
    B --> D["Веб-просмотрщики<br/>WebView"]
    B --> E["Точный вид<br/>LibreOffice, отдельный процесс"]
    B --> F["Редакторы<br/>текст, PDF"]
```

| Слой | Технологии |
|---|---|
| Интерфейс | Kotlin, Jetpack Compose, Material 3, Haze |
| Данные библиотеки | MediaStore, Room, DataStore |
| Просмотр | androidx.pdf; просмотрщики на JavaScript в WebView |
| Точный вид | LibreOfficeKit, мост на C++ |
| Правка | Compose и текстовое поле Android; PdfBox-Android |

## Структура проекта

```
app/          приложение: библиотека, просмотрщик, данные, правка, тема
exact/        движок LibreOffice отдельным модулем; его файлы ставит fetch-payload.ps1
tools/        build.ps1 (одна сборка Gradle за раз), генератор русских названий функций
specs/        спецификации просмотрщика, точного вида и правки
docs/         план, исследование, исходники дизайна
```

## Разработка

Автоматических тестов пока нет, это более поздний этап [плана](docs/PLAN.md). В Windows `pwsh tools/build.ps1 . assembleDebug` запускает сборки из разных worktree по очереди.

## Документация

Документация на английском.

- [`docs/PLAN.md`](docs/PLAN.md) — этапы, решения, что уже видели на телефоне
- [`docs/research.md`](docs/research.md) — выбор движков и лицензии других проектов
- [`specs/`](specs/) — спецификации возможностей
- [`CLAUDE.md`](CLAUDE.md) — правила работы с кодом

## Благодарности и лицензии

| Проект | Для чего | Лицензия |
|---|---|---|
| [Gander](https://github.com/mokshablr/gander) | веб-просмотрщики документов | MIT ([текст](app/src/main/assets/viewer/GANDER-LICENSE.txt)) |
| [LibreOffice](https://www.libreoffice.org/) 26.2.7.3, без изменений | точный вид; русские названия функций | MPL-2.0, отдельные части под другими лицензиями ([уведомление](exact/src/main/assets/licenses-exact/NOTICE.txt)); [исходный код](https://git.libreoffice.org/core), тег `libreoffice-26.2.7.3` |
| [PDF.js](https://github.com/mozilla/pdf.js), [SheetJS](https://sheetjs.com/), docx-preview, PPTXjs, marked, KaTeX, JSZip и другие | в веб-просмотрщиках | [полный список с лицензиями](app/src/main/assets/viewer/GANDER-LIBRARIES.md) |
| [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) | правка PDF | Apache-2.0 ([текст](app/src/main/assets/licenses/PdfBox-Android-LICENSE.txt), [уведомление](app/src/main/assets/licenses/PdfBox-Android-NOTICE.txt)) |
| [Bouncy Castle](https://github.com/bcgit/bc-java) | поставляется с PdfBox-Android | [лицензия](app/src/main/assets/licenses/BouncyCastle-LICENSE.txt) |
| [AndroidX](https://developer.android.com/jetpack/androidx) | интерфейс и данные | Apache-2.0 |
| [Haze](https://github.com/chrisbanes/haze) | размытие панелей | Apache-2.0 |
| [Onest](https://fonts.google.com/specimen/Onest) | шрифт интерфейса | SIL OFL 1.1 ([текст](app/src/main/assets/licenses/Onest-OFL.txt)) |
| Liberation Sans | шрифт из PdfBox-Android | SIL OFL 1.1 ([текст](app/src/main/assets/licenses/LiberationSans-OFL.txt)) |
