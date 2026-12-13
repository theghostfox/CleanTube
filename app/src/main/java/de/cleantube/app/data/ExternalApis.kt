package de.cleantube.app.data

import de.cleantube.app.model.SponsorSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class ExternalApis(private val okHttp: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val rydCache = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val sbCache = ConcurrentHashMap<String, List<SponsorSegment>>()

    suspend fun fetchDislikes(videoId: String): Long? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        rydCache[videoId]?.let { (count, ts) ->
            if (now - ts < 5 * 60_000L) return@withContext count
        }
        val req = Request.Builder()
            .url("https://returnyoutubedislikeapi.com/votes?videoId=${URLEncoder.encode(videoId, "UTF-8")}")
            .build()
        runCatching {
            okHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val dislikes = obj["dislikes"]?.jsonPrimitive?.longOrNull ?: return@runCatching null
                rydCache[videoId] = dislikes to now
                dislikes
            }
        }.getOrNull()
    }

    suspend fun fetchSponsorSegments(
        videoId: String,
        categories: List<String>
    ): List<SponsorSegment> = withContext(Dispatchers.IO) {
        if (categories.isEmpty()) return@withContext emptyList()
        val key = "$videoId|${categories.joinToString(",")}"
        sbCache[key]?.let { return@withContext it }

        val catJson = categories.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=" +
            URLEncoder.encode(videoId, "UTF-8") +
            "&categories=" + URLEncoder.encode(catJson, "UTF-8")

        val req = Request.Builder().url(url).build()
        val result = runCatching {
            okHttp.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@runCatching emptyList()
                if (!resp.isSuccessful) return@runCatching emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
                arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val segArr = obj["segment"]?.jsonArray ?: return@mapNotNull null
                    val start = segArr.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    val end = segArr.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    if (end <= start) return@mapNotNull null
                    SponsorSegment(
                        uuid = obj["UUID"]?.jsonPrimitive?.content ?: "$start-$end",
                        category = obj["category"]?.jsonPrimitive?.content ?: "sponsor",
                        startSec = start,
                        endSec = end,
                        actionType = obj["actionType"]?.jsonPrimitive?.content ?: "skip"
                    )
                }
            }
        }.getOrDefault(emptyList())

        sbCache[key] = result
        result
    }
}
