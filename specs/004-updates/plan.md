# Plan

## Parts (`app.folio.update`)

| File | Process | What |
|---|---|---|
| `Release.kt` | both | the API's answer, versions, allowed addresses; no network, no Android |
| `Net.kt`, `UpdateService.kt` | `:update` | the only HTTP: check, download with `Range`, size and SHA-256 |
| `Updater.kt` | app | settings (its own DataStore), talk to the service (Messenger), states |
| `Installation.kt` | app | archive checks, `PackageInstaller` session, `InstallReceiver` |
| `UpdateViews.kt` | app | card, settings section, the system's windows |

`edit/EditSession.unsaved` stops an install while a file holds unsaved changes.

The download runs in a foreground service (`dataSync`), so it goes on when the screen or the app is left. Swiping the
app away ends the app's process, not the service; a force stop or an aggressive battery saver ends both, and the next
«Обновить» goes on from the part on disk. Android replaces and ends the app during install and does not start it again.

## The network rule

`<processes>` denies `INTERNET` to the app's process, `:exact` and `:edit` and allows it to `:update`. The system
applies it only to the processes it names, so a new `android:process` (ours or a library's) must be added;
`tools/release.ps1` refuses an APK with an unnamed one. The PDF library's service and the WebView renderer are isolated
processes, which have no network anyway.

What Android does with a denied process (AOSP): starts it without the group `inet` (3003); Zygote then makes `socket()`
for IPv4/IPv6 and name lookups fail with `EPERM` in its libc; `checkSelfPermission(INTERNET)` answers «denied» there.
Every WebView also sets `blockNetworkLoads = true`.

**Blocked:** Java and Kotlin, WebView, and native code that goes through libc, LibreOffice included.
**Not blocked:** raw system calls of exploited native code. Current kernels (GKI) no longer look at the group `inet`, and
the system's socket filter decides by the app's UID, which holds `INTERNET`. Such code could also pass data out through
another app with an intent, with or without the permission. A kernel-level guarantee would need the updater to be a
separate app.

## Proof on the phone

Open a document, switch it to «Точный вид» (starts `:exact`), press «Проверить сейчас» (starts `:update`), then:

    adb shell 'for p in $(pidof app.folio app.folio:exact app.folio:edit app.folio:update); do echo "$(cat /proc/$p/cmdline | tr -d "\0") $(grep Groups /proc/$p/status)"; done'

`3003` must be in the line of `app.folio:update` and in no other. `adb shell dumpsys activity processes app.folio` also
lists `deny: android.permission.INTERNET` under the denied ones.

## Trying an update

1. Install the version with this code (say 0.1.0, release build) by hand.
2. `pwsh tools/release.ps1 0.1.1 -Notes notes.md` on main.
3. On the phone: «Настройки», «Проверить сейчас», «Обновить»; the system asks to allow installs from Folio and to
   confirm. The next update installs without the confirmation where the system permits it.

The key is the debug key of the build PC until stage 12. Changing the key means removing the app and installing anew.
