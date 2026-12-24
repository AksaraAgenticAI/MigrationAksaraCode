# Only for -PaksaraTestBuildType. Instrumented tests call these directly, so R8 must not remove or rename
# them. Everything the application rules are meant to protect stays exactly as production would leave it.
-keep class my.aksara.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class ru.noties.jlatexmath.JLatexMathDrawable* { *; }
# The test runner shares these with the application instead of packaging its own copy.
-keep class androidx.tracing.** { *; }
-keep class androidx.concurrent.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.startup.** { *; }
-keep class com.google.common.util.concurrent.ListenableFuture { *; }
