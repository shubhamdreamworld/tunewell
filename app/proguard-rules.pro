# LibVLC calls back into these classes from native code.
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**
# Media3 finds the FFmpeg renderer by reflection; JNI also needs its natives.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
