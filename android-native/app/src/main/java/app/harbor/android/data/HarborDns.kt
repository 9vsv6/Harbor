package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The phone's own DNS first. When it can't find one of Harbor's own servers (an ISP, carrier or
 * Private DNS resolver that has no answer for harborcommunity.site, issue #8), the address is
 * asked of DNS-over-HTTPS at Cloudflare and Google instead, reached by their IP addresses so that
 * lookup needs no DNS of its own. Every other host keeps the system answer, failures included.
 *
 * Without this, the Trakt and MAL token proxies, the Harbor account, cloud sync and the community
 * features all fail on such networks with "Unable to resolve host", although the server is up.
 */
object HarborDns : Dns {
    /** Harbor's own domains, with every subdomain (sync., bugs., ...). */
    private val harborDomains = listOf("harborcommunity.site")

    /** JSON DNS-over-HTTPS endpoints on IP literals; each certificate names its IP. */
    private val resolvers = listOf(
        "https://1.1.1.1/dns-query",
        "https://8.8.8.8/resolve",
        "https://1.0.0.1/dns-query",
        "https://8.8.4.4/resolve",
    )

    private const val MIN_TTL_S = 60L
    private const val MAX_TTL_S = 3_600L

    /** Its own small client: Net.client uses this resolver, so it can't be used to run it. */
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private class Cached(val addresses: List<InetAddress>, val until: Long)
    private val cache = ConcurrentHashMap<String, Cached>()

    internal fun covered(hostname: String): Boolean {
        val host = hostname.trimEnd('.').lowercase(Locale.ROOT)
        return harborDomains.any { host == it || host.endsWith(".$it") }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val systemFailure = try {
            return Dns.SYSTEM.lookup(hostname)
        } catch (e: UnknownHostException) {
            e
        }
        if (!covered(hostname)) throw systemFailure
        val key = hostname.trimEnd('.').lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { it.until > now }?.let { return it.addresses }
        for (resolver in resolvers) {
            val answer = runCatching { ask(resolver, key) }.getOrNull() ?: continue
            if (answer.first.isEmpty()) continue
            cache[key] = Cached(answer.first, now + answer.second * 1000)
            return answer.first
        }
        throw systemFailure
    }

    private fun ask(resolver: String, host: String): Pair<List<InetAddress>, Long>? {
        val request = Request.Builder()
            .url("$resolver?name=$host&type=A")
            .header("Accept", "application/dns-json")
            .header("User-Agent", Net.USER_AGENT)
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            parseAnswer(response.body?.string() ?: return null)
        }
    }

    /**
     * The usable IPv4 addresses in a JSON DNS answer, with how long to keep them (its smallest
     * TTL, between 1 minute and 1 hour). Only public addresses count: a filtering resolver's
     * 0.0.0.0 or private-range "block page" answer is treated as no answer.
     */
    internal fun parseAnswer(body: String): Pair<List<InetAddress>, Long>? {
        val json = runCatching { Net.json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        if (json["Status"]?.jsonPrimitive?.intOrNull != 0) return null
        val records = (json["Answer"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it["type"]?.jsonPrimitive?.intOrNull == 1 }
        val addresses = records.mapNotNull { ipv4(it["data"]?.jsonPrimitive?.contentOrNull) }
            .filter(PlaybackRedirect::publicAddress)
            .distinct()
        if (addresses.isEmpty()) return null
        val ttl = records.mapNotNull { it["TTL"]?.jsonPrimitive?.longOrNull }.minOrNull() ?: MIN_TTL_S
        return addresses to ttl.coerceIn(MIN_TTL_S, MAX_TTL_S)
    }

    /** A dotted IPv4 literal as an address, built from its bytes so nothing is looked up. */
    internal fun ipv4(text: String?): InetAddress? {
        val parts = text?.trim()?.split('.')?.takeIf { it.size == 4 } ?: return null
        val bytes = parts.map { part ->
            if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return null
            part.toInt().takeIf { it in 0..255 }?.toByte() ?: return null
        }
        return InetAddress.getByAddress(bytes.toByteArray())
    }
}
