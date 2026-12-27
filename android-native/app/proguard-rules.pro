# kotlinx.serialization keeps generated serializers for @Serializable classes.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class app.harbor.android.** {
    *** Companion;
}
-keepclasseswithmembers class app.harbor.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Named only in the manifest's Cast meta-data, which R8 doesn't follow.
-keep class app.harbor.android.player.CastOptionsProvider { *; }

# NewPipeExtractor (trailers) runs YouTube's player JavaScript through Rhino, which reaches
# into its own classes by reflection and names desktop-only Java APIs it never uses here.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.tools.**
-dontwarn jdk.dynalink.**

# harbor-core over JNI: the native methods and the class that holds them.
-keep class app.harbor.android.data.HarborCore { native <methods>; }
-keep class app.harbor.android.data.TorrentEngine { native <methods>; }

# Cloudstream extensions (.cs3) are loaded at run time and link against these by name, so none of
# their classes or members may be removed or renamed: Cloudstream's library and the app-class
# stand-ins (com.lagradost.*), and every library an extension may call through them.
-keep class com.lagradost.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.fleeksoft.ksoup.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class me.xdrop.fuzzywuzzy.** { *; }
-keep class dev.whyoleg.cryptography.** { *; }
-keep class io.ktor.** { *; }
-keep class androidx.preference.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.appcompat.** { *; }
-keep class androidx.fragment.** { *; }
-keep class com.google.android.material.** { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod, KotlinMetadata
-dontwarn com.lagradost.**
-dontwarn com.fasterxml.jackson.**
-dontwarn dev.whyoleg.cryptography.**
-dontwarn io.ktor.**
-dontwarn org.jspecify.annotations.**

# Subtitle sync & external audio sync entry points are looked up by their JNI names.
-keep class app.harbor.android.player.AudioSync { native <methods>; }
-keep class app.harbor.android.player.WhisperNative { native <methods>; }
-keep class app.harbor.android.player.ExternalAudioNative { native <methods>; }
-keep interface app.harbor.android.player.ExternalAudioNative$ProgressCallback { *; }
-keep class * implements app.harbor.android.player.ExternalAudioNative$ProgressCallback {
    public void onProgress(java.lang.String, double);
}

# Moonshine's native code builds its transcript objects (Transcript, TranscriptLine, WordTiming…)
# and calls back into the library by name.
-keep class ai.moonshine.voice.** { *; }
-dontwarn ai.moonshine.voice.**

# ONNX Runtime's native code (manga page upscaling) looks its Java classes up by name: with one renamed,
# Android ends the whole app.
-keep class ai.onnxruntime.** { *; }

# zstd-jni's native code reaches its Java classes by name (anime identity database).
-keep class com.github.luben.zstd.** { *; }
-dontwarn com.github.luben.zstd.**

# Tachiyomi / Mihon extensions (tachiyomix 1.6) are loaded at run time and link against Mihon's own
# classes by name: the source API, network helpers, Injekt and RxJava 1. Keep all of them, and the
# OkHttp 5 compression add-ons (Brotli, Zstd) that keiyoushi's generated client names directly.
-keep class eu.kanade.tachiyomi.** { *; }
-keep interface eu.kanade.tachiyomi.** { *; }
-keep class uy.kohesive.injekt.** { *; }
-keep class rx.** { *; }
-keep class com.squareup.zstd.** { *; }
-keep class org.brotli.** { *; }
-dontwarn rx.**
-dontwarn com.squareup.zstd.**
-dontwarn org.brotli.**

# pdfbox-android (eBook PDF text) only uses the JPEG 2000 decoder when a PDF has JPX images, and that
# optional library isn't bundled; such images are skipped instead of failing the release build.
-dontwarn com.gemalto.jp2.**

# Called only by manga extensions, and by its own native code.
-keep class app.cash.quickjs.** { *; }
