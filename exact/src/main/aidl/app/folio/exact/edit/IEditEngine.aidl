package app.folio.exact.edit;

import android.os.SharedMemory;
import app.folio.exact.edit.Blob;
import app.folio.exact.edit.IEditClient;

/**
 * The engine process. The app numbers documents and requests; every request gets one reply. Numbers of operations
 * are in EditProtocol.
 */
interface IEditEngine {
    int pid();

    oneway void open(int document, int request, String path, String locale, @nullable String password, IEditClient client);

    oneway void close(int document, int request);

    /** Input without an answer. */
    oneway void input(int document, int operation, int a, int b, int c, int d, @nullable String text);

    /** The reply comes when the engine has carried the command out. */
    oneway void command(int document, int request, String name, @nullable String arguments);

    oneway void call(int document, int request, int operation, in @nullable int[] numbers, @nullable String text, in @nullable Blob data);

    /** Paints premultiplied RGBA; the area is x, y, width, height in twips. */
    oneway void paint(int document, int request, int part, in int[] area, int width, int height, in SharedMemory target);

    /** Drops a tile that is still waiting. Its reply comes anyway. */
    oneway void cancel(int document, int request);
}
