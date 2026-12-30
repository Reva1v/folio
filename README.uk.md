<div align="center">

<img src="docs/readme/icon.svg" width="96" height="96" alt="Folio">

# Folio

**Швидкий переглядач і редактор документів для Android 12+.**

PDF, Word, Excel, PowerPoint, Markdown і текстові файли відкриваються на самому телефоні; точний вигляд будує рушій LibreOffice.

[English](README.md) · **Українська** · [Русский](README.ru.md)

[![Завантажити](https://img.shields.io/badge/%D0%97%D0%B0%D0%B2%D0%B0%D0%BD%D1%82%D0%B0%D0%B6%D0%B8%D1%82%D0%B8-Releases-F0912B?logo=github&logoColor=white)](https://github.com/Reva1v/folio/releases)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)

</div>

---

## Можливості

| | |
|---|---|
| 📚 **Усі документи в одному місці** | Кожен документ на телефоні: папки, пошук за назвою, нещодавні, обране, сортування, сітка або список. Перейменування, надсилання, переміщення в кошик. |
| 📖 **Зручне читання** | Масштаб, пошук у документі, зміст, стрічка та сітка сторінок, повернення туди, де ви зупинилися. |
| 🎯 **Точний вигляд** | Документи Word, таблиці та презентації верстає LibreOffice — ближче до того, що видно на комп’ютері. |
| ✏️ **Редагування тексту й Markdown** | Нотатки, код і CSV редагуються як текст, є перегляд Markdown. Кодування та кінці рядків не змінюються. |
| 🖊️ **Позначки й підпис у PDF** | Маркер, підкреслення, закреслення, перо, текстові блоки й нотатки, підпис, заповнення форм. |
| 🗂️ **Сторінки PDF** | Повернути, видалити, переставити, додати з іншого PDF, зберегти частину окремим файлом. |
| 🛟 **Чернетки** | Редагування вмикається олівцем, оригінал не змінюється, доки ви не збережете. Незбережена робота лишається в чернетці. |
| 🌙 **Оформлення** | Темна, світла або системна тема, п’ять акцентних кольорів, нічний режим документів. |

Інтерфейс застосунку поки лише російською.

## Формати

| Тип | Розширення |
|---|---|
| PDF | `pdf` |
| Word і текстові документи | `docx`, `docm`, `dotx`, `doc`, `dot`, `odt`, `ott`, `fodt`, `rtf` |
| Таблиці | `xlsx`, `xlsm`, `xlsb`, `xltx`, `xls`, `ods`, `csv` |
| Презентації | `pptx`, `pptm`, `ppsx`, `potx`, `ppt`, `pps`, `pot` |
| Книги | `epub` |
| Markdown | `md`, `markdown` |
| Вебсторінки | `html`, `htm` |
| Текст і код | `txt`, `log`, `json`, `xml`, `yaml`, `yml`, `toml`, `ini`, `cfg`, `conf`, `properties`, `gradle`, `kt`, `java`, `py`, `js`, `ts`, `css`, `sh`, `c`, `cpp`, `h`, `hpp`, `rs`, `go`, `rb`, `php`, `sql`, `swift`, `dart`, `tex`, `srt`, `vtt`, `nfo` |
| Зображення | `jpg`, `jpeg`, `png`, `webp`, `bmp`, `gif`, `svg`, `avif`, `ico` — переглядач їх показує, у бібліотеці їх немає |

## У роботі

Редагування документів Word, таблиць Excel і слайдів написане в окремій гілці та ще не перевірене. До застосунку, описаного тут, воно не входить.

## Встановлення

Потрібен телефон з Android 12 або новішим і 64-бітним процесором ARM (`arm64-v8a`).

1. Завантажте `Folio-X.Y.Z.apk` з **[Releases](https://github.com/Reva1v/folio/releases)**. Перший реліз ще не опубліковано; поки що [зберіть із коду](#збирання-з-коду).
2. Відкрийте файл. Android попросить дозволити встановлення застосунків із цього джерела (браузера чи файлового менеджера, яким ви скористалися) — дозвольте.
3. Під час першого запуску надайте Folio доступ до всіх файлів. Без нього бібліотека не знайде документи в завантаженнях, ваших папках і папках месенджерів.

Файл також можна відкрити з іншого застосунку через «Открыть с помощью» («Відкрити за допомогою») або надіслати до Folio через «Поділитися».

## Оновлення

Оновлення з релізів GitHub прямо в застосунку зараз пишеться і буде в першому релізі.

## Користування

1. Торкніться файлу в бібліотеці.
2. Якщо верстка документа Word, таблиці чи презентації має збігатися, натисніть «Точный вид» («Точний вигляд»). Рушій за замовчуванням обирається в налаштуваннях.
3. Щоб редагувати текстовий, Markdown- або PDF-файл, натисніть олівець, а потім «Готово», щоб зберегти файл або копію.
4. «+» у бібліотеці створює нову нотатку або текстовий файл.

Текстовий редактор відкриває файли понад 2 МБ лише для читання.

## Приватність

Документи ніколи не залишають телефон. Мережею користуватиметься лише перевірка оновлень, в окремому процесі; процеси, які відкривають документи, доступу до мережі не мають.

## Збирання з коду

Потрібно:

- JDK 21 або новіший
- Android SDK з платформою 37.2, NDK `28.2.13676358` і CMake `3.22.1`
- [PowerShell 7](https://github.com/PowerShell/PowerShell) у Windows — щоб завантажити рушій LibreOffice (необов’язково)

```sh
git clone https://github.com/Reva1v/folio.git
cd folio
pwsh exact/fetch-payload.ps1          # рушій LibreOffice для arm64, близько 90 МБ, перевіряється за SHA-256
./gradlew assembleRelease             # app/build/outputs/apk/release/app-release.apk
```

Збірка працює і без рушія: APK значно менший, точного вигляду в ньому немає. Для емулятора додайте другий ABI: `pwsh exact/fetch-payload.ps1 -Abi arm64-v8a,x86_64`.

## Архітектура

Бібліотека та переглядач — екрани Compose. LibreOffice працює в окремому процесі, тож його падіння чи брак пам’яті не валять застосунок.

```mermaid
flowchart LR
    A["Бібліотека або файл<br/>з іншого застосунку"] --> B["Переглядач"]
    B --> C["Сторінки PDF<br/>androidx.pdf"]
    B --> D["Вебпереглядачі<br/>WebView"]
    B --> E["Точний вигляд<br/>LibreOffice, окремий процес"]
    B --> F["Редактори<br/>текст, PDF"]
```

| Шар | Технології |
|---|---|
| Інтерфейс | Kotlin, Jetpack Compose, Material 3, Haze |
| Дані бібліотеки | MediaStore, Room, DataStore |
| Перегляд | androidx.pdf; переглядачі на JavaScript у WebView |
| Точний вигляд | LibreOfficeKit, міст на C++ |
| Редагування | Compose і текстове поле Android; PdfBox-Android |

## Структура проєкту

```
app/          застосунок: бібліотека, переглядач, дані, редагування, тема
exact/        рушій LibreOffice окремим модулем; його файли ставить fetch-payload.ps1
tools/        build.ps1 (одна збірка Gradle за раз), генератор російських назв функцій
specs/        специфікації переглядача, точного вигляду та редагування
docs/         план, дослідження, вихідні файли дизайну
```

## Розробка

Автоматичних тестів поки немає, це пізніший етап [плану](docs/PLAN.md). У Windows `pwsh tools/build.ps1 . assembleDebug` запускає збірки з різних worktree по черзі.

## Документація

Документація англійською.

- [`docs/PLAN.md`](docs/PLAN.md) — етапи, рішення, що вже бачили на телефоні
- [`docs/research.md`](docs/research.md) — вибір рушіїв і ліцензії інших проєктів
- [`specs/`](specs/) — специфікації можливостей
- [`CLAUDE.md`](CLAUDE.md) — правила роботи з кодом

## Подяки та ліцензії

| Проєкт | Для чого | Ліцензія |
|---|---|---|
| [Gander](https://github.com/mokshablr/gander) | вебпереглядачі документів | MIT ([текст](app/src/main/assets/viewer/GANDER-LICENSE.txt)) |
| [LibreOffice](https://www.libreoffice.org/) 26.2.7.3, без змін | точний вигляд; російські назви функцій | MPL-2.0, окремі частини під іншими ліцензіями ([повідомлення](exact/src/main/assets/licenses-exact/NOTICE.txt)); [вихідний код](https://git.libreoffice.org/core), тег `libreoffice-26.2.7.3` |
| [PDF.js](https://github.com/mozilla/pdf.js), [SheetJS](https://sheetjs.com/), docx-preview, PPTXjs, marked, KaTeX, JSZip та інші | у вебпереглядачах | [повний список із ліцензіями](app/src/main/assets/viewer/GANDER-LIBRARIES.md) |
| [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) | редагування PDF | Apache-2.0 ([текст](app/src/main/assets/licenses/PdfBox-Android-LICENSE.txt), [повідомлення](app/src/main/assets/licenses/PdfBox-Android-NOTICE.txt)) |
| [Bouncy Castle](https://github.com/bcgit/bc-java) | постачається з PdfBox-Android | [ліцензія](app/src/main/assets/licenses/BouncyCastle-LICENSE.txt) |
| [AndroidX](https://developer.android.com/jetpack/androidx) | інтерфейс і дані | Apache-2.0 |
| [Haze](https://github.com/chrisbanes/haze) | розмиття панелей | Apache-2.0 |
| [Onest](https://fonts.google.com/specimen/Onest) | шрифт інтерфейсу | SIL OFL 1.1 ([текст](app/src/main/assets/licenses/Onest-OFL.txt)) |
| Liberation Sans | шрифт із PdfBox-Android | SIL OFL 1.1 ([текст](app/src/main/assets/licenses/LiberationSans-OFL.txt)) |
