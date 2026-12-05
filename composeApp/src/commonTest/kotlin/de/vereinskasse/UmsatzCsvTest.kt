package de.vereinskasse

import de.vereinskasse.logik.*
import de.vereinskasse.model.*
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UmsatzCsvTest {
    private val zone = TimeZone.UTC
    private val basis = 1_781_373_600_000L // 13.06.2026 18:00:00 UTC
    private val bier = Artikel("a1", "Bier 0,5", 350, "g1", 200)
    private val wurst = Artikel("a2", "Bratwurst", 400, "g2")
    private val verein = Verein(
        "v", "TSV", listOf(Gruppe("g1", "Getränke", 1), Gruppe("g2", "Essen", 2)), listOf(bier, wurst),
        veranstaltungen = listOf(Veranstaltung("e1", "Sommerfest", 0)), aktiveVeranstaltungId = "e1",
    )

    private val kasseB = listOf(
        Bestellung("x1", basis + 5_000, emptyList<Position>().artikelHinzufuegen(bier, false, true).artikelHinzufuegen(bier, false, true)
            .artikelHinzufuegen(wurst, false, true)),
        Bestellung("x2", basis + 65_000, emptyList<Position>().artikelHinzufuegen(bier, true, false).pfandRueckgabeHinzufuegen(200)),
        Bestellung("x3", basis + 3_600_000, emptyList<Position>().artikelHinzufuegen(wurst, false, true), storniert = true),
    )

    @Test
    fun exportFormat() {
        val csv = umsaetzeAlsCsv(verein, "Sommerfest", listOf(UmsatzQuelle("Kasse B", kasseB)), zone)
        val zeilen = csv.removePrefix("﻿").trim().split("\r\n")
        assertEquals("Datum;Uhrzeit;Kasse;Veranstaltung;Bestellnummer;Gruppe;Artikel;Menge;Einzelpreis;Pfand;Summe;Helfer;Storniert", zeilen[0])
        assertEquals("13.06.2026;18:00:05;Kasse B;Sommerfest;1;Getränke;Bier 0,5;2;3,50;2,00;11,00;nein;nein", zeilen[1])
        assertEquals("13.06.2026;18:00:05;Kasse B;Sommerfest;1;Essen;Bratwurst;1;4,00;0,00;4,00;nein;nein", zeilen[2])
        assertEquals("13.06.2026;18:01:05;Kasse B;Sommerfest;2;Getränke;Bier 0,5;1;0,00;0,00;0,00;ja;nein", zeilen[3])
        assertEquals("13.06.2026;18:01:05;Kasse B;Sommerfest;2;;Pfand zurück;1;0,00;-2,00;-2,00;nein;nein", zeilen[4])
        assertTrue(zeilen[5].endsWith(";Bratwurst;1;4,00;0,00;4,00;nein;ja"))
        assertTrue(istUmsatzCsv(csv))
        assertTrue(!istUmsatzCsv("Gruppe;Artikel;Preis\nGetränke;Bier;3"))
    }

    @Test
    fun rundreiseUndImport() {
        val csv = umsaetzeAlsCsv(
            verein, "Sommerfest",
            listOf(UmsatzQuelle("Kasse A", kasseB.take(1)), UmsatzQuelle("Kasse B", kasseB)), zone,
        )
        val e = umsatzCsvLesen(textDekodieren(csv.encodeToByteArray()), verein, zone)
        assertEquals(emptyList(), e.fehler)
        assertEquals(setOf("Sommerfest"), e.veranstaltungen)
        val b = e.kassen.first { it.kasse == "Kasse B" }
        assertEquals(3, b.bestellungen.size)
        // Gleiche Auswertung wie das Original
        val original = kasseB.abschluss("o", "Kasse B", "TSV", "Sommerfest", 0)
        val gelesen = b.bestellungen.abschluss("o", "Kasse B", "TSV", "Sommerfest", 0)
        assertEquals(original.kassenEinnahmeCent, gelesen.kassenEinnahmeCent)
        assertEquals(original.artikel.toSet(), gelesen.artikel.toSet())
        assertEquals(original.anzahlStornos, gelesen.anzahlStornos)
        assertEquals(kasseB.map { it.zeit }, b.bestellungen.map { it.zeit })
        assertEquals("a1", b.bestellungen[0].positionen[0].artikelId)
        assertTrue(b.bestellungen[1].positionen[1].pfandRueckgabe)

        // Import beim Kassier "Kasse A": eigene Kasse wird übersprungen
        val daten = AppDaten(listOf(verein), "v", geraetename = "Kasse A")
        val v1 = daten.umsatzCsvImportieren("v", "e1", e, 0).vereine[0].veranstaltungen[0]
        assertEquals(listOf("Kasse B"), v1.fremdAbschluesse.map { it.geraet })
        assertEquals(3, v1.fremdAbschluesse[0].bestellungen.size)
        // Erneuter Import ersetzt den Stand statt ihn zu verdoppeln – auch wenn B vorher per Datei kam
        val mitDatei = daten.abschlussImportieren("v", "e1", kasseB.abschluss("json-id", "kasse b", "TSV", "Sommerfest", 0))
        val v2 = mitDatei.umsatzCsvImportieren("v", "e1", e, 0).umsatzCsvImportieren("v", "e1", e, 0).vereine[0].veranstaltungen[0]
        assertEquals(1, v2.fremdAbschluesse.size)
    }

    @Test
    fun excelBearbeitetUndFehler() {
        // Excel speichert z. B. ohne Sekunden, mit Komma-Trenner und kurzer Jahreszahl
        val text = "Datum,Uhrzeit,Kasse,Artikel,Menge,Einzelpreis\r\n13.06.26,18:30,Kasse C,\"Bier 0,5\",2,\"3,50\"\r\n" +
            "xx,18:31,Kasse C,Cola,1,\"2,50\"\r\n14.06.2026,11:00,Kasse C,Kaffee,abc,2\r\n"
        val e = umsatzCsvLesen(text, verein, zone)
        assertEquals(2, e.fehler.size)
        val c = e.kassen.single()
        assertEquals(1, c.bestellungen.size)
        assertEquals(basis + 30 * 60_000L, c.bestellungen[0].zeit)
        assertEquals(700L, c.bestellungen[0].positionen.summeCent())
        assertFailsWith<CsvFehler> { umsatzCsvLesen("Datum;Kasse\n1;2", verein, zone) }
    }
}
