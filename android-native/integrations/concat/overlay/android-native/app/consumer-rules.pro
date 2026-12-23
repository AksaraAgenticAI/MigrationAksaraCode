# JNA and the UniFFI bindings are reached by name from native code; the bridge is found by name too.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class uniffi.concat_mobile.** { *; }
-keep class app.concat.editor.engine.NativeEngineBridge { *; }
-keep class app.concat.editor.ConcatNative { *; }
-dontwarn java.awt.**
