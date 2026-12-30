package io.github.imafdi.hum

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; isLenient = true }

/** The JSON API youtube.com itself uses. No key or account needed. */
class YouTubeApi(private val client: OkHttpClient, val gate: Gate) {
    /** Search filters, in YouTube's own encoding. All of them return only videos. */
    enum class Length(val code: String) { ANY("EgIQAQ=="), UNDER_4_MINUTES("EgQQARgB"), FROM_4_TO_20_MINUTES("EgQQARgD") }

    class PlaylistError(message: String) : IOException(message)

    suspend fun search(query: String, length: Length = Length.ANY): List<Track> =
        tracks(post("search", mapOf("query" to query, "params" to length.code)), "videoRenderer")

    class SearchPage(val tracks: List<Track>, val next: String?)

    suspend fun searchPage(query: String) = page(post("search", mapOf("query" to query, "params" to Length.ANY.code)))
    suspend fun more(token: String) = page(post("search", mapOf("continuation" to token)))
    // Menus and filters carry tokens too. The one that continues the list stands in an entry of its own.
    private fun page(json: JsonElement) = SearchPage(tracks(json, "videoRenderer"), all("continuationItemRenderer", json).firstNotNullOfOrNull { item -> all("continuationCommand", item).firstNotNullOfOrNull { it["token"].text() } })

    enum class Order(val code: String) { VIEWS("CAMSAhAB"), THIS_YEAR("EgQIBRAB") }

    /** Videos with the age YouTube gives them, such as "3 weeks ago". */
    suspend fun dated(query: String, order: Order): List<Pair<Track, String>> =
        all("videoRenderer", post("search", mapOf("query" to query, "params" to order.code))).mapNotNull { video -> fromVideo(video)?.let { it to label(video["publishedTimeText"]).orEmpty() } }

    suspend fun playlists(query: String): List<OnlinePlaylist> = playlists(post("search", mapOf("query" to query, "params" to "EgIQAw==")))

    /** A few songs from each search in turn, such as two favourite artists and a language. */
    suspend fun blend(queries: List<String>): List<Track> = coroutineScope {
        // By turns short and longer ones. Without a length, YouTube answers with hour-long mixes.
        val found = queries.mapIndexed { i, query -> async { runCatching { search(query, if (i % 2 == 0) Length.UNDER_4_MINUTES else Length.FROM_4_TO_20_MINUTES).filter(::isSingleSong) }.onFailure { if (it !is IOException) throw it } } }.map { it.await() }
        val lists = found.mapNotNull { it.getOrNull() }
        if (lists.isEmpty()) found.first().getOrThrow()
        (0 until 20).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.distinctBy(TasteModel::song)
    }

    /** Single songs, without Shorts and hour-long compilations. */
    suspend fun songs(query: String): List<Track> = coroutineScope {
        val short = async { search(query, Length.UNDER_4_MINUTES).filter { it.duration >= 90 } }
        val long = async { search(query, Length.FROM_4_TO_20_MINUTES).filter { it.duration <= 480 } }
        val (a, b) = short.await() to long.await()
        (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }
    }

    /** YouTube's endless mix for a video. Starts with the video itself. */
    suspend fun mix(id: String): List<Track> =
        tracks(post("next", mapOf("videoId" to id, "playlistId" to "RD$id")), "playlistPanelVideoRenderer")

    /** The video itself, for a pasted link. */
    suspend fun video(id: String): Track? = search(id).firstOrNull { it.id == id }

    /** A public or unlisted playlist, up to 2000 tracks. */
    suspend fun playlist(id: String): Pair<String, List<Track>> {
        var page = post("browse", mapOf("browseId" to "VL$id"))
        val name = all("playlistMetadataRenderer", page).firstNotNullOfOrNull { it["title"].text() } ?: "YouTube Playlist"
        val tracks = LinkedHashMap<String, Track>()
        // Pages can also carry recommendations. Only items that link into this playlist belong to it.
        fun members(page: JsonElement) = all("lockupViewModel", page).filter { item ->
            all("watchEndpoint", item["rendererContext"]).any { it["playlistId"].text() == id }
        }
        pages@ for (i in 0 until 20) {
            members(page).mapNotNull(::fromLockup).forEach { tracks.putIfAbsent(it.id, it) }
            // A page has several continuations: one for the playlist, others for recommendations.
            for (token in all("continuationCommand", page).mapNotNull { it["token"].text() }.toSet()) {
                val next = post("browse", mapOf("continuation" to token))
                if (members(next).isNotEmpty()) { page = next; continue@pages }
            }
            break
        }
        if (tracks.isEmpty()) throw PlaylistError("Hum can't open this playlist. Check that it's public or unlisted on YouTube.")
        return name to tracks.values.toList()
    }

    class Channel(val name: String, val photo: String?, val isArtist: Boolean)

    /** Channels for a name. `isArtist` is YouTube's own music badge. */
    suspend fun channels(query: String): List<Channel> =
        all("channelRenderer", post("search", mapOf("query" to query, "params" to "EgIQAg=="))).mapNotNull { channel ->
            val name = label(channel["title"]) ?: return@mapNotNull null
            val sizes = ((channel["thumbnail"] as? JsonObject)?.get("thumbnails") as? JsonArray)?.filterIsInstance<JsonObject>()
            val url = sizes?.lastOrNull()?.get("url").text()
            Channel(TitleCleaner.cleanChannel(name), url?.let { if (it.startsWith("//")) "https:$it" else it },
                all("metadataBadgeRenderer", channel["ownerBadges"]).any { it["style"].text() == "BADGE_STYLE_TYPE_VERIFIED_ARTIST" })
        }

    /** The picture of the artist's own channel. */
    suspend fun artistPhoto(name: String): String? {
        val matches = channels(name).filter { name.key().isNotEmpty() && it.name.key().startsWith(name.key()) }
        return (matches.firstOrNull { it.isArtist } ?: matches.firstOrNull())?.photo
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://suggestqueries.google.com/complete/search".toHttpUrl().newBuilder()
            .addQueryParameter("client", "firefox").addQueryParameter("ds", "yt").addQueryParameter("oe", "utf-8").addQueryParameter("q", query).build()
        val answer = client.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
        ((json.parseToJsonElement(answer) as? JsonArray)?.getOrNull(1) as? JsonArray)?.mapNotNull { it.text() }.orEmpty()
    }

    /** YouTube sometimes refuses one request and answers the next. If the listener is waiting, it's worth one more try. */
    private suspend fun post(endpoint: String, body: Map<String, String>): JsonElement = try {
        send(endpoint, body)
    } catch (e: Limited) {
        if (currentCoroutineContext()[Optional.Key] != null) throw e
        delay(2000)
        send(endpoint, body)
    }

    private suspend fun send(endpoint: String, body: Map<String, String>): JsonElement = gate.run {
        withContext(Dispatchers.IO) {
            val content = buildJsonObject {
                body.forEach { (key, value) -> put(key, value) }
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB"); put("clientVersion", "2.20250101.00.00"); put("hl", "en")
                        put("gl", Locale.getDefault().country.ifEmpty { "US" })
                    }
                }
            }.toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false").post(content).build()
            client.newCall(request).execute().use { answer ->
                gate.check(answer.code, endpoint)
                json.parseToJsonElement(answer.body.string())
            }
        }
    }

    companion object {
        /** Finds every `renderer` object at any depth, so layout changes around them don't matter. */
        fun tracks(node: JsonElement, renderer: String): List<Track> =
            all(renderer, node).mapNotNull(::fromVideo).distinctBy { it.id }

        fun all(key: String, node: JsonElement?): List<JsonObject> = buildList {
            fun walk(node: JsonElement?) {
                when (node) {
                    is JsonArray -> node.forEach(::walk)
                    // Keep going below a match: YouTube nests objects inside others of the same name.
                    is JsonObject -> node.forEach { (name, value) -> if (name == key && value is JsonObject) add(value); walk(value) }
                    else -> {}
                }
            }
            walk(node)
        }

        private fun fromVideo(video: JsonObject): Track? {
            // Live streams have no length. They can't be played as audio, so they're left out.
            val length = label(video["lengthText"]) ?: return null
            return Track(video["videoId"].text() ?: return null, label(video["title"]) ?: return null, label(video["shortBylineText"]).orEmpty(), seconds(length))
        }

        private fun fromLockup(item: JsonObject): Track? {
            val details = all("lockupMetadataViewModel", item).firstOrNull() ?: return null
            val title = (details["title"] as? JsonObject)?.get("content").text() ?: return null
            val length = all("thumbnailBadgeViewModel", item).firstNotNullOfOrNull { badge -> badge["text"].text()?.takeIf { ':' in it } } ?: return null
            return Track(item["contentId"].text() ?: return null, title, byline(details), seconds(length))
        }

        /** The channel below the title. */
        private fun byline(details: JsonObject): String {
            val rows = all("contentMetadataViewModel", details).firstOrNull()?.get("metadataRows") as? JsonArray
            val part = ((rows?.firstOrNull() as? JsonObject)?.get("metadataParts") as? JsonArray)?.firstOrNull() as? JsonObject
            return (part?.get("text") as? JsonObject)?.get("content").text().orEmpty()
        }

        private val collection = Regex("\\b(songs|hits|playlist|jukebox|mash-?up|non-?stop|top \\d+)\\b", RegexOption.IGNORE_CASE)
        /** Not "Most Streamed Indian Songs 2026" and the like, which are charts and medleys. */
        fun isSingleSong(track: Track) = track.duration in 90.0..480.0 && !track.isSpoken && track.tag != "Mix" && !track.name.contains(collection)

        private val picture = Regex("/vi/([\\w-]{11})/")
        fun playlists(json: JsonElement): List<OnlinePlaylist> = all("lockupViewModel", json).mapNotNull { item ->
            // "RD…" are endless mixes, which can't be saved.
            val id = item["contentId"].text()?.takeIf { it.startsWith("PL") || it.startsWith("OLAK") } ?: return@mapNotNull null
            val details = all("lockupMetadataViewModel", item).firstOrNull() ?: return@mapNotNull null
            val name = (details["title"] as? JsonObject)?.get("content").text() ?: return@mapNotNull null
            val count = all("thumbnailBadgeViewModel", item).firstNotNullOfOrNull { it["text"].text() }?.filter(Char::isDigit)?.toIntOrNull() ?: 0
            val url = all("thumbnailViewModel", item).firstNotNullOfOrNull { (((it["image"] as? JsonObject)?.get("sources") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("url").text() }
            OnlinePlaylist(id, name, byline(details), count, url?.let { picture.find(it) }?.let { Track(it.groupValues[1], name, "", 0.0) })
        }

        private fun seconds(clock: String) = clock.split(':').fold(0.0) { sum, part -> sum * 60 + (part.trim().toDoubleOrNull() ?: 0.0) }

        private fun label(node: JsonElement?): String? {
            val item = node as? JsonObject ?: return null
            return item["simpleText"].text() ?: (item["runs"] as? JsonArray)?.joinToString("") { (it as? JsonObject)?.get("text").text().orEmpty() }
        }
    }
}

fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

/** The video and playlist a pasted link points to. */
data class YouTubeLink(val video: String?, val playlist: String?) {
    companion object {
        fun parse(text: String): YouTubeLink? {
            val url = text.trim().let { if ("://" in it) it else "https://$it" }.toHttpUrlOrNull() ?: return null
            if (url.host != "youtu.be" && url.host != "youtube.com" && !url.host.endsWith(".youtube.com")) return null
            val path = url.pathSegments.filter { it.isNotEmpty() }
            val video = url.queryParameter("v") ?: when {
                url.host == "youtu.be" -> path.firstOrNull()
                path.firstOrNull() in setOf("shorts", "live", "embed") -> path.getOrNull(1)
                else -> null
            }
            // "RD…" lists are endless mixes, not playlists.
            val playlist = url.queryParameter("list")?.takeUnless { it.startsWith("RD") }
            return if (video == null && playlist == null) null else YouTubeLink(video, playlist)
        }
    }
}

/** Loads mixes and search shelves, and remembers them while the app runs. Artist photos and covers are kept for longer. */
class Catalog(private val api: YouTubeApi, private val store: Store) {
    private class Loaded(val tracks: List<Track>, val at: Long)
    @Serializable private data class Cover(val query: String, val made: Long, val track: Track)

    private val cache = ConcurrentHashMap<TrackSource, Loaded>()
    private val lookups = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val photos = ConcurrentHashMap(store.getString("artistPhotos")?.let { json.decodeFromString<Map<String, String>>(it) }.orEmpty())

    suspend fun tracks(source: TrackSource): List<Track> {
        cache[source]?.let { if (it.at > System.currentTimeMillis() - 3_600_000) return it.tracks }
        val tracks = when (source) {
            is TrackSource.Mix -> api.mix(source.seed.id)
            is TrackSource.Search -> source.parts.let { if (it.size > 1) api.blend(it) else if (source.songsOnly) api.songs(source.query) else api.search(source.query) }
            is TrackSource.Top -> return artist(source.name).top
            is TrackSource.Online -> api.playlist(source.list.id).second
            else -> emptyList()
        }
        if (tracks.isNotEmpty()) cache[source] = Loaded(tracks, System.currentTimeMillis())
        return tracks
    }

    private val artists = ConcurrentHashMap<String, Pair<ArtistInfo, Long>>()

    /** The artist page, remembered for an hour. */
    suspend fun artist(name: String): ArtistInfo {
        artists[name]?.let { (info, at) -> if (at > System.currentTimeMillis() - 3_600_000) return info }
        return ArtistInfo.load(name, api).also { if (it.top.isNotEmpty()) artists[name] = it to System.currentTimeMillis() }
    }

    /** A search already brings the pictures of the artists it finds. */
    fun remember(channels: List<YouTubeApi.Channel>) {
        channels.filter { it.isArtist && it.photo != null }.forEach { photos.putIfAbsent(it.name.key(), it.photo!!) }
        store.putString("artistPhotos", json.encodeToString(photos.toMap()))
    }

    /** Each artist is looked up only once. */
    suspend fun photo(artist: String): String? {
        val key = artist.key()
        (photos[key] ?: ArtistGuide.photos[key])?.let { return it }
        val mine = CompletableDeferred<String?>()
        lookups.putIfAbsent(key, mine)?.let { return it.await() }
        var url: String? = null
        try { url = optionally { api.artistPhoto(artist) } } catch (_: IOException) {} finally { lookups.remove(key); mine.complete(url) }
        if (url != null) { photos[key] = url; store.putString("artistPhotos", json.encodeToString(photos.toMap())) }
        return url
    }

    /** The first song of a mix, for its picture. Kept for a week so that Home doesn't search for it every time. */
    suspend fun cover(source: TrackSource.Search): Track? {
        val key = "cover." + source.name
        val saved = store.getString(key)?.let { runCatching { json.decodeFromString<Cover>(it) }.getOrNull() }
        if (saved != null && saved.query == source.query && saved.made > System.currentTimeMillis() - 7 * DAY &&
            cache[source].let { it == null || it.tracks.first() == saved.track }) return saved.track
        // A blend starts with the first song of its first search. The other searches can wait until it's opened.
        val first = try { optionally { if (source.parts.size > 1) api.search(source.parts[0], YouTubeApi.Length.UNDER_4_MINUTES).firstOrNull(YouTubeApi::isSingleSong) else tracks(source).firstOrNull() } } catch (_: IOException) { null } ?: return null
        store.putString(key, json.encodeToString(Cover(source.query, System.currentTimeMillis(), first)))
        return first
    }
}

const val DAY = 86_400_000L
