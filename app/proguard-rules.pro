# Simpan library Google GenAI yang baru
-keep class com.google.genai.** { *; }
-dontwarn com.google.genai.**

# Simpan library Coroutines
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Simpan kelas-kelas dari library Gemini AI
-keep class com.google.ai.client.generativeai.** { *; }
-dontwarn com.google.ai.client.generativeai.**

# Simpan kelas Kotlin Coroutines
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Simpan kelas untuk JSON serialization (jika ada)
-keepattributes *Annotation*
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
