package de.cleantube.app.data

import android.util.Log
import de.cleantube.app.model.LibraryData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Hält Verlauf, „Später ansehen“, Playlists und Suchverlauf im Speicher und schreibt Änderungen
 * gebündelt in eine JSON-Datei. Während der Wiedergabe ändert sich die Position alle paar Sekunden,
 * deshalb wird höchstens alle [WRITE_INTERVAL_MS] geschrieben – der letzte Stand landet immer auf der Platte.
 */
class LibraryRepository(
    private val file: File,
    scope: CoroutineScope
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        coerceInputValues = true
    }
    private val _data = MutableStateFlow(read())
    val data: StateFlow<LibraryData> = _data.asStateFlow()

    private val pending = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch(Dispatchers.IO) {
            for (signal in pending) {
                write(_data.value)
                delay(WRITE_INTERVAL_MS)
            }
        }
    }

    fun update(transform: (LibraryData) -> LibraryData) {
        val before = _data.value
        _data.update(transform)
        if (_data.value != before) pending.trySend(Unit)
    }

    private fun read(): LibraryData {
        if (!file.exists()) return LibraryData()
        return runCatching { json.decodeFromString<LibraryData>(file.readText()) }
            .getOrElse { err ->
                // Beschädigte Datei beiseitelegen statt sie beim nächsten Schreiben zu verlieren
                Log.w("CleanTube", "Bibliothek nicht lesbar", err)
                file.renameTo(File(file.parentFile, "${file.name}.defekt"))
                LibraryData()
            }
    }

    private fun write(data: LibraryData) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(data))
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }.onFailure { Log.w("CleanTube", "Bibliothek nicht gespeichert", it) }
    }

    private companion object {
        const val WRITE_INTERVAL_MS = 3_000L
    }
}
