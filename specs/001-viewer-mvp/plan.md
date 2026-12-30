# Implementation Plan: Viewer MVP

## Stack decision
Kotlin 2.5, Jetpack Compose, `androidx.pdf` for PDF, Gander's web viewers (MIT) for the rest, Room, DataStore,
Haze. Reasons and evidence: `docs/research.md`. minSdk 31 (real blur), compileSdk 37.

## Structure
One module `app`, package `app.folio`:
- `data/`: file index, Room, settings
- `library/`: home, folders, favourites, file sheet
- `viewer/`: shell with glass bars; `web/` (bridge to Gander's pages), `pdf/`
- `ui/`: theme tokens and shared glass components (the place where the final design lands)
- `assets/viewer/`: Gander's pages, copied with their licenses

## Rules
- A viewer talks to the shell only through `ViewerState` (page, matches, errors) and commands.
- Tests: stage 10 (constitution IV). Gate now: clean build and a check on the emulator, then on the phone.
