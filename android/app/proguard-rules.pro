# R8 para la build release (más rápida y fluida que la debug).

# kotlinx.serialization: conservar los serializadores generados de nuestras clases @Serializable
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.extralife.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.extralife.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.extralife.app.**$$serializer { *; }

# Servicios y receptores declarados en el manifiesto (por si acaso)
-keep class com.extralife.app.sync.TransferJobService
-keep class com.extralife.app.sync.CancelTransferReceiver

# OkHttp / Okio (avisos opcionales de plataformas)
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Trazas de error legibles (nombres de clase y números de línea) en el registro de fallos
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
