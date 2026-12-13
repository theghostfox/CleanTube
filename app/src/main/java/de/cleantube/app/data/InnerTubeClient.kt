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
import java.security.MessageDigest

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

    private fun postInnerTube(endpoint: String, bodyJson: String): JsonObject? {
        val cookie = cookieProvider().trim()
        val builder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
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

        return runCatching {
            okHttp.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val txt = resp.body?.string().orEmpty()
                if (txt.isBlank()) null else json.parseToJsonElement(txt).jsonObject
            }
        }.getOrNull()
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
        val root = postInnerTube("browse", body) ?: return@withContext emptyList()
        val items = mutableListOf<VideoCardItem>()
        val seen = HashSet<String>()
        collectVideos(root, items, seen)
        items
    }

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
        val root = postInnerTube("player", body) ?: return@withContext null
        val mf = root["microformat"]?.jsonObject?.get("playerMicroformatRenderer")?.jsonObject
        val raw = mf?.get("publishDate")?.jsonPrimitive?.contentOrNull
            ?: mf?.get("uploadDate")?.jsonPrimitive?.contentOrNull
        raw?.take(10)?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) }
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
        private const val CLIENT_VERSION = "2.20260101.00.00"
    }
}
