# Keep kotlinx.serialization & data models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.clover.app.**$$serializer { *; }
-keepclassmembers class com.clover.app.** { *** Companion; }
-keepclasseswithmembers class com.clover.app.** { kotlinx.serialization.KSerializer serializer(...); }
