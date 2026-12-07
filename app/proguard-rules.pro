# Keep kotlinx.serialization DTOs and Room entities
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class cz.daciaspring.app.data.api.dto.**$$serializer { *; }
-keepclassmembers class cz.daciaspring.app.data.api.dto.** {
    *** Companion;
}
-keepclasseswithmembers class cz.daciaspring.app.data.api.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}
