# Plan 002

- **Engine:** LibreOffice 26.2.7.3 from the official F-Droid APK "LibreOffice Viewer" (MPL-2.0). SHA-256 pinned from the
  signed F-Droid index. `exact/fetch-payload.ps1` puts libraries and data into `exact/payload/` (git-ignored).
- **Bridge:** no C++ and no NDK. The payload already exports the JNI functions of `org.libreoffice.kit.*`
  (`desktop/source/lib/lokandroid.cxx`, `sal/android/libreofficekit-jni.c`), so three small Java classes declare them.
- **Layout on the phone:** `program/` and `share/` are APK assets read by the engine itself; `unpack/` is copied once
  to `noBackupFilesDir/exact-engine`, which is also the engine's profile. Layout knowledge:
  [office2pdf](https://github.com/ibrahimGhailani/office2pdf-libreoffice) (Apache-2.0), `docs/native-payload.md`.
- **Processes:** the app copies the source into `cacheDir/exact/work` (hashing it) and sends two paths to
  `ConversionService` over a `Messenger`. The app kills the engine process on cancel and timeout, and reads the
  process exit reason when it dies.
- **Packaging:** `app` gets `implementation(project(":exact"))` and `useLegacyPackaging` for native libraries.
