# Only for -PaksaraTestBuildType. Instrumented tests call these directly, so R8 must not remove or rename
# them. Everything the application rules are meant to protect stays exactly as production would leave it.
-keep class my.aksara.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class org.opencv.core.Mat { *; }
-keep class org.opencv.imgproc.Imgproc { *; }
-keep class ru.noties.jlatexmath.JLatexMathDrawable* { *; }
-keep class com.google.mediapipe.tasks.vision.objectdetector.** { public *; }
-keep class com.google.mediapipe.framework.image.** { public *; }
# The test runner shares these with the application instead of packaging its own copy.
-keep class androidx.tracing.** { *; }
-keep class androidx.concurrent.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.startup.** { *; }
-keep class com.google.common.util.concurrent.ListenableFuture { *; }
