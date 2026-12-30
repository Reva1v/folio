package org.libreoffice.kit;

import java.nio.ByteBuffer;

public final class Document {
    /** Read by the native side. */
    private final ByteBuffer handle;

    Document(ByteBuffer handle) {
        this.handle = handle;
    }

    /** Returns 0 on failure. */
    public native int saveAs(String url, String format, String options);

    public native void destroy();
}
