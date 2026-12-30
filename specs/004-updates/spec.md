# Updates from GitHub releases

The owner installs new versions from the app itself. Source: the releases of `Reva1v/folio`.

## Must

- A document never reaches the network. Only the process `:update` is given `INTERNET`, and only it has network code.
- Checking: `releases/latest`, once a day at most on opening the library (silent), and by a button (says what went
  wrong). A switch turns the daily check off. Nothing about the user or the device is sent. Drafts and prereleases do
  not count; no release at all means «Установлена последняя версия».
- A newer version: a card in the library («Обновить», «Позже» hides that version) and a section in the settings with
  the notes. Nothing is downloaded before the user presses.
- Download: progress, cancel, goes on after a break, survives leaving the screen.
- Install only a file that matches the release's SHA-256 and size, has our package name, a higher `versionCode` and the
  certificate of the installed app. Never over an edit that is not saved.
- The debug build offers no updates.

## Not now

Release signing key (stage 12), delta updates, download only on Wi-Fi, automatic install.
