# Regras mantidas simples: o app não usa reflexão para modelos.
-keepattributes *Annotation*
-keep class com.micaelsan.acabei.data.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
