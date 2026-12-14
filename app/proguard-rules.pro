# BoiPoka Studio v14.1.0 ProGuard / R8 Release Keep Rules
# Preserves runtime reflection, SPI/ServiceLoader providers, serialization, native JNI bridges,
# and Firebase/Room/Compose/CredentialManager/PDFBox/ML Kit internals under R8 full mode.

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations,*Annotation*

# App components declared in AndroidManifest.xml
-keep class com.example.MainActivity { *; }
-keep class com.example.data.audio.ReadAlongAudioService { *; }
-keep class com.example.data.pdf.BanglaPdfConversionService { *; }
-keep class com.example.data.local.ReadingReminderReceiver { *; }
-keep class com.example.widget.BoiPokaHomeWidgetProvider { *; }
-keep class * extends androidx.startup.Initializer { *; }

# Room database, KSP-generated _Impl classes, entities & DAOs
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.example.data.local.**_Impl { *; }
-keep class com.example.data.local.**Entity { *; }
-keep class com.example.data.local.**Dao { *; }
-keep class com.example.data.local.**Dao_Impl { *; }
-dontwarn androidx.room.paging.**

# Firestore POJO models used with DocumentSnapshot.toObjects(...)
-keep class com.example.data.cloud.** { *; }
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Firebase Core, Auth, Firestore, AI Logic, App Check & reCAPTCHA Enterprise
-keep class com.google.firebase.** { *; }
-keep class com.google.android.recaptcha.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.recaptcha.**
-dontwarn io.grpc.**
-dontwarn com.google.protobuf.**

# Firebase AI Logic internal Ktor client & kotlinx.serialization SPI/reflection
-keep class io.ktor.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    *** serializer(...);
}
-keepclassmembers class **$Companion {
    *** serializer(...);
}
-dontwarn io.ktor.**
-dontwarn kotlinx.serialization.**

# Jetpack Credential Manager & Google Identity Services (Play Services SPI)
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn androidx.credentials.**

# Kotlin Coroutines & DataStore Preferences (ServiceLoader & Protobuf Lite)
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class androidx.datastore.** { *; }
-keep class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite { *; }
-dontwarn kotlinx.coroutines.**

# PDFBox-Android, FontBox & Harmony font/color rendering internals
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# Google ML Kit Translation & Text Recognition (reflection & JNI bridges)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# AndroidX MediaSession / MediaStyle notification controls
-keep class androidx.media.** { *; }
-keep class android.support.v4.media.** { *; }
-dontwarn androidx.media.**
