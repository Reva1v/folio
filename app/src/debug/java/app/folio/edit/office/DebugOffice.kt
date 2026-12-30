package app.folio.edit.office

import app.folio.edit.EditorFactory

/** Debug builds: the plain editor of Office files, to try the canvas before Word, Excel and slides have their tools. */
internal val debugOffice: EditorFactory? = PlainOfficeEditors
