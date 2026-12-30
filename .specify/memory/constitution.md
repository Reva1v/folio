# Folio Constitution

## Core Principles

### I. The file opens
Opening a file is the product. Every failure (damaged, locked, too large, unknown format) ends in a clear
message with a way out, never in a crash or an endless spinner.

### II. Offline and private
No `INTERNET` permission, no analytics. Documents are untrusted input: web viewers run sandboxed, without
network or file access. The app changes or deletes a file only on an explicit, confirmed action.

### III. Smooth on the phone
Reading, parsing and thumbnails stay off the main thread. Blur covers bars and sheets only. Speed is judged on
release builds.

### IV. Code first, then proof
Owner's order (2026-12-30): features first, checked on a device; tests and mutation checks for all of it form
stage 10 of `docs/PLAN.md`. No release before stage 10 is closed.

### V. Reuse with a clean license
Take working code from permissively licensed projects and ship its license text. Latest stable versions of
libraries; a pre-release only where no stable one exists.

## Governance
The global plan is `docs/PLAN.md`. The owner's decisions override this document and are recorded there.

**Version**: 1.0.0 | **Ratified**: 2026-12-30 | **Last Amended**: 2026-12-30
