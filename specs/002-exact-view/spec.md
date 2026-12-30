# Spec 002: exact view (stage 7)

A module `:exact` turns an Office document into a PDF on the phone with LibreOfficeKit, offline, so that the app's
own PDF viewer shows it as printed.

## Contract (`app.folio.exact`)

- `ExactView(context).toPdf(source: Uri, name: String, size: Long): File` (suspend).
- Formats: docx, xlsx, pptx, doc, xls, ppt, odt, ods, odp, rtf (and whatever LibreOffice detects from them).
- Fails with `ExactViewException(reason)`: DAMAGED, PASSWORD, TIMEOUT, MEMORY, UNAVAILABLE.
- Cancelling the coroutine stops the work.

## Rules

- The engine runs in its own process (`:exact`, service not exported): a crash or out-of-memory never takes the app
  down. Limit 120 s per document. The process ends itself after about 60 s of idleness.
- Results are cached in `cacheDir/exact`, keyed by engine version, name, size and content SHA-256; at most about
  200 MB, oldest removed first.
- arm64-v8a required, x86_64 for the emulator. No network permission or use.
- The engine is not in git: a script fetches, verifies and installs it. Without it the build still succeeds and
  `toPdf` reports UNAVAILABLE.

## Out of scope

Interface (wired by the app), password entry, tests and mutants (stage 10).
