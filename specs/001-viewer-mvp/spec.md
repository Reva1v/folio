# Feature Specification: Viewer MVP (этап 2)

**Created**: 2026-12-30 | **Status**: Approved by the owner's request to build at once
**Input**: a beautiful main file viewer for the owner's phone; covers stages 1 to 4 of `docs/PLAN.md`.

## User Scenarios & Testing

### User Story 1 - Open a document (P1)
The owner taps a file in a messenger or in Folio and reads it.
1. **Given** a PDF, DOCX, XLSX, PPTX, TXT or MD file, **When** it is opened with Folio, **Then** its content shows.
2. **Given** an open document, **When** the owner searches in it, **Then** matches are counted and can be stepped through.
3. **Given** an open document, **When** night mode is on, **Then** the page is dark and the text light.
4. **Given** a file read before, **When** it is opened again, **Then** it opens at the same place.

### User Story 2 - Find a file (P2)
1. **Given** access to files, **When** Folio starts, **Then** documents of the phone show with thumbnails, newest first.
2. **Given** the library, **When** the owner types, filters by type or changes the sorting, **Then** the list follows.
3. **Given** a file, **When** it is starred, **Then** it is in Favourites after a restart.

### User Story 3 - Act on a file (P3)
1. **Given** a file, **When** its sheet is open, **Then** the owner sees its details and can share, star or delete it.

### Edge Cases
Damaged file; password; empty file; unknown type; no file access; the web renderer dies; very long name;
a sender that gives a generic MIME type; a shared file that cannot be reopened later.

## Requirements
- **FR-001**: Open files by `VIEW` and `SEND`, detecting the type by name first, then by MIME type.
- **FR-002**: Show PDF, Word, Excel, PowerPoint, text, code, Markdown; zoom and find where the engine allows.
- **FR-003**: Keep recents, favourites and reading positions on the device.
- **FR-004**: List, search, filter, sort; grid with three card sizes and a list.
- **FR-005**: Deleting asks for confirmation.
- **FR-006**: Work without network permission.

## Success Criteria
- **SC-001**: On the owner's phone an ordinary document (up to 10 MB) shows within 2 seconds.
- **SC-002**: The library scrolls without visible stutter with 1000 files.
- **SC-003**: None of the owner's real files crashes the app.
