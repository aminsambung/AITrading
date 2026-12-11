# 1. Simpan library Google GenAI yang baru
-keep class com.google.genai.** { *; }
-dontwarn com.google.genai.**

# 2. Simpan library Gson (Sangat Penting untuk GenAI)
-keep class com.google.gson.** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepattributes Signature
-keepattributes *Annotation*
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# 3. Simpan library AutoValue (Digunakan oleh GenAI)
-keep class com.google.auto.value.** { *; }
-dontwarn com.google.auto.value.**

# 4. Simpan library Coroutines
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# 5. Simpan library OkHttp (Biasanya dipakai GenAI untuk koneksi)
-dontwarn okhttp3.**
-dontwarn okio.**
