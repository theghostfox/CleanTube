package de.cleantube.app

import de.cleantube.app.data.LibraryRepository
import de.cleantube.app.data.MAX_HISTORY
import de.cleantube.app.data.addToPlaylist
import de.cleantube.app.data.addToWatchLater
import de.cleantube.app.data.continueWatching
import de.cleantube.app.data.createPlaylist
import de.cleantube.app.data.entryFor
import de.cleantube.app.data.isFinished
import de.cleantube.app.data.isInWatchLater
import de.cleantube.app.data.recordProgress
import de.cleantube.app.data.rememberSearch
import de.cleantube.app.data.removeFromHistory
import de.cleantube.app.data.removeFromPlaylist
import de.cleantube.app.data.removeFromWatchLater
import de.cleantube.app.data.renamePlaylist
import de.cleantube.app.data.resumePositionMs
import de.cleantube.app.model.HistoryEntry
import de.cleantube.app.model.LibraryData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun entry(posSec: Long, durSec: Long) = HistoryEntry(card("a"), posSec * 1000, durSec * 1000)

    @Test
    fun `fortsetzen nur in der Mitte`() {
        assertEquals(0L, entry(5, 600).resumePositionMs)
        assertEquals(300_000L, entry(300, 600).resumePositionMs)
        assertEquals("letzte 15 Sekunden gelten als gesehen", 0L, entry(590, 600).resumePositionMs)
        assertEquals("Livestream ohne Länge", 0L, entry(300, 0).resumePositionMs)
        assertTrue(entry(590, 600).isFinished)
        assertFalse("kurzes Video ist bei 40 von 50 s noch nicht vorbei", entry(40, 50).isFinished)
    }

    @Test
    fun `Verlauf enthaelt jedes Video einmal und das neueste oben`() {
        val lib = LibraryData()
            .recordProgress(card("a"), 20_000, 100_000, 1)
            .recordProgress(card("b"), 20_000, 100_000, 2)
            .recordProgress(card("a"), 50_000, 100_000, 3)
        assertEquals(listOf("a", "b"), lib.history.map { it.video.videoId })
        assertEquals(50_000L, lib.entryFor("a")?.positionMs)
        assertEquals(listOf("b"), lib.removeFromHistory("a").history.map { it.video.videoId })
    }

    @Test
    fun `Verlauf waechst nicht unbegrenzt`() {
        val lib = (0..MAX_HISTORY + 20).fold(LibraryData()) { acc, i -> acc.recordProgress(card("v$i"), 0, 1000, i.toLong()) }
        assertEquals(MAX_HISTORY, lib.history.size)
        assertEquals("v${MAX_HISTORY + 20}", lib.history.first().video.videoId)
    }

    @Test
    fun `Weiterschauen laesst fertige Videos weg`() {
        val lib = LibraryData()
            .recordProgress(card("fertig"), 99_000, 100_000, 1)
            .recordProgress(card("halb"), 50_000, 100_000, 2)
        assertEquals(listOf("halb"), lib.continueWatching().map { it.video.videoId })
    }

    @Test
    fun `Spaeter ansehen und Playlists ohne Doppelte`() {
        val later = LibraryData().addToWatchLater(card("a")).addToWatchLater(card("a"))
        assertEquals(1, later.watchLater.size)
        assertFalse(later.removeFromWatchLater("a").isInWatchLater("a"))

        val lib = LibraryData().createPlaylist("p1", "  Kochen ", 1, card("a"))
            .addToPlaylist("p1", card("a")).addToPlaylist("p1", card("b"))
        assertEquals("Kochen", lib.playlists.single().name)
        assertEquals(listOf("a", "b"), lib.playlists.single().videos.map { it.videoId })
        assertEquals("Backen", lib.renamePlaylist("p1", "Backen").playlists.single().name)
        assertEquals("Kochen", lib.renamePlaylist("p1", "  ").playlists.single().name)
        assertEquals(1, lib.removeFromPlaylist("p1", "a").playlists.single().videos.size)
        assertTrue(LibraryData().createPlaylist("p", " ", 1).playlists.isEmpty())
    }

    @Test
    fun `Suchverlauf ohne Doppelte unabhaengig von Grossschreibung`() {
        val lib = LibraryData().rememberSearch("Bahn").rememberSearch("Garten").rememberSearch("bahn ").rememberSearch(" ")
        assertEquals(listOf("bahn", "Garten"), lib.searchHistory)
    }

    @Test
    fun `Bibliothek uebersteht Neustart und beschaedigte Datei`() {
        val file = folder.root.resolve("bibliothek.json")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        LibraryRepository(file, scope).update { it.addToWatchLater(card("a")) }
        val deadline = System.currentTimeMillis() + 5_000
        while (!file.exists() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(LibraryRepository(file, scope).data.value.isInWatchLater("a"))

        file.writeText("{kaputt")
        assertEquals(LibraryData(), LibraryRepository(file, scope).data.value)
        assertTrue("alte Datei bleibt zur Rettung liegen", folder.root.resolve("bibliothek.json.defekt").exists())
        scope.cancel()
    }
}
