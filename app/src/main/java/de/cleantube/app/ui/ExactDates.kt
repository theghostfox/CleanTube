package de.cleantube.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import de.cleantube.app.model.VideoCardItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * YouTube nennt in Listen nur „vor 3 Wochen“. Den echten Tag gibt es einzeln pro Video, also wird er
 * erst abgefragt, wenn eine Karte wirklich zu sehen ist. Jedes Video wird höchstens einmal gefragt.
 */
class ExactDates(
    private val scope: CoroutineScope,
    private val resolve: suspend (String) -> String?
) {
    private val found = mutableStateMapOf<String, String>()
    private val asked = HashSet<String>()
    private val gate = Semaphore(3)
    private var failuresInARow = 0

    operator fun get(videoId: String): String? = found[videoId]

    fun request(videoId: String) {
        // Ohne Netz oder bei einer Sperre nicht weiter nachfragen
        if (failuresInARow >= 5 || !asked.add(videoId)) return
        scope.launch {
            gate.withPermit {
                try {
                    resolve(videoId)?.let { found[videoId] = it }
                    failuresInARow = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failuresInARow++
                    asked.remove(videoId)
                }
            }
        }
    }

    fun retry() {
        failuresInARow = 0
    }
}

val LocalExactDates = staticCompositionLocalOf<ExactDates?> { null }

/** Karte mit echtem Datum, sobald es bekannt ist. */
@Composable
fun VideoCardItem.withExactDate(enabled: Boolean): VideoCardItem {
    val dates = LocalExactDates.current
    if (!enabled || dates == null || !exactDateIso.isNullOrBlank() || relativePublishedText.isBlank()) return this
    LaunchedEffect(videoId) {
        delay(300) // Beim schnellen Durchscrollen nichts anfragen
        dates.request(videoId)
    }
    return dates[videoId]?.let { copy(exactDateIso = it) } ?: this
}
