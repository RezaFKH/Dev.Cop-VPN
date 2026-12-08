# Preserve readable stack traces in release builds
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# Kotlinx Serialization
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.devcop.app.**$$serializer { *; }
-keepclassmembers class com.devcop.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.devcop.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Kwik / Agent15 / QPACK service providers & reflection-loaded loggers/TLS classes
-keep class tech.kwik.** { *; }
-dontwarn tech.kwik.**
-dontwarn java.lang.management.**
-dontwarn javax.management.**
-dontwarn javax.naming.**
-dontwarn org.slf4j.**

# Keep custom TLS X.509 managers and Android entrypoints
-keep class * extends javax.net.ssl.X509ExtendedKeyManager
-keep class * implements javax.net.ssl.X509TrustManager
-keep class com.devcop.app.MainActivity
-keep class com.devcop.app.service.VpnForegroundService
