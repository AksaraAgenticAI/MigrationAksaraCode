# Rules for the minified build. Libraries that ship their own rules are not repeated here;
# Rhino's live in engine/runtime/consumer-rules.pro. ci/check_jni_classes.py finds classes native code names
# that R8 removed or renamed.

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclasseswithmembernames class * {
    native <methods>;
}
# Native code throws several exception types by name, and reports show their class names.
-keepnames class * extends java.lang.Throwable

# Stable Java callbacks looked up by JNI in the local inference engine.
-keepclassmembers class * implements my.aksara.engine.localinference.NativeTokenReceiver {
    boolean onBytes(byte[]);
    void onProgress(int,int,int);
}

# libonnxruntime4j_jni.so constructs its value, metadata and exception types; the library ships no rules.
-keep class ai.onnxruntime.** { *; }

# libtranslate-kit.so constructs its result types.
-keep class com.duckduckgo.translatekit.LanguageResult { *; }
-keep class com.duckduckgo.translatekit.TranslationResult { *; }

# Protobuf Lite resolves message fields by name.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
# libsqliteJni.so constructs this.
-keep class androidx.sqlite.SQLiteException { <init>(...); }

# JLaTeXMath builds its predefined formulas from XML through reflection.
-keep class org.scilab.forge.jlatexmath.TeXFormula { public *; }
-keep class org.scilab.forge.jlatexmath.TeXConstants { public static <fields>; }
-keep class org.scilab.forge.jlatexmath.NewCommandMacro { *; }
-keepclassmembers class ru.noties.jlatexmath.awt.Color { public static <fields>; }

# CortexTerminalStyle themes the Termux renderer's private paint.
-keepclassmembers class com.termux.view.TerminalRenderer { android.graphics.Paint mTextPaint; }
