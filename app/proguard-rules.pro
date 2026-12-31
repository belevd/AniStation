# Preserve readable stacktraces for CrashActivity diagnostics on TV
-keepattributes SourceFile,LineNumberTable,*Annotation*,InnerClasses,Signature,EnclosingMethod

# Keep kotlinx.serialization models & generated serializers
-dontnote kotlinx.serialization.AnnotationsKt
-keep @kotlinx.serialization.Serializable class com.anistation.tv.** { *; }
-keep,includedescriptorclasses class com.anistation.tv.**$$serializer { *; }
-keepclassmembers class com.anistation.tv.** {
    *** Companion;
}
-keepclasseswithmembers class com.anistation.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WorkManager CoroutineWorker subclasses (instantiated via reflection)
-keep class com.anistation.tv.background.** extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Media3 GL effects / custom player effects
-keep class com.anistation.tv.player.AnimeUpscalerGlEffect { *; }

# Keep AndroidX Startup / custom initializers safely
-keep class * extends androidx.startup.Initializer {
    <init>();
}

# Suppress harmless optional platform warnings from OkHttp / Conscrypt / Coroutines
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
