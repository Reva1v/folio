package org.libreoffice.kit;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;

/*
 * The classes of this package declare the JNI functions that the LibreOffice libraries export. Their names and
 * signatures mirror android/Bootstrap/src/org/libreoffice/kit of LibreOffice (MPL-2.0); only what a conversion
 * needs is declared. The native side is sal/android/libreofficekit-jni.c and desktop/source/lib/lokandroid.cxx.
 */
public final class LibreOfficeKit {
    private LibreOfficeKit() {
    }

    public static native boolean initializeNative(String dataDir, String cacheDir, String apkFile, AssetManager assets);

    public static native ByteBuffer getLibreOfficeKitHandle();
}
