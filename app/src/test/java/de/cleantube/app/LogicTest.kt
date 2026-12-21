package de.cleantube.app

import de.cleantube.app.data.Infusion
import de.cleantube.app.data.InnerTubeClient
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.BackupPayload
import de.cleantube.app.model.LibraryData
import de.cleantube.app.ui.ChannelLabel
import de.cleantube.app.ui.CleanTubeUiState
import de.cleantube.app.util.Chapters
import de.cleantube.app.util.ErrorMessages
import de.cleantube.app.util.Formatters
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import java.io.IOException
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.ZoneOffset

class LogicTest {
    // --- Kapitel ---
    @Test
    fun `Kapitel aus der Beschreibung`() {
        val text = """
            Schaut auch bei www.example.org vorbei!
            0:00 Begrüßung
            [6:20] - Abfahrt in Hamburg
            Die Kabine – 12:05
            1:02:03 | Ankunft
            Musik: Beispiel
        """.trimIndent()
        val chapters = Chapters.fromDescription(text, 4000)
        assertEquals(listOf("Begrüßung", "Abfahrt in Hamburg", "Die Kabine", "Ankunft"), chapters.map { it.title })
        assertEquals(listOf(0L, 380L, 725L, 3723L), chapters.map { it.startSec })
        assertEquals(1, Chapters.indexAt(chapters, 400_000))
        assertEquals(0, Chapters.indexAt(chapters, 0))
    }

    @Test
    fun `einzelne Zeitangaben sind keine Kapitel`() {
        assertTrue(Chapters.fromDescription("Bei 3:20 passiert es\n5:00 und hier", 600).isEmpty())
        assertTrue(Chapters.fromDescription("0:00 Start\n1:00 Mitte", 600).isEmpty())
        assertTrue(Chapters.fromDescription("0:00 a\n0:99 b\n0:10 c", 600).isEmpty())
    }

    // --- Fehlertexte ---
    @Test
    fun `Fehler werden verstaendlich`() {
        assertTrue(ErrorMessages.describe(IOException("x", UnknownHostException("youtube"))).startsWith("Keine Internetverbindung"))
        assertTrue(ErrorMessages.describe(AgeRestrictedContentException("")).contains("Altersbeschränkung"))
        assertTrue(ErrorMessages.describe(ParsingException("Could not get x")).contains("App-Update"))
        assertFalse(ErrorMessages.describe(RuntimeException("NullPointer at Foo")).contains("NullPointer"))
        assertTrue(ErrorMessages.describe(null).isNotBlank())
    }

    // --- Wunsch-Kanäle ---
    private val pool = listOf(
        card("a1", channel = "a", age = 1), card("a2", channel = "a", age = 2), card("a3", channel = "a", age = 3),
        card("b1", channel = "b", age = 10), card("b2", channel = "b", age = 11), card("b1", channel = "b", age = 10)
    )

    @Test
    fun `Wunsch-Kanaele neueste zuerst mit Grenze pro Kanal`() {
        val s = AppSettings(infusionMaxVideos = 3, infusionMaxPerChannel = 2, infusionSortMode = "newest")
        val sel = Infusion.select(pool, setOf("a1"), { false }, s)
        assertEquals(listOf("a2", "a3", "b1"), sel.videos.map { it.videoId })
        assertEquals("Doppelte zählen einmal, Gesehenes gar nicht", 4, sel.totalUnwatched)
    }

    @Test
    fun `Wunsch-Kanaele abwechselnd`() {
        val s = AppSettings(infusionMaxVideos = 4, infusionMaxPerChannel = 2, infusionSortMode = "roundrobin")
        assertEquals(listOf("a1", "b1", "a2", "b2"), Infusion.select(pool, emptySet(), { false }, s).videos.map { it.videoId })
        assertEquals(listOf("b1", "b2"), Infusion.select(pool, emptySet(), { it.channelKey == "a" }, s).videos.map { it.videoId })
    }

    @Test
    fun `Kanal wird unter Handle und Kennung erkannt`() {
        val id = "UC1234567890123456789012"
        val st = CleanTubeUiState(
            localSubscriptions = listOf("@Bahnzeit"),
            channelLabels = mapOf("@bahnzeit" to ChannelLabel("Bahnzeit", "", id))
        )
        assertTrue(st.isSubscribed("@bahnzeit"))
        assertTrue(st.isSubscribed(id))
        assertFalse(st.isSubscribed("UC000"))
        assertFalse(st.isSubscribed(""))
    }

    // --- Backup ---
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    @Test
    fun `altes Backup laesst sich einspielen`() {
        val old = """{"version":"2.2.1","settings":{"homeVideoLimit":15,"defaultQuality":"hd720","unbekannt":1},
            "channels":["@a"],"watchedIds":["x"],"blacklistChannels":[],"blacklistKeywords":["foo"]}"""
        val p = json.decodeFromString<BackupPayload>(old)
        assertEquals(15, p.settings.homeVideoLimit)
        assertFalse("Autoplay bleibt aus", p.settings.enableAutoplay)
        assertTrue(p.settings.enableHistory)
        assertNull("alte Backups dürfen die Bibliothek nicht leeren", p.library)
    }

    @Test
    fun `neues Backup enthaelt die Bibliothek`() {
        val lib = LibraryData(watchLater = listOf(card("a")), searchHistory = listOf("b"))
        val back = json.decodeFromString<BackupPayload>(json.encodeToString(BackupPayload(library = lib)))
        assertEquals(lib, back.library)
    }

    // --- Formate ---
    @Test
    fun `Zahlen Tage und Tempo`() {
        assertEquals("214.000", Formatters.formatCompactCount(214_000))
        assertEquals("1,2 Mio.", Formatters.formatCompactCount(1_234_000))
        assertEquals("3 Mio.", Formatters.formatCompactCount(3_000_000))
        assertEquals("", Formatters.formatCompactCount(-1))
        assertEquals("1×", Formatters.formatSpeed(1f))
        assertEquals("1,25×", Formatters.formatSpeed(1.25f))
        assertEquals("10", Formatters.formatCompactCount(10))

        val today = LocalDate.of(2026, 12, 21)
        fun at(day: Int) = LocalDate.of(2026, 12, day).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals("Heute", Formatters.dayLabel(at(21), today, ZoneOffset.UTC))
        assertEquals("Gestern", Formatters.dayLabel(at(20), today, ZoneOffset.UTC))
        assertTrue(Formatters.dayLabel(at(19), today, ZoneOffset.UTC).contains("19. Dezember 2026"))
    }

    // --- YouTube-Feed mit Anmeldung ---
    @Test
    fun `Feed versteht altes und neues Kartenformat`() {
        val raw = """{"contents":[
          {"videoRenderer":{"videoId":"aaaaaaaaaaa","title":{"runs":[{"text":"Alt"}]},"lengthText":{"simpleText":"3:20"},
            "publishedTimeText":{"simpleText":"vor 2 Tagen"},
            "ownerText":{"runs":[{"text":"Kanal A","navigationEndpoint":{"browseEndpoint":{"canonicalBaseUrl":"/@a"}}}]}}},
          {"richItemRenderer":{"content":{"lockupViewModel":{"contentId":"bbbbbbbbbbb","contentType":"LOCKUP_CONTENT_TYPE_VIDEO",
            "contentImage":{"thumbnailViewModel":{"image":{"sources":[{"url":"https://i/1"},{"url":"https://i/2"}]},
              "overlays":[{"thumbnailOverlayBadgeViewModel":{"thumbnailBadges":[{"thumbnailBadgeViewModel":{"text":"18:42"}}]}}]}},
            "metadata":{"lockupMetadataViewModel":{"title":{"content":"Neu"},
              "image":{"decoratedAvatarViewModel":{"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":
                {"browseEndpoint":{"browseId":"UCx","canonicalBaseUrl":"/@bahnzeit"}}}}}}},
              "metadata":{"contentMetadataViewModel":{"metadataRows":[
                {"metadataParts":[{"text":{"content":"Bahnzeit"}}]},
                {"metadataParts":[{"text":{"content":"214.000 Aufrufe"}},{"text":{"content":"vor 3 Stunden"}}]}]}}}}}}}},
          {"lockupViewModel":{"contentId":"PL123","contentType":"LOCKUP_CONTENT_TYPE_PLAYLIST"}}
        ]}"""
        val items = InnerTubeClient(OkHttpClient()) { "" }.parseFeed(Json.parseToJsonElement(raw).jsonObject)
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), items.map { it.videoId })
        val neu = items[1]
        assertEquals("Neu", neu.title)
        assertEquals("18:42", neu.durationText)
        assertEquals("@bahnzeit", neu.channelKey)
        assertEquals("214.000 Aufrufe", neu.viewCountText)
        assertEquals("vor 3 Stunden", neu.relativePublishedText)
        assertEquals("https://i/2", neu.thumbnailUrl)
        assertEquals(180L, neu.ageMinutes)
    }

    @Test
    fun `Datum und Altersangaben`() {
        assertEquals("vor 3 Wochen", Formatters.relativeAgeGerman("Streamed 3 weeks ago"))
        assertEquals("vor 1 Tag", Formatters.relativeAgeGerman("1 day ago"))
        assertEquals("vor 2 Tagen", Formatters.relativeAgeGerman("vor 2 Tagen"))
        val raw = """{"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[
            {"videoPrimaryInfoRenderer":{"dateText":{"simpleText":"Live übertragen am 9.12.2026"}}},{}]}}}}}"""
        val client = InnerTubeClient(OkHttpClient()) { "" }
        assertEquals("2026-12-09", client.parseUploadDateIso(Json.parseToJsonElement(raw).jsonObject))
        assertEquals(null, client.parseUploadDateIso(Json.parseToJsonElement("{}").jsonObject))
    }
}
