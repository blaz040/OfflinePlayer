# SSHJ / BouncyCastle / EdDSA (SFTP on Android)
-keep class net.schmizz.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.i2p.crypto.** { *; }
-keep class org.apache.commons.net.** { *; }
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.sasl.**
-dontwarn javax.security.auth.login.**
-dontwarn sun.security.x509.**
-dontwarn java.lang.management.**
-dontwarn org.slf4j.impl.**

# Jellyfin Media3 FFmpeg Audio Decoder (loaded reflectively by DefaultRenderersFactory)
-keepclassmembers class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer {
    <init>(android.os.Handler, androidx.media3.decoder.audio.AudioRendererEventListener, androidx.media3.decoder.audio.AudioProcessor[]);
}
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keepclasseswithmembernames class androidx.media3.decoder.ffmpeg.** {
    native <methods>;
}
-dontnote androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer

# kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.offlineplayer.**$$serializer { *; }
-keepclassmembers class com.offlineplayer.** {
    *** Companion;
}
-keepclasseswithmembers class com.offlineplayer.** {
    kotlinx.serialization.KSerializer serializer(...);
}
