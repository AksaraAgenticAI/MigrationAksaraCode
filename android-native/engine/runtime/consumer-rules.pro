# Rhino's optional JavaToJSONConverters.BEAN is the only code that touches java.beans, which Android
# does not have. JavaScriptEngine keeps the default converter and blocks every Java class, so the
# BEAN lambda is unreachable with or without R8.
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor

# Rhino looks these up by name (Kit.classOrNull); R8 cannot see the reference.
-keep class org.mozilla.javascript.Interpreter { <init>(); }
-keep class org.mozilla.javascript.regexp.RegExpImpl { <init>(); }
-keep class org.mozilla.javascript.jdk18.VMBridge_jdk18 { <init>(); }
# ScriptRuntime resolves these by name and compares them with the parameters of each init method below.
-keep class org.mozilla.javascript.Context
-keep class org.mozilla.javascript.ContextFactory
-keep class org.mozilla.javascript.Function
-keep class org.mozilla.javascript.ScriptableObject
# initSafeStandardObjects registers these lazily and calls their static init reflectively.
-keep class org.mozilla.javascript.NativeContinuation { public static void init(...); }
-keep class org.mozilla.javascript.typedarrays.Native* { public static void init(...); }
-keep class org.mozilla.javascript.regexp.NativeRegExp { public static void init(...); }
