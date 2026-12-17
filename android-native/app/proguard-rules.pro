# Benchmark build only; normal CI preview package remains unchanged.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# Stable Java callbacks looked up by JNI in the local inference engine.
-keepclassmembers class * implements my.aksara.engine.localinference.NativeTokenReceiver {
    boolean onBytes(byte[]);
    void onProgress(int,int,int);
}
