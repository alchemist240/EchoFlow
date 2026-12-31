# EchoFlow ProGuard / R8 Rules
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.kshitijai.echoflow.vault.** { *; }
-keep class com.kshitijai.echoflow.data.api.** { *; }

# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.kshitijai.echoflow.**$$serializer { *; }
-keepclassmembers class com.kshitijai.echoflow.** {
    *** Companion;
}
-keepclasseswithmembers class com.kshitijai.echoflow.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Tink & Keystore
-keep class com.google.crypto.tink.** { *; }
