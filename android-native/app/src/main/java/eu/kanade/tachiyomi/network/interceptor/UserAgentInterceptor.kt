// Mihon's eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor (required by tachiyomix 1.6 extensions):
// requests without a User-Agent, or with OkHttp's own, get the app's default one.
package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response

class UserAgentInterceptor(private val defaultUserAgentProvider: () -> String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val current = request.header("User-Agent")
        if (!current.isNullOrBlank() && !current.startsWith("okhttp/")) return chain.proceed(request)
        return chain.proceed(
            request.newBuilder()
                .removeHeader("User-Agent")
                .addHeader("User-Agent", defaultUserAgentProvider())
                .build(),
        )
    }
}
