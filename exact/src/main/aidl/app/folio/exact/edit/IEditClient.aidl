package app.folio.exact.edit;

import app.folio.exact.edit.Blob;

/** The app's end of one open document. Calls arrive in the engine's order. */
oneway interface IEditClient {
    /** The answer to a request. A failure is the name of an OfficeFailure, its data says more in words. */
    void reply(int request, @nullable String failure, in @nullable Blob data);

    /** A LibreOfficeKitCallbackType with its payload. */
    void event(int type, in Blob payload);
}
