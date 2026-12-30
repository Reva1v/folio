# Folio: просмотрщик файлов для Android — entire project

This project’s pages, files, and uploads as this browser tab had them at export.
Anything left out is listed below.

## Contents

### Экраны

- `Main.dc.html` — Библиотека, сетка
- `LibraryList.dc.html` — Библиотека, список
- `LibrarySort.dc.html` — Карточки S, сортировка
- `Folders.dc.html` — Папки
- `Favorites.dc.html` — Избранное
- `Search.dc.html` — Поиск, недавние
- `SearchResults.dc.html` — Поиск, результаты
- `SearchNone.dc.html` — Поиск, пусто
- `Viewer.dc.html` — PDF
- `ViewerSearch.dc.html` — Поиск внутри, 3 из 17
- `FileSheet.dc.html` — Шторка файла
- `ViewerClean.dc.html` — PDF, панели скрыты
- `ViewerThumbs.dc.html` — PDF, миниатюры
- `ViewerToc.dc.html` — PDF, оглавление
- `ViewerNight.dc.html` — PDF, ночной режим
- `Word.dc.html` — Word
- `Excel.dc.html` — Excel
- `Slides.dc.html` — Презентация
- `SlideShow.dc.html` — Показ слайдов
- `Settings.dc.html` — Настройки
- `Onboarding.dc.html` — Первый запуск

### Состояния

- `StLoading.dc.html` — Загрузка библиотеки
- `StOpening.dc.html` — Открытие большого файла
- `StPrecise.dc.html` — Подготовка точного вида
- `StEmpty.dc.html` — Пустая библиотека
- `StNoAccess.dc.html` — Нет доступа к файлам
- `StPassword.dc.html` — Файл с паролем
- `StBroken.dc.html` — Повреждённый файл
- `StUnsupported.dc.html` — Неподдерживаемый формат
- `StPure.dc.html` — Чистый документ

### Светлая тема

- `LightLibrary.dc.html` — Библиотека
- `LightViewer.dc.html` — PDF
- `LightSheet.dc.html` — Шторка файла

### Токены и компоненты

- `Tokens.dc.html` — Токены
- `Components.dc.html` — Компоненты
- `Motion.dc.html` — Движение

### Логотипы

- `Logo1.dc.html` — 1. Буква из листа
- `Logo2.dc.html` — 2. Стопка стекла
- `Logo3.dc.html` — 3. Закладка
- `Logo4.dc.html` — 4. Разворот
- `Logo5.dc.html` — 5. Ночное чтение
- `Logo6.dc.html` — 6. Веер форматов
- `Logo7.dc.html` — 7. Листик
- `Logo8.dc.html` — 8. Строки

### Other files

- `canvas.json` — the canvas: its pages, where each artboard sits, its notes and shapes
- `folio.css`
- `assets/` — files uploaded to the design (images, fonts, media)
- `_runtime/` — what runs the pages in a browser; not part of the design

## Uploaded files

Images, fonts and media uploaded to the design are written once each under
`assets/` — 19 in this export — and the exported files refer to them there. A
reference a script puts together while the page runs (for example
`"/_blob/" + id`) is not rewritten and does not load from this folder.

A page in a subfolder may not show an upload that reaches it through a script, a data
file or an imported component, because those files link to `assets/` from a different folder.

## Viewing

To view a page, start a local web server in this folder (for example `python3 -I -m http.server`), then open an artboard’s `.dc.html` file through it. Opening the file directly may not work, because some browsers block its scripts.

## Left out of this export

The export never includes hidden files (files whose names start with a dot) or
files the editor keeps for its own use.
