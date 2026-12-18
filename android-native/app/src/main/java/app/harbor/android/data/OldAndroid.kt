package app.harbor.android.data

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset

/**
 * Stand-ins for Java calls that only exist from Android 13 on. NewPipeExtractor makes them for every
 * YouTube video; the build points its calls here (see NewPipeOnOldAndroid in build.gradle.kts).
 */
object OldAndroid {
    @JvmStatic fun decode(text: String, charset: Charset): String = URLDecoder.decode(text, charset.name())
    @JvmStatic fun encode(text: String, charset: Charset): String = URLEncoder.encode(text, charset.name())
}
