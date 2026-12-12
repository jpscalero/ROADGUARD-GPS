# ROADGUARD GPS — ProGuard / R8 Rules

-keep class com.roadguard.core.** { *; }
-keep class com.roadguard.gps.navigation.NavigationUiState { *; }

# MapLibre Native Android SDK
-dontwarn org.maplibre.**
-keep class org.maplibre.android.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Signature
-keepattributes *Annotation*

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.flow.**
