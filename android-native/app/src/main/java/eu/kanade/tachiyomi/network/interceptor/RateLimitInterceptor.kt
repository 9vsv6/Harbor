// Mihon's network/interceptor/RateLimitInterceptor.kt: older extensions call RateLimitInterceptorKt.rateLimit.
package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

fun OkHttpClient.Builder.rateLimit(
    permits: Int,
    period: Long = 1,
    unit: TimeUnit = TimeUnit.SECONDS,
): OkHttpClient.Builder = addInterceptor(RateLimitInterceptor(permits, period, unit))

class RateLimitInterceptor(
    private val permits: Int,
    period: Long,
    unit: TimeUnit,
) : Interceptor {
    private val periodMs = unit.toMillis(period)
    private val timestamps = ArrayDeque<Long>()

    override fun intercept(chain: Interceptor.Chain): Response {
        synchronized(this) {
            val now = System.currentTimeMillis()
            while (timestamps.isNotEmpty() && now - timestamps.first() >= periodMs) {
                timestamps.removeFirst()
            }
            if (timestamps.size >= permits) {
                val wait = periodMs - (now - timestamps.first())
                if (wait > 0) Thread.sleep(wait)
                timestamps.removeFirst()
            }
            timestamps.addLast(System.currentTimeMillis())
        }
        return chain.proceed(chain.request())
    }
}
