# BoiPoka Studio v14 ProGuard / R8 Rules
# Enables safe release shrinking while preserving Room, Firestore POJOs, PDFBox, ML Kit, MediaCompat, and Firebase AI Logic.

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Firestore POJO models used with DocumentSnapshot.toObjects(...)
-keep class com.example.data.cloud.** { *; }
-keep @androidx.annotation.Keep class * { *; }

# Room database & entities
-keep class com.example.data.local.**Entity { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# PDFBox Android font & rendering internals
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**

# Firebase AI Logic & App Check
-keep class com.google.firebase.ai.** { *; }
-keep class com.google.firebase.appcheck.** { *; }

# Google ML Kit Translation & Text Recognition
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# AndroidX MediaSession / MediaStyle notification controls
-keep class androidx.media.** { *; }
-keep class android.support.v4.media.** { *; }
-dontwarn androidx.media.**
