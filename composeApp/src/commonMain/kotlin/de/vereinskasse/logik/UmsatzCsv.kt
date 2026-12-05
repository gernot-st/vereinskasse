package de.vereinskasse.logik

import de.vereinskasse.model.Abschluss
import de.vereinskasse.model.AppDaten
import de.vereinskasse.model.Bestellung
import de.vereinskasse.model.Position
import de.vereinskasse.model.Verein
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Die Bestellungen einer Kasse. */
data class UmsatzQuelle(val kasse: String, val bestellungen: List<Bestellung>)

private val UMSATZ_KOPF = arrayOf(
    "Datum", "Uhrzeit", "Kasse", "Veranstaltung", "Bestellnummer", "Gruppe", "Artikel",
    "Menge", "Einzelpreis", "Pfand", "Summe", "Helfer", "Storniert",
)

private fun zwei(n: Int) = n.toString().padStart(2, '0')

private fun csvFeld(text: String): String =
    if (text.any { it == ';' || it == '"' || it == '\n' || it == '\r' } || text != text.trim()) {
        "\"" + text.replace("\"", "\"\"") + "\""
    } else text

/**
 * Umsatzliste für Excel: eine Zeile pro verkauftem Artikel (bzw. Pfand-Rückgabe), mit Datum und Uhrzeit.
 * Bestellnummern werden je Kasse in zeitlicher Reihenfolge ab 1 vergeben.
 */
fun umsaetzeAlsCsv(
    verein: Verein,
    veranstaltungName: String,
    quellen: List<UmsatzQuelle>,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): String {
    val gruppeNachArtikelId = verein.artikel.associate { a -> a.id to verein.gruppen.firstOrNull { it.id == a.gruppeId }?.name }
    val gruppeNachName = verein.artikel.associate { a -> a.name.lowercase() to verein.gruppen.firstOrNull { it.id == a.gruppeId }?.name }
    data class Zeile(val zeit: Long, val kasse: String, val nr: Int, val position: Position, val storniert: Boolean)

    val zeilen = quellen.flatMap { q ->
        q.bestellungen.sortedBy { it.zeit }.flatMapIndexed { i, b ->
            b.positionen.map { Zeile(b.zeit, q.kasse, i + 1, it, b.storniert) }
        }
    }.sortedWith(compareBy({ it.zeit }, { it.kasse }, { it.nr }))

    return buildString {
        append('﻿')
        append(UMSATZ_KOPF.joinToString(";")).append("\r\n")
        for (z in zeilen) {
            val t = Instant.fromEpochMilliseconds(z.zeit).toLocalDateTime(zone)
            val p = z.position
            val gruppe = if (p.pfandRueckgabe) "" else
                p.artikelId?.let { gruppeNachArtikelId[it] } ?: gruppeNachName[p.name.lowercase()] ?: ""
            val felder = listOf(
                "${zwei(t.dayOfMonth)}.${zwei(t.monthNumber)}.${t.year}",
                "${zwei(t.hour)}:${zwei(t.minute)}:${zwei(t.second)}",
                z.kasse,
                veranstaltungName,
                z.nr.toString(),
                gruppe,
                p.name,
                p.menge.toString(),
                geldEingabe(p.einzelpreisCent),
                geldEingabe(p.pfandCent),
                geldEingabe(p.summeCent),
                if (p.helfer) "ja" else "nein",
                if (z.storniert) "ja" else "nein",
            )
            append(felder.joinToString(";") { csvFeld(it) }).append("\r\n")
        }
    }
}

// ---------- Import ----------

data class UmsatzCsvErgebnis(
    val kassen: List<UmsatzQuelle>,
    /** In der Datei genannte Veranstaltungen. */
    val veranstaltungen: Set<String>,
    val fehler: List<String>,
)

private val UMSATZ_SPALTEN = mapOf(
    "datum" to listOf("datum"),
    "uhrzeit" to listOf("uhrzeit", "zeit"),
    "kasse" to listOf("kasse", "gerät", "geraet"),
    "veranstaltung" to listOf("veranstaltung"),
    "nr" to listOf("bestellnummer", "bestellung", "nr"),
    "artikel" to listOf("artikel", "name"),
    "menge" to listOf("menge", "anzahl", "stück", "stueck"),
    "preis" to listOf("einzelpreis", "preis"),
    "pfand" to listOf("pfand"),
    "helfer" to listOf("helfer"),
    "storniert" to listOf("storniert", "storno"),
)

private fun kopfDerDatei(text: String): List<String> {
    val trenner = trennerErkennen(text)
    return csvZerlegen(text.lineSequence().firstOrNull { it.isNotBlank() } ?: "", trenner)
        .firstOrNull()?.map { it.trim().removePrefix("﻿").lowercase() } ?: emptyList()
}

/** Erkennt eine Umsatzliste (statt einer Artikelliste) an den Spalten Datum, Uhrzeit und Kasse. */
fun istUmsatzCsv(text: String): Boolean {
    val kopf = kopfDerDatei(text)
    return "datum" in kopf && kopf.any { it == "uhrzeit" || it == "zeit" } && kopf.any { it == "kasse" || it == "gerät" || it == "geraet" }
}

private fun datumLesen(text: String): LocalDate? {
    val t = text.trim()
    return try {
        when {
            t.contains('.') -> t.split('.').let { (d, m, j) ->
                LocalDate(j.trim().toInt().let { if (it < 100) 2000 + it else it }, m.trim().toInt(), d.trim().toInt())
            }
            t.contains('-') -> LocalDate.parse(t.take(10))
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

private fun zeitLesen(text: String): LocalTime? = try {
    val teile = text.trim().split(':').map { it.trim().toInt() }
    LocalTime(teile[0], teile.getOrElse(1) { 0 }, teile.getOrElse(2) { 0 })
} catch (_: Exception) {
    null
}

private val JA_WERTE = setOf("ja", "j", "yes", "1", "true", "wahr", "x")

fun umsatzCsvLesen(text: String, verein: Verein?, zone: TimeZone = TimeZone.currentSystemDefault()): UmsatzCsvErgebnis {
    val trenner = trennerErkennen(text)
    val zeilen = csvZerlegen(text, trenner)
    val kopfIndex = zeilen.indexOfFirst { z -> z.any { it.isNotBlank() } }
    if (kopfIndex < 0) throw CsvFehler("Die Datei ist leer.")
    val kopf = zeilen[kopfIndex].map { it.trim().removePrefix("﻿").lowercase() }
    val spalte = UMSATZ_SPALTEN.mapValues { (_, namen) -> kopf.indexOfFirst { it in namen } }.filterValues { it >= 0 }
    val fehlend = listOf("datum", "uhrzeit", "kasse", "artikel", "menge", "preis").filter { it !in spalte }
    if (fehlend.isNotEmpty()) {
        throw CsvFehler("Der Umsatzliste fehlen Spalten: ${fehlend.joinToString()}. Erwartet wird die Kopfzeile aus dem Export der App.")
    }

    val artikelNachName = verein?.artikel?.associateBy { it.name.lowercase() } ?: emptyMap()
    data class Roh(val kasse: String, val nr: String, val zeit: Long, val position: Position, val storniert: Boolean)
    val roh = mutableListOf<Roh>()
    val fehler = mutableListOf<String>()
    val veranstaltungen = mutableSetOf<String>()

    for (z in (kopfIndex + 1) until zeilen.size) {
        val werte = zeilen[z]
        val nrZeile = z + 1
        fun wert(name: String) = spalte[name]?.let { werte.getOrNull(it) }?.trim() ?: ""
        if (werte.all { it.isBlank() }) continue

        val datum = datumLesen(wert("datum"))
        val zeit = zeitLesen(wert("uhrzeit"))
        if (datum == null || zeit == null) {
            fehler += "Zeile $nrZeile: Datum/Uhrzeit „${wert("datum")} ${wert("uhrzeit")}“ ungültig."
            continue
        }
        val kasse = wert("kasse")
        val name = wert("artikel")
        if (kasse.isEmpty() || name.isEmpty()) {
            fehler += "Zeile $nrZeile: Kasse oder Artikel fehlt."
            continue
        }
        val menge = wert("menge").replace(",00", "").toIntOrNull()
        val preis = parseGeld(wert("preis"))
        val pfand = wert("pfand").let { if (it.isEmpty()) 0L else parseGeld(it) }
        if (menge == null || menge <= 0 || preis == null || pfand == null) {
            fehler += "Zeile $nrZeile ($name): Menge, Einzelpreis oder Pfand ungültig."
            continue
        }
        wert("veranstaltung").takeIf { it.isNotEmpty() }?.let { veranstaltungen += it }
        val rueckgabe = pfand < 0 && preis == 0L
        val artikel = if (rueckgabe) null else artikelNachName[name.lowercase()]
        val position = Position(
            artikelId = artikel?.id,
            name = name,
            menge = menge,
            einzelpreisCent = preis,
            pfandCent = pfand,
            helfer = wert("helfer").lowercase() in JA_WERTE,
            pfandRueckgabe = rueckgabe,
        )
        val zeitpunkt = LocalDateTime(datum, zeit).toInstant(zone).toEpochMilliseconds()
        roh += Roh(kasse, wert("nr").ifEmpty { zeitpunkt.toString() }, zeitpunkt, position, wert("storniert").lowercase() in JA_WERTE)
    }
    if (roh.isEmpty()) {
        throw CsvFehler(if (fehler.isEmpty()) "Die Umsatzliste enthält keine Umsätze." else "Keine gültigen Zeilen gefunden.\n" + fehler.take(5).joinToString("\n"))
    }

    val kassen = roh.groupBy { it.kasse }.map { (kasse, zeilenDerKasse) ->
        val bestellungen = zeilenDerKasse.groupBy { it.nr }.map { (nr, teile) ->
            Bestellung(
                id = "csv:${kasse.lowercase()}:$nr",
                zeit = teile.minOf { it.zeit },
                positionen = teile.map { it.position },
                storniert = teile.any { it.storniert },
            )
        }.sortedBy { it.zeit }
        UmsatzQuelle(kasse, bestellungen)
    }
    return UmsatzCsvErgebnis(kassen, veranstaltungen, fehler)
}

/**
 * Übernimmt Kassen aus einer Umsatzliste als Abschlüsse anderer Geräte in die Veranstaltung.
 * Die eigene Kasse (gleicher Gerätename) wird übersprungen; ein vorhandener Stand derselben Kasse wird ersetzt.
 */
fun AppDaten.umsatzCsvImportieren(
    vereinId: String,
    veranstaltungId: String,
    ergebnis: UmsatzCsvErgebnis,
    zeit: Long,
): AppDaten {
    val verein = vereine.firstOrNull { it.id == vereinId } ?: return this
    return ersetzeVerein(
        verein.copy(veranstaltungen = verein.veranstaltungen.map { v ->
            if (v.id != veranstaltungId) return@map v
            val neu: List<Abschluss> = ergebnis.kassen
                .filter { !it.kasse.equals(geraetename, ignoreCase = true) }
                .map { q -> q.bestellungen.abschluss("csv:${v.id}:${q.kasse.lowercase()}", q.kasse, verein.name, v.name, zeit) }
            val ersetzt = neu.map { it.geraet.lowercase() }.toSet()
            v.copy(fremdAbschluesse = v.fremdAbschluesse.filter { it.geraet.lowercase() !in ersetzt } + neu)
        })
    )
}
