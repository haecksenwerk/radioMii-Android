package com.radiomii.domain.history

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackFilterTest {

    private fun music(artist: String, title: String, station: String = "Radio Test") =
        TrackFilter.isMusic(artist, title, station)

    @Test
    fun `regular songs pass`() {
        assertTrue(music("Daft Punk", "One More Time"))
        assertTrue(music("AC/DC", "T.N.T."))
        assertTrue(music("U2", "One"))
        assertTrue(music("Mónica Naranjo", "Sobreviviré"))
        assertTrue(music("Лили Иванова", "Камино"))
        assertTrue(music("Vasco Rossi", "Albachiara"))
        assertTrue(music("Herbert Grönemeyer", "Männer"))
    }

    @Test
    fun `common words inside a song are kept`() {
        assertTrue(music("Huey Lewis & The News", "The Power of Love"))
        assertTrue(music("Etta James", "Stormy Weather"))
        assertTrue(music("Bobby Helms", "Jingle Bell Rock"))
        assertTrue(music("Queen", "Radio Ga Ga"))
        assertTrue(music("Crowded House", "Weather With You"))
    }

    @Test
    fun `songs and bands named with ambiguous words are kept`() {
        assertTrue(music("Madonna", "Music"))
        assertTrue(music("Rammstein", "Radio"))
        assertTrue(music("Live", "Lightning Crashes"))
        assertTrue(music("Talk Talk", "It's My Life"))
        assertTrue(music("311", "Amber"))
    }

    @Test
    fun `fields made of ambiguous words only are rejected`() {
        assertFalse(music("Radio", "Live"))
        assertFalse(music("Music", "Online"))
        assertFalse(music("Info", "Service"))
    }

    @Test
    fun `live recordings and year ranges are kept`() {
        assertTrue(music("Bruce Springsteen", "Live 1975-1985"))
        assertTrue(music("Mecano", "Hijo de la luna (en directo)"))
        assertTrue(music("Pink Floyd", "Wish You Were Here (Live)"))
    }

    @Test
    fun `missing artist or title is rejected`() {
        assertFalse(music("", "One More Time"))
        assertFalse(music("Daft Punk", ""))
        assertFalse(music("  ", "  "))
        assertFalse(music("123", "456"))
    }

    @Test
    fun `placeholders are rejected`() {
        assertFalse(music("Unknown", "Unknown"))
        assertFalse(music("Unknown Artist", "Track 1"))
        assertFalse(music("Unbekannt", "Ohne Titel"))
        assertFalse(music("Desconocido", "Sin título"))
        assertFalse(music("Sconosciuto", "Senza titolo"))
        assertFalse(music("Неизвестен", "Без заглавие"))
        assertFalse(music("N/A", "N/A"))
    }

    @Test
    fun `news traffic and weather are rejected in all languages`() {
        assertFalse(music("News", "BBC World Service"))
        assertFalse(music("Breaking News", "Headlines at six"))
        assertFalse(music("Bayern 3", "Nachrichten", station = "BR"))
        assertFalse(music("Verkehr", "A9 Stau zwischen München und Nürnberg"))
        assertFalse(music("Wetter", "Sonnig bei 20 Grad"))
        assertFalse(music("Cadena SER", "Noticias de la mañana", station = "SER"))
        assertFalse(music("Rai", "Giornale Radio", station = "Rai Radio 2"))
        assertFalse(music("Meteo", "Previsioni per domani"))
        assertFalse(music("БНР", "Новини", station = "Хоризонт"))
        assertFalse(music("Пътна обстановка", "Задръстване на Цариградско шосе"))
    }

    @Test
    fun `ads jingles and station ids are rejected`() {
        assertFalse(music("Werbung", "Werbung"))
        assertFalse(music("Advertisement", "Buy now"))
        assertFalse(music("Jingle", "Radio Test"))
        assertFalse(music("Station ID", "Your number one"))
        assertFalse(music("Publicidad", "Ofertas de verano"))
        assertFalse(music("Pubblicità", "Offerte"))
        assertFalse(music("Реклама", "Промоции"))
        assertFalse(music("Promo", "Weekend Special"))
    }

    @Test
    fun `station slogans are rejected`() {
        assertFalse(music("Antenne Bayern", "Wir lieben Bayern", station = "ANTENNE BAYERN"))
        assertFalse(music("1LIVE", "Das junge Radio", station = "1LIVE"))
        assertFalse(music("Hits", "Radio Test - mehr Musik", station = "Radio Test"))
        assertFalse(music("Du hörst", "Radio Test", station = "Something else"))
        assertFalse(music("You are listening to", "Smooth FM", station = "Other"))
        assertFalse(music("Stai ascoltando", "Radio Deejay", station = "Other"))
        assertFalse(music("Estás escuchando", "Los 40", station = "Other"))
        assertFalse(music("Вие слушате", "Радио Енерджи", station = "Other"))
    }

    @Test
    fun `urls emails and phone numbers are rejected`() {
        assertFalse(music("www.radiotest.de", "Hier läuft Musik"))
        assertFalse(music("Visit", "https://example.com/promo"))
        assertFalse(music("Mail us", "studio@radiotest.fm"))
        assertFalse(music("Call now", "0800 123 45 67"))
        assertFalse(music("Radio Test", "radiotest.com", station = "Other"))
    }

    @Test
    fun `overly long text is rejected`() {
        assertFalse(music("Shop", "A".repeat(200)))
    }
}
