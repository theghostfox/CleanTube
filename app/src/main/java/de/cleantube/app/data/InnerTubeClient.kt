package de.cleantube.app.data

import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest

/** Der Server war erreichbar, hat aber abgelehnt – etwas anderes als eine fehlende Verbindung. */
class HttpStatusException(val code: Int, message: String) : IOException(message)

/**
 * Optionaler authentifizierter InnerTube-Client (SAPISIDHASH) für:
 * - Personalisierten Home-Feed ("FEwhat_to_watch")
 * - Echte YouTube-Abo-Box ("FEsubscriptions")
 * - Exaktes Upload-Datum für Feed-Karten
 */
class InnerTubeClient(
    private val okHttp: OkHttpClient,
    private val cookieProvider: () -> String
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun buildSapisidHash(cookieHeader: String): String? {
        val match = Regex("(?:^|;\\s*)(?:__Secure-3PAPISID|SAPISID|__Secure-1PAPISID)=([^;]+)")
            .find(cookieHeader) ?: return null
        val sapisid = match.groupValues[1].trim()
        val ts = System.currentTimeMillis() / 1000L
        val raw = "$ts $sapisid https://www.youtube.com"
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ts}_$hex"
    }

    /** Wirft bei Netz- und Serverfehlern, damit die Oberfläche den Grund anzeigen kann. */
    private fun postInnerTube(endpoint: String, bodyJson: String, query: String = ""): JsonObject {
        val cookie = cookieProvider().trim()
        val builder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false$query")
            .header("Content-Type", "application/json")
            .header("User-Agent", AppDownloader.USER_AGENT)
            .header("Origin", "https://www.youtube.com")
            .header("X-Origin", "https://www.youtube.com")
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))

        if (cookie.isNotEmpty()) {
            builder.header("Cookie", cookie)
            buildSapisidHash(cookie)?.let { builder.header("Authorization", it) }
        }

        return okHttp.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, "InnerTube $endpoint: HTTP ${resp.code}")
            json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
        }
    }

    suspend fun fetchBrowseFeed(browseId: String): List<VideoCardItem> = withContext(Dispatchers.IO) {
        val body = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "$CLIENT_VERSION",
                  "hl": "de",
                  "gl": "DE"
                }
              },
              "browseId": "$browseId"
            }
        """.trimIndent()
        parseFeed(postInnerTube("browse", body))
    }

    internal fun parseFeed(root: JsonObject): List<VideoCardItem> {
        val items = mutableListOf<VideoCardItem>()
        collectVideos(root, items, HashSet())
        return items
    }

    /** Fragt nur das Datumsfeld der Videoseite ab; die Antwort ist dadurch winzig. */
    suspend fun fetchExactUploadDateIso(videoId: String): String? = withContext(Dispatchers.IO) {
        val body = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "$CLIENT_VERSION",
                  "hl": "de",
                  "gl": "DE"
                }
              },
              "videoId": "$videoId"
            }
        """.trimIndent()
        parseUploadDateIso(postInnerTube("next", body, "&fields=$DATE_FIELD"))
    }

    internal fun parseUploadDateIso(root: JsonObject): String? {
        var node: JsonElement? = root
        for (key in DATE_FIELD.split('.').dropLast(2)) node = (node as? JsonObject)?.get(key)
        return (node as? JsonArray).orEmpty().firstNotNullOfOrNull { entry ->
            val info = (entry as? JsonObject)?.get("videoPrimaryInfoRenderer") as? JsonObject
            Formatters.germanDateToIso(readText(info?.get("dateText")))
        }
    }

    private fun collectVideos(
        element: JsonElement,
        out: MutableList<VideoCardItem>,
        seen: MutableSet<String>
    ) {
        when (element) {
            is JsonArray -> element.forEach { collectVideos(it, out, seen) }
            is JsonObject -> {
                if (element.containsKey("reelShelfRenderer") ||
                    element.containsKey("shortsLockupViewModel") ||
                    element.containsKey("adSlotRenderer") ||
                    element.containsKey("inFeedAdLayoutRenderer") ||
                    element.containsKey("promotedSparklesWebRenderer")
                ) {
                    return
                }
                element["videoRenderer"]?.jsonObject?.let { vr ->
                    parseVideoRenderer(vr)?.let { item ->
                        if (seen.add(item.videoId)) out.add(item)
                    }
                    return
                }
                element["gridVideoRenderer"]?.jsonObject?.let { gvr ->
                    parseVideoRenderer(gvr)?.let { item ->
                        if (seen.add(item.videoId)) out.add(item)
                    }
                    return
                }
                (element["lockupViewModel"] as? JsonObject)?.let { lvm ->
                    parseLockup(lvm)?.let { item ->
                        if (seen.add(item.videoId)) out.add(item)
                    }
                    return
                }
                for (value in element.values) {
                    collectVideos(value, out, seen)
                }
            }
            else -> Unit
        }
    }

    private fun parseVideoRenderer(vr: JsonObject): VideoCardItem? {
        if (vr.containsKey("upcomingEventData")) return null
        val videoId = vr["videoId"]?.jsonPrimitive?.contentOrNull ?: return null
        val navUrl = vr["navigationEndpoint"]?.jsonObject
            ?.get("commandMetadata")?.jsonObject
            ?.get("webCommandMetadata")?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        val isShort = vr["navigationEndpoint"]?.jsonObject?.containsKey("reelWatchEndpoint") == true ||
            navUrl.startsWith("/shorts/")

        val title = readText(vr["title"]).trim()
        if (title.isEmpty()) return null

        val thumbs = vr["thumbnail"]?.jsonObject?.get("thumbnails")?.jsonArray
        val thumbUrl = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        val durationText = readText(vr["lengthText"]).trim()
        val views = readText(vr["shortViewCountText"]).ifBlank { readText(vr["viewCountText"]) }.trim()
        val published = readText(vr["publishedTimeText"]).trim()

        val ownerRuns = (vr["ownerText"] ?: vr["longBylineText"] ?: vr["shortBylineText"])
            ?.jsonObject?.get("runs")?.jsonArray
        val firstRun = ownerRuns?.firstOrNull()?.jsonObject
        val channelName = firstRun?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
        val chUrlPath = firstRun?.get("navigationEndpoint")?.jsonObject
            ?.get("browseEndpoint")?.jsonObject
            ?.get("canonicalBaseUrl")?.jsonPrimitive?.contentOrNull
            ?: firstRun?.get("navigationEndpoint")?.jsonObject
                ?.get("commandMetadata")?.jsonObject
                ?.get("webCommandMetadata")?.jsonObject
                ?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()

        val channelUrl = if (chUrlPath.startsWith("/")) "https://www.youtube.com$chUrlPath" else chUrlPath
        val channelKey = Formatters.normalizeChannelInput(chUrlPath) ?: channelName
        val avatarUrl = vr["channelThumbnailSupportedRenderers"]?.jsonObject
            ?.get("channelThumbnailWithLinkRenderer")?.jsonObject
            ?.get("thumbnail")?.jsonObject
            ?.get("thumbnails")?.jsonArray?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()

        var percentWatched = 0
        vr["thumbnailOverlays"]?.jsonArray?.forEach { ov ->
            val pct = ov.jsonObject["thumbnailOverlayResumePlaybackRenderer"]?.jsonObject
                ?.get("percentDurationWatched")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            if (pct != null && pct > percentWatched) percentWatched = pct
        }

        return VideoCardItem(
            videoId = videoId,
            title = title,
            thumbnailUrl = thumbUrl,
            durationText = durationText,
            viewCountText = views,
            relativePublishedText = published,
            ageMinutes = Formatters.parseRelativeAgeMinutes(published),
            percentWatched = percentWatched,
            channelKey = channelKey,
            channelName = channelName,
            channelAvatarUrl = avatarUrl,
            channelUrl = channelUrl,
            isShort = isShort
        )
    }

    /** Neueres Kartenformat, das YouTube zunehmend statt videoRenderer in Startseite und Abo-Box ausliefert. */
    private fun parseLockup(lvm: JsonObject): VideoCardItem? {
        if (lvm.str("contentType") != "LOCKUP_CONTENT_TYPE_VIDEO") return null
        val videoId = lvm.str("contentId") ?: return null
        val meta = lvm.obj("metadata")?.obj("lockupMetadataViewModel") ?: return null
        val title = meta.obj("title")?.str("content")?.trim().orEmpty()
        if (title.isEmpty()) return null

        val thumbView = lvm.obj("contentImage")?.obj("thumbnailViewModel")
        val thumbUrl = thumbView?.obj("image").lastSourceUrl()
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val overlays = (thumbView?.get("overlays") as? JsonArray).orEmpty()
        val duration = overlays.firstNotNullOfOrNull { ov -> findString(ov, "thumbnailBadgeViewModel", "text") }
            ?.takeIf { Regex("""^[\d:]+$""").matches(it) }.orEmpty()
        val percent = overlays.firstNotNullOfOrNull { ov ->
            findString(ov, "thumbnailOverlayProgressBarViewModel", "startPercent")
        }?.toIntOrNull() ?: 0

        val rows = (meta.obj("metadata")?.obj("contentMetadataViewModel")?.get("metadataRows") as? JsonArray).orEmpty()
            .map { row ->
                ((row as? JsonObject)?.get("metadataParts") as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.obj("text")?.str("content")?.trim() }
            }
            .filter { it.isNotEmpty() }
        val channelName = rows.firstOrNull()?.firstOrNull().orEmpty()
        val details = rows.drop(1).flatten()
        val published = details.firstOrNull { Formatters.parseRelativeAgeMinutes(it) != Long.MAX_VALUE }.orEmpty()
        val views = details.firstOrNull { it != published && it.any(Char::isDigit) }.orEmpty()

        val avatarView = meta.obj("image")?.obj("decoratedAvatarViewModel")
        val avatarUrl = avatarView?.obj("avatar")?.obj("avatarViewModel")?.obj("image").lastSourceUrl().orEmpty()
        val browse = avatarView?.obj("rendererContext")?.obj("commandContext")?.obj("onTap")
            ?.obj("innertubeCommand")?.obj("browseEndpoint")
        val channelPath = browse?.str("canonicalBaseUrl")
            ?: browse?.str("browseId")?.let { "/channel/$it" }.orEmpty()

        return VideoCardItem(
            videoId = videoId,
            title = title,
            thumbnailUrl = thumbUrl,
            durationText = duration,
            viewCountText = views,
            relativePublishedText = published,
            ageMinutes = Formatters.parseRelativeAgeMinutes(published),
            percentWatched = percent,
            channelKey = Formatters.normalizeChannelInput(channelPath) ?: channelName,
            channelName = channelName,
            channelAvatarUrl = avatarUrl,
            channelUrl = if (channelPath.isEmpty()) "" else "https://www.youtube.com$channelPath"
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
    private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject?.lastSourceUrl(): String? =
        ((this?.get("sources") as? JsonArray)?.lastOrNull() as? JsonObject)?.str("url")

    private fun findString(el: JsonElement, parent: String, key: String): String? = when (el) {
        is JsonObject -> el.obj(parent)?.str(key) ?: el.values.firstNotNullOfOrNull { findString(it, parent, key) }
        is JsonArray -> el.firstNotNullOfOrNull { findString(it, parent, key) }
        else -> null
    }

    private fun readText(el: JsonElement?): String {
        if (el == null) return ""
        if (el is JsonPrimitive) return el.contentOrNull.orEmpty()
        val obj = el as? JsonObject ?: return ""
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        obj["runs"]?.jsonArray?.let { runs ->
            return runs.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
        }
        return ""
    }

    companion object {
        private const val DATE_FIELD =
            "contents.twoColumnWatchNextResults.results.results.contents.videoPrimaryInfoRenderer.dateText"
        private const val CLIENT_VERSION = "2.20260101.00.00"
    }
}
