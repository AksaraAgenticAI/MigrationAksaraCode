# Upstream's own rules that still apply here, handed to the app that hosts the module.
-keepclassmembers class com.mochyy.mochymusic.utils.sabr.EjsNTransformSolver$SolverWebView {
    @android.webkit.JavascriptInterface public *;
}
-keepclassmembers class com.mochyy.mochymusic.utils.cipher.CipherWebView {
    @android.webkit.JavascriptInterface public *;
}
-keepclassmembers class com.mochyy.mochymusic.utils.potoken.PoTokenWebView {
    @android.webkit.JavascriptInterface public *;
}
-keep class com.mochyy.mochymusic.utils.cipher.** { *; }
-keep class com.mochyy.mochymusic.utils.sabr.** { *; }
-keep class com.mochyy.mochymusic.utils.potoken.** { *; }
-keepclassmembers class com.mochyy.mochymusic.** {
    void resume(...);
    void resumeWithException(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclasseswithmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclasseswithmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclasseswithmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn javax.servlet.ServletContainerInitializer
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE
-dontwarn org.slf4j.impl.StaticLoggerBinder
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-keep class com.atilika.kuromoji.** { *; }
-keep class com.mochyy.mochymusic.models.PersistQueue { *; }
-keep class com.mochyy.mochymusic.models.PersistPlayerState { *; }
-keep class com.mochyy.mochymusic.models.QueueData { *; }
-keep class com.mochyy.mochymusic.models.QueueType { *; }
-keep class com.mochyy.mochymusic.playback.queues.** { *; }
-keepclassmembers class com.mochyy.mochymusic.** implements java.io.Serializable {
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
}
-dontwarn com.google.re2j.**
-keep class com.mochyy.mochymusic.recognition.VibraSignature { *; }
-keepclassmembers class com.mochyy.mochymusic.recognition.VibraSignature {
    native <methods>;
}
-keep class com.mochyy.mochymusic.modules.browser.StoreSignature { *; }
-keepclassmembers class com.mochyy.mochymusic.modules.browser.StoreSignature {
    native <methods>;
}
-keep class com.mochyy.mochymusic.module.bridge.shared.** { *; }
-keep class com.mochyy.mochymusic.module.catalog.** { *; }
-keep class com.mochyy.mochymusic.module.CatalogSessionConfig { *; }
-keep class com.mochyy.mochymusic.module.Integration** { *; }
-keep class com.mochyy.mochymusic.module.ResolvedLinkResult { *; }
-keep class com.mochyy.mochymusic.importer.ServiceHistoryArchive$** { *; }
-keep class com.mochyy.mochymusic.pack.** { *; }
-keep class io.ktor.client.engine.okhttp.** { *; }
-dontwarn io.ktor.**
-keep class com.music.shazamkit.models.** { *; }
-keepclassmembers class com.music.shazamkit.models.** {
    *;
}
-keepattributes *Annotation*
-keepclassmembers class com.music.shazamkit.models.** {
    *** Companion;
}
-keepclasseswithmembers class com.music.shazamkit.models.** {
    kotlinx.serialization.KSerializer serializer(...);
}
