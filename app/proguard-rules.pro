# AndroidX WorkManager & Startup reflective classes
-keep class androidx.work.impl.WorkDatabase_Impl { <init>(); }
-keep class * extends androidx.work.CoroutineWorker { <init>(...); }
-keep class * implements androidx.startup.Initializer { <init>(); *; }

# Google ML Kit reflective ComponentRegistrars & bundled Chinese OCR JNI classes
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
