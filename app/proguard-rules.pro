# Preserve Media3 ExoPlayer classes referenced via reflection if release minification is used
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
