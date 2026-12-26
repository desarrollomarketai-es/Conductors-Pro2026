# Reglas R8 / ProGuard — Conductores Pro (com.marketai.conductorespro)
# Justificadas estrictamente por las dependencias reales de app/build.gradle.kts.

# 1. Trazas de error legibles (mantener números de línea y ocultar rutas locales)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 2. Metadatos necesarios para Kotlin, Room y kotlinx.serialization
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations

# 3. kotlinx.serialization (BackupV2, TripRecord, modelos de datos y navegación tipada)
-keepattributes *Annotation*
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.data.model.**$$serializer { *; }
-keepclassmembers class com.example.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.domain.**$$serializer { *; }
-keepclassmembers class com.example.domain.** {
    *** Companion;
}

# 4. Room Database (AppDatabase, DAOs y entidades)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# 5. MapLibre Android SDK (reflexión JNI/nativa para mapas OpenFreeMap)
-keep class org.maplibre.android.** { *; }
-dontwarn org.maplibre.android.**
-dontwarn com.google.gson.**

# 6. Google Play Services ML Kit Text Recognition (OCR on-device)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-dontwarn com.google.mlkit.**

# 7. Servicios y receptores declarados en AndroidManifest.xml
-keep class com.example.CalculadoraApp { *; }
-keep class com.example.MainActivity { *; }
-keep class com.example.domain.ScreenCaptureService { *; }
-keep class com.example.domain.FloatingHubService { *; }
-keep class com.example.domain.TripLocationTrackingService { *; }
-keep class com.example.domain.TripOfferAccessibilityService { *; }
-keep class com.example.domain.TripNotificationListenerService { *; }
-keep class com.example.domain.MultiAppReceiver { *; }
-keep class com.example.hub.model.** { *; }
