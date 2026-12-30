package org.libreoffice.kit;

import java.nio.ByteBuffer;

public final class Office {
    public interface MessageCallback {
        void messageRetrieved(int signal, String payload);
    }

    /** Read by the native side. */
    private final ByteBuffer handle;
    private volatile MessageCallback messageCallback;

    public Office(ByteBuffer handle) {
        this.handle = handle;
        bindMessageCallback();
    }

    private native void bindMessageCallback();

    public native String getError();

    private native ByteBuffer documentLoadNative(String url);

    /** Returns null when the document cannot be loaded. */
    public Document documentLoad(String url) {
        ByteBuffer document = documentLoadNative(url);
        return document == null ? null : new Document(document);
    }

    /** A null password gives up on the protected document. */
    public native void setDocumentPassword(String url, String password);

    public native void setOptionalFeatures(long features);

    public void setMessageCallback(MessageCallback callback) {
        messageCallback = callback;
    }

    /** Called by the native side. */
    private void messageRetrievedLOKit(int signal, String payload) {
        MessageCallback callback = messageCallback;
        if (callback != null) {
            callback.messageRetrieved(signal, payload);
        }
    }
}
