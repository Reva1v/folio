# Folio

Offline file viewer for Android (Kotlin, Jetpack Compose).

- Global plan: `docs/PLAN.md`. Every feature starts from a stage there; close the stage in the commit that
  finishes it.
- Packages under `app.folio`: `library`, `viewer`, `data`, `ui` (theme, icons, shared components), `edit` (editing shell;
  one subpackage per format, strings in `values/strings_edit*.xml`; layout in `specs/003-editing/plan.md`). `:exact` is
  the LibreOffice engine.
- Specs: `specs/`. Engine choices and licenses of other projects: `docs/research.md`.
- Owner's order of work (2026-12-30): code first, tests and mutants in stage 11. Until then the gate is a
  clean build plus a check on a device or emulator.
- The app has no `INTERNET` permission. Documents are untrusted: web viewers run without network access.
- Code taken from other projects keeps its license text in the app; copy only from permissive licenses.
- UI texts live in resources, Russian first.
