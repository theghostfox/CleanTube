package de.cleantube.app.util

import de.cleantube.app.data.HttpStatusException
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Übersetzt technische Fehler in einen Satz, der sagt, was los ist und was man tun kann. */
object ErrorMessages {
    private const val THROTTLED =
        "YouTube bremst deine Verbindung gerade aus. " +
            "Warte ein paar Minuten, wechsle das Netz oder melde dich unter Optionen an."

    fun describe(error: Throwable?): String {
        val chain = generateSequence(error) { it.cause.takeIf { c -> c !== it } }.take(8).toList()
        chain.forEach { e -> specific(e)?.let { return it } }
        return when {
            chain.any { it is IOException } ->
                "Die Verbindung wurde unterbrochen. Prüfe dein Internet und versuche es erneut."
            chain.any { it is ExtractionException } ->
                "YouTube liefert die Daten gerade in einer Form, die die App nicht lesen kann. " +
                    "Bleibt der Fehler bestehen, hilft meist ein App-Update."
            else -> "Das hat nicht geklappt. Versuche es bitte erneut."
        }
    }

    private fun specific(e: Throwable): String? = when (e) {
        is UnknownHostException, is ConnectException, is NoRouteToHostException ->
            "Keine Internetverbindung. Prüfe WLAN oder mobile Daten."
        is SocketTimeoutException ->
            "YouTube antwortet zu langsam. Versuche es gleich noch einmal."
        is HttpStatusException -> when (e.code) {
            401, 403 -> "YouTube lehnt die Anfrage ab. Falls du angemeldet bist, melde dich unter Optionen neu an."
            429 -> THROTTLED
            else -> "YouTube hat gerade ein Problem (Fehler ${e.code}). Versuche es später noch einmal."
        }
        is ReCaptchaException, is SignInConfirmNotBotException ->
            THROTTLED
        is AgeRestrictedContentException ->
            "Dieses Video hat eine Altersbeschränkung und lässt sich nur mit Anmeldung abspielen."
        is GeographicRestrictionException, is UnsupportedContentInCountryException ->
            "Dieses Video ist in deinem Land nicht verfügbar."
        is PrivateContentException -> "Dieses Video ist privat."
        is PaidContentException, is YoutubeMusicPremiumContentException ->
            "Dieses Video gibt es nur für zahlende Mitglieder."
        is AccountTerminatedException -> "Der Kanal zu diesem Inhalt wurde gelöscht."
        is ContentNotAvailableException -> "Dieser Inhalt ist nicht mehr verfügbar."
        else -> null
    }
}
