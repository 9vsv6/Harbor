package app.harbor.android.data

import app.harbor.android.data.Net.await
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** PC: lib/providers/{games,books,artists}.ts. No provider keys are embedded in the client. */
internal object HarborProfileFavorites {
    private val client = Net.client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val cache = linkedMapOf<String, Pair<Long, List<JsonObject>>>()
    private suspend fun request(url: String, body: String? = null): JsonElement = client.newCall(
        Request.Builder().url(url).apply { if (body != null) post(body.toRequestBody("text/plain".toMediaType())) }.build()
    ).await { response ->
        check(response.isSuccessful) { "Search could not be loaded. Try again." }
        Net.json.parseToJsonElement(response.body?.string().orEmpty())
    }

    suspend fun search(kind: String, query: String): List<JsonObject> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val key = "$kind:${q.lowercase(java.util.Locale.ROOT)}"
        cache[key]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60 * 1000 }?.let { return it.second }
        val result = when (kind) {
            "book" -> books(q)
            "music" -> artists(q)
            else -> profileResult { igdb(q) }.getOrElse { steam(q) }
        }
        if (cache.size >= 80) cache.remove(cache.keys.first())
        cache[key] = System.currentTimeMillis() to result
        return result
    }

    private fun entry(kind: String, id: String, name: String, image: String, sub: String?, url: String, source: String, fallback: String? = null) = buildJsonObject {
        put("kind", kind); put("id", id); put("name", name); put("image", image); put("sub", sub?.let(::JsonPrimitive) ?: JsonNull)
        put("url", url); put("source", source); if (fallback != null) put("imageFallback", fallback)
    }

    private suspend fun books(query: String): List<JsonObject> {
        val response = request("https://openlibrary.org/search.json?q=${HarborSocial.enc(query)}&fields=key,title,author_name,first_publish_year,cover_i,cover_edition_key&limit=24").jsonObject
        check(response["docs"] is JsonArray) { "Open Library sent an unexpected response." }
        return response.entries("docs").mapNotNull { book ->
            val id = book.text("key").removePrefix("/works/")
            val image = when {
                book.text("cover_i").isNotBlank() -> "https://covers.openlibrary.org/b/id/${book.text("cover_i")}-L.jpg?default=false"
                book.text("cover_edition_key").isNotBlank() -> "https://covers.openlibrary.org/b/olid/${book.text("cover_edition_key")}-L.jpg?default=false"
                else -> return@mapNotNull null
            }
            if (id.isBlank() || book.text("title").isBlank()) null else entry("book", "openlibrary:$id", book.text("title"), image,
                book.strings("author_name").firstOrNull(), "https://openlibrary.org${book.text("key")}", "openlibrary")
        }
    }

    private suspend fun artists(query: String): List<JsonObject> {
        val response = request("https://api.deezer.com/search/artist?q=${HarborSocial.enc(query)}&limit=24").jsonObject
        check(response["error"] == null && response["data"] is JsonArray) { "Deezer refused the search. Try again shortly." }
        return response.entries("data").mapNotNull { artist ->
            val image = listOf("picture_big", "picture_medium", "picture_xl").map { artist.text(it) }.firstOrNull { it.isNotBlank() && !it.contains("d41d8cd98f00b204e9800998ecf8427e") } ?: return@mapNotNull null
            if (artist.text("id").isBlank() || artist.text("name").isBlank()) null else entry("music", "deezer:${artist.text("id")}", artist.text("name"), image, null,
                artist.text("link", "https://www.deezer.com/artist/${artist.text("id")}"), "deezer")
        }.sortedByDescending { val name = it.text("name"); when { name.equals(query, true) -> 3; name.startsWith(query, true) -> 2; name.contains(query, true) -> 1; else -> 0 } }
    }

    private val excluded = Regex("\\b(soundtrack|ost|original score|demo|art\\s?book|wallpaper|dedicated server|trailer)\\b", RegexOption.IGNORE_CASE)
    private suspend fun igdb(query: String): List<JsonObject> {
        val escaped = query.replace('"', ' ').replace('\\', ' ')
        val response = request("https://harborcommunity.site/api/igdb/games", "search \"$escaped\"; fields name,slug,first_release_date,cover.image_id,external_games.category,external_games.uid; where version_parent = null; limit 24;")
        check(response is JsonArray) { "IGDB sent an unexpected response." }
        return response.mapNotNull { raw ->
            val game = raw as? JsonObject ?: return@mapNotNull null
            val name = game.text("name")
            if (name.isBlank() || excluded.containsMatchIn(name)) return@mapNotNull null
            val app = game.entries("external_games").firstOrNull { it.text("category") == "1" && it.text("uid").all(Char::isDigit) }?.text("uid")?.takeIf { it.isNotBlank() }
            val cover = game.record("cover").text("image_id").takeIf { it.isNotBlank() }?.let { "https://images.igdb.com/igdb/image/upload/t_cover_big_2x/$it.jpg" }
            val image = app?.let { "https://cdn.cloudflare.steamstatic.com/steam/apps/$it/library_600x900_2x.jpg" } ?: cover.orEmpty()
            val year = game.text("first_release_date").toLongOrNull()?.let { java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneOffset.UTC).year.toString() }
            entry("game", "igdb:${game.text("id")}", name, image, year, "https://www.igdb.com/games/${game.text("slug")}", "igdb", cover?.takeIf { it != image })
        }
    }

    private suspend fun steam(query: String): List<JsonObject> = request("https://store.steampowered.com/api/storesearch/?term=${HarborSocial.enc(query)}&cc=us&l=en").jsonObject.entries("items").mapNotNull { game ->
        if (game.text("type") != "app" || game.text("id").isBlank() || game.text("name").isBlank() || excluded.containsMatchIn(game.text("name"))) null
        else entry("game", "steam:${game.text("id")}", game.text("name"), "https://cdn.cloudflare.steamstatic.com/steam/apps/${game.text("id")}/library_600x900_2x.jpg", null,
            "https://store.steampowered.com/app/${game.text("id")}", "steam", game.text("tiny_image").takeIf { it.startsWith("https://") })
    }.take(24)
}
