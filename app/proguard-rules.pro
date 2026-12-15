# Keep kotlinx serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.anistation.tv.**$$serializer { *; }
-keepclassmembers class com.anistation.tv.** {
    *** Companion;
}
-keepclasseswithmembers class com.anistation.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}
