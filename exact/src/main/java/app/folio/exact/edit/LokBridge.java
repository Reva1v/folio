package app.folio.exact.edit;

import java.nio.ByteBuffer;

/**
 * The C table of LibreOfficeKit 26.2.7.3, see lok_bridge.cpp. Strings are UTF-8 bytes, coordinates are twips. Every
 * function is called from the one thread of {@link EngineThread}, after the libraries of the engine are loaded.
 */
final class LokBridge {
    interface Listener {
        /** From a thread of the engine, which holds the engine's lock: must return at once and call nothing back. */
        void onEvent(int document, int type, byte[] payload);
    }

    /** Set before {@link #attach}. */
    static volatile Listener listener;

    private LokBridge() {
    }

    /** Called by the native side. */
    private static void onEvent(int document, int type, byte[] payload) {
        Listener target = listener;
        if (target != null) target.onEvent(document, type, payload);
    }

    static native long attach(ByteBuffer handle);

    static native byte[] error(long office);

    static native void setPassword(long office, byte[] url, byte[] password);

    static native long load(long office, byte[] url, byte[] options);

    static native void start(long document, int number, byte[] arguments);

    static native void destroy(long document);

    static native int type(long document);

    static native int view(long document);

    static native void setView(long document, int view);

    static native int parts(long document);

    static native int part(long document);

    static native void setPart(long document, int part);

    static native byte[] partName(long document, int part);

    static native byte[] partInfo(long document, int part);

    static native byte[] presentationInfo(long document);

    static native void selectPart(long document, int part, boolean selected);

    static native void moveSelectedParts(long document, int after);

    static native void setPartMode(long document, int mode);

    static native int editMode(long document);

    static native byte[] pageRectangles(long document);

    static native long size(long document);

    static native boolean paint(long document, ByteBuffer target, int part, int mode, int width, int height,
            int x, int y, int areaWidth, int areaHeight);

    static native void zoom(long document, int pixels, int twips);

    static native void visibleArea(long document, int x, int y, int width, int height);

    static native void key(long document, int character, int code);

    static native void click(long document, int x, int y, int count);

    static native void compose(long document, byte[] text, boolean done);

    static native void deleteAround(long document, int before, int after);

    static native void selectText(long document, int which, int x, int y);

    static native void dragObject(long document, int which, int x, int y);

    static native byte[] selected(long document, byte[] mime);

    static native boolean paste(long document, byte[] mime, byte[] data);

    static native void command(long document, byte[] name, byte[] arguments);

    static native byte[] values(long document, byte[] command);

    static native void closeWindow(long document, int window);

    static native boolean save(long document, byte[] url, byte[] format, byte[] options);
}
