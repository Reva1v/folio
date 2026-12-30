# The LibreOffice libraries find these classes, fields and methods by name (JNI).
-keep class org.libreoffice.kit.** { *; }
# The same for our own bridge, lok_bridge.cpp.
-keep class app.folio.exact.edit.LokBridge {
    native <methods>;
    private static void onEvent(int, int, byte[]);
}
