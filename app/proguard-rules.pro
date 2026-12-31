# Keep MapLibre, OkHttp, and Android Auto Car App classes
-keepattributes *Annotation*,Signature
-keep class androidx.car.app.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class org.maplibre.** { *; }
