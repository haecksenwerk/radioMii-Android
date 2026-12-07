package com.radiomii.domain.history

import java.text.Normalizer
import java.util.Locale

/**
 * Decides whether stream metadata describes a song worth keeping in the history.
 *
 * Many stations send their name, slogans, ads, news or placeholders instead of a song. The
 * checks compare whole words, in English, German, Spanish, Italian and Bulgarian, after removing
 * case and accents. Common words like "news" or "weather" only count when they make up an entire
 * field, so that "Huey Lewis & The News" or "Stormy Weather" are kept.
 */
object TrackFilter {

    private const val MAX_FIELD_LENGTH = 120

    // Phrases that mark a non-song anywhere in artist or title.
    private val blockedPhrases = listOf(
        // English
        "advert", "adverts", "advertisement", "advertising", "ad break", "commercial break",
        "commercials", "station id", "station identification", "traffic report", "traffic update",
        "traffic news", "travel news", "weather forecast", "weather report", "news update",
        "breaking news", "news headlines", "you are listening to", "youre listening to",
        "you re listening to", "now playing", "listen live", "live stream", "livestream",
        "on air", "coming up next", "stay tuned",
        // German
        "werbung", "werbepause", "werbeblock", "werbespot", "anzeige", "nachrichten",
        "kurznachrichten", "verkehr", "verkehrsmeldung", "verkehrsmeldungen", "verkehrsservice",
        "verkehrsinfo", "verkehrsnachrichten", "staumeldung", "staumeldungen", "blitzer",
        "blitzermeldung", "wetterbericht", "wettervorhersage", "jetzt lauft", "jetzt im radio",
        "gleich gehts weiter", "gleich geht es weiter", "du horst", "ihr hort", "sie horen",
        "mehr musik", "die besten hits", "der beste mix",
        // Spanish
        "publicidad", "anuncio", "anuncios", "cuna publicitaria", "noticias", "informativo",
        "informativos", "boletin informativo", "trafico", "pronostico del tiempo",
        "estas escuchando", "estan escuchando", "a continuacion",
        // Italian
        "pubblicita", "spot pubblicitario", "notizie", "notiziario", "giornale radio",
        "radiogiornale", "traffico", "info traffico", "viabilita", "previsioni meteo",
        "stai ascoltando", "state ascoltando",
        // Bulgarian
        "реклама", "реклами", "рекламен блок", "новини", "емисия новини", "пътна обстановка",
        "трафик", "прогноза за времето", "вие слушате", "слушате радио", "в ефир",
    ).map(::tokens)

    // Words that are only a non-song when they are the whole artist or title.
    private val blockedFields = setOf(
        // English
        "news", "weather", "traffic", "jingle", "jingles", "promo", "promotion",
        "sponsor", "sponsored", "commercial", "ad", "ads", "interview", "podcast",
        // German
        "wetter", "moderation", "sendung", "werbung",
        // Spanish
        "patrocinio",
        // Italian
        "meteo",
        // Bulgarian
        "новини", "времето", "предаване",
    ).map(::normalize).toSet()

    // Like blockedFields, but also real song titles or band names ("Madonna - Music",
    // "Live - Lightning Crashes"): they only count when both fields consist of such words.
    private val ambiguousFields = setOf(
        // English
        "travel", "talk", "show", "live", "radio", "stream", "station", "music", "online",
        // German
        "musik", "service", "info", "infos",
        // Spanish
        "tiempo", "programa", "musica",
        // Italian
        "programma",
        // Bulgarian
        "музика", "радио",
    ).map(::normalize).toSet()

    // Stand-ins for a missing artist or title.
    private val placeholders = setOf(
        "unknown", "unknown artist", "unknown title", "untitled", "no title", "none", "null",
        "n a", "na", "tba", "tbd", "artist", "title", "track", "song",
        "unbekannt", "unbekannter interpret", "unbekannter titel", "kein titel", "ohne titel",
        "desconocido", "sin titulo", "artista desconocido",
        "sconosciuto", "senza titolo", "artista sconosciuto",
        "неизвестен", "неизвестно", "без заглавие", "неизвестен изпълнител",
    ).map(::normalize).toSet()

    private val urlPattern = Regex(
        """(https?://|www\.|\.(com|net|org|de|at|ch|it|es|bg|eu|fm|info|radio|uk|fr)(/|\s|$)|@)""",
        RegexOption.IGNORE_CASE,
    )

    // Phone numbers in ads: seven or more digits in a row, apart from spaces and dashes.
    private val digitRun = Regex("""\+?\d[\d /-]*\d""")
    private val yearRange = Regex("""\d{4}\s*[-/]\s*\d{4}""")

    fun isMusic(artist: String, title: String, stationName: String): Boolean {
        val a = artist.trim()
        val t = title.trim()
        if (a.isEmpty() || t.isEmpty()) return false
        if (a.length > MAX_FIELD_LENGTH || t.length > MAX_FIELD_LENGTH) return false
        // Artists may be numbers only ("311"), titles need a word.
        if (a.none(Char::isLetterOrDigit) || t.none(Char::isLetter)) return false
        if (urlPattern.containsMatchIn(a) || urlPattern.containsMatchIn(t)) return false
        if (hasPhoneNumber(a) || hasPhoneNumber(t)) return false

        val artistNorm = normalize(a)
        val titleNorm = normalize(t)
        if (artistNorm in placeholders || titleNorm in placeholders) return false
        if (artistNorm in blockedFields || titleNorm in blockedFields) return false
        if (artistNorm in ambiguousFields && titleNorm in ambiguousFields) return false

        val words = tokens(a) + listOf("") + tokens(t)
        if (blockedPhrases.any { words.containsSequence(it) }) return false

        return !mentionsStation(artistNorm, titleNorm, stationName)
    }

    private fun hasPhoneNumber(text: String): Boolean = digitRun.findAll(text).any { match ->
        match.value.count(Char::isDigit) >= 7 && !yearRange.matches(match.value.trim())
    }

    // The station sends its own name, e.g. "Bayern 3 - Die besten Hits".
    private fun mentionsStation(artist: String, title: String, stationName: String): Boolean {
        val station = compact(stationName)
        if (station.length < 3) return false
        val artistCompact = compact(artist)
        val titleCompact = compact(title)
        return artistCompact == station || titleCompact == station ||
            (station.length >= 5 && (station in artistCompact || station in titleCompact))
    }

    // Lowercase without accents; any run of other characters becomes one space.
    internal fun normalize(text: String): String = tokens(text).joinToString(" ")

    private fun tokens(text: String): List<String> {
        val stripped = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            // Apostrophes join words: "gehts", "youre".
            .replace(Regex("['’`´]"), "")
        return stripped.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    }

    private fun compact(normalized: String): String = normalize(normalized).replace(" ", "")

    private fun List<String>.containsSequence(sequence: List<String>): Boolean {
        if (sequence.isEmpty() || sequence.size > size) return false
        return (0..size - sequence.size).any { start ->
            sequence.indices.all { this[start + it] == sequence[it] }
        }
    }
}
