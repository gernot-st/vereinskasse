package de.vereinskasse.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import de.vereinskasse.logik.KassenStore
import de.vereinskasse.logik.UmsatzQuelle
import de.vereinskasse.logik.umsaetzeAlsCsv
import de.vereinskasse.logik.Plattform
import de.vereinskasse.logik.abschluss
import de.vereinskasse.logik.abschlussBerechnen
import de.vereinskasse.logik.amTag
import de.vereinskasse.logik.festtage
import de.vereinskasse.logik.tagText
import kotlinx.datetime.LocalDate
import de.vereinskasse.logik.alsText
import de.vereinskasse.logik.dateiname
import de.vereinskasse.logik.datumZeit
import de.vereinskasse.logik.export
import de.vereinskasse.logik.geld
import de.vereinskasse.logik.jetzt
import de.vereinskasse.logik.sortiertNach
import de.vereinskasse.logik.summeCent
import de.vereinskasse.logik.uhrzeit
import de.vereinskasse.logik.zusammenfuehren
import de.vereinskasse.model.Abschluss
import de.vereinskasse.model.Veranstaltung
import de.vereinskasse.model.Verein

/** Kennung des eigenen Abschlusses: pro Veranstaltung und Gerät gleich, damit ein erneuter Import ersetzt. */
fun eigeneAbschlussId(veranstaltung: Veranstaltung, geraeteId: String) = "${veranstaltung.id}_$geraeteId"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuswertungSeite(store: KassenStore, plattform: Plattform, zurueck: () -> Unit, startTag: LocalDate? = null) {
    val verein = store.aktiverVerein
    var gewaehlteId by remember { mutableStateOf(verein?.aktiveVeranstaltungId) }
    val veranstaltung = verein?.veranstaltungen?.firstOrNull { it.id == gewaehlteId }
        ?: verein?.veranstaltungen?.maxByOrNull { it.erstelltAm }
    var teilenMenue by remember { mutableStateOf(false) }
    var fremdLoeschen by remember { mutableStateOf<Abschluss?>(null) }
    // null = alle Tage
    var tag by remember(veranstaltung?.id) { mutableStateOf(startTag) }

    // Vollständiger eigener Abschluss (für die Abschluss-Datei immer alle Tage)
    val eigenerVoll = if (verein != null && veranstaltung != null) {
        veranstaltung.abschlussBerechnen(
            eigeneAbschlussId(veranstaltung, store.daten.geraeteId),
            store.daten.geraetename, verein.name, jetzt(),
        )
    } else null
    val tage = veranstaltung?.let { v -> (v.bestellungen + v.fremdAbschluesse.flatMap { it.bestellungen }).festtage() } ?: emptyList()
    if (tag != null && tag !in tage) tag = null
    val eigener = if (tag == null || veranstaltung == null) eigenerVoll else eigenerVoll?.let {
        veranstaltung.bestellungen.amTag(tag).abschluss(it.id, it.geraet, it.vereinName, it.veranstaltungName, it.erstelltAm)
    }
    val fremdeAmTag = veranstaltung?.fremdAbschluesse?.mapNotNull { it.amTag(tag) } ?: emptyList()
    val fremdeOhneZeit = veranstaltung?.fremdAbschluesse?.filter { !it.enthaeltBestellungen } ?: emptyList()
    val gesamt = if (eigener != null && fremdeAmTag.isNotEmpty()) {
        (listOf(eigener) + fremdeAmTag).zusammenfuehren("Alle Geräte", eigener.vereinName, eigener.veranstaltungName, jetzt())
    } else null
    val tagTitel = tag?.let { " · ${tagText(it)}" } ?: ""

    /** Eigene Bestellungen dieser Kasse (alle Tage) als Datei für den Kassier. */
    fun umsatzDateiTeilen() {
        val a = eigenerVoll ?: return
        plattform.teileDatei(dateiname("${a.veranstaltungName}_${a.geraet}", "Umsaetze"), a.export())
    }

    /** Umsatzliste aller Kassen mit Uhrzeiten (alle Tage) für Excel. */
    fun umsatzCsvTeilen() {
        if (verein == null || veranstaltung == null) return
        val quellen = listOf(UmsatzQuelle(store.daten.geraetename, veranstaltung.bestellungen)) +
            veranstaltung.fremdAbschluesse.filter { it.enthaeltBestellungen }.map { UmsatzQuelle(it.geraet, it.bestellungen) }
        plattform.teileDatei(
            dateiname(veranstaltung.name, "Umsaetze", "csv"),
            umsaetzeAlsCsv(verein, veranstaltung.name, quellen),
            "text/csv",
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = kopfzeile(),
                title = { Text("Auswertung") },
                navigationIcon = { IconButton(onClick = zurueck) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = {
                    if (eigener != null && eigenerVoll != null) {
                        Box {
                            IconButton(onClick = { teilenMenue = true }) { Icon(Icons.Default.Share, "Teilen") }
                            DropdownMenu(expanded = teilenMenue, onDismissRequest = { teilenMenue = false }) {
                                DropdownMenuItem(
                                    text = { Text("Umsatz-Datei teilen (zum Zusammenführen)") },
                                    onClick = { teilenMenue = false; umsatzDateiTeilen() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Umsätze als CSV (Excel)") },
                                    onClick = { teilenMenue = false; umsatzCsvTeilen() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Zusammenfassung als Text (WhatsApp)") },
                                    onClick = { teilenMenue = false; plattform.teileText(auswertungsText(eigener, gesamt, verein, tag)) },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innen ->
        if (verein == null || veranstaltung == null || eigener == null) {
            Box(Modifier.padding(innen).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Noch keine Veranstaltung vorhanden.", textAlign = TextAlign.Center)
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(innen).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (verein.veranstaltungen.size > 1) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        items(verein.veranstaltungen.sortedByDescending { it.erstelltAm }, key = { it.id }) { v ->
                            FilterChip(selected = v.id == veranstaltung.id, onClick = { gewaehlteId = v.id }, label = { Text(v.name) })
                        }
                    }
                }
            }
            if (tage.size > 1) {
                item {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                        Text("Tag", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(selected = tag == null, onClick = { tag = null }, label = { Text("Alle Tage") })
                            }
                            items(tage) { t ->
                                FilterChip(selected = tag == t, onClick = { tag = t }, label = { Text(tagText(t)) })
                            }
                        }
                    }
                }
            }
            item {
                Column(Modifier.widthIn(max = 640.dp)) {
                    Text(
                        "${veranstaltung.name}$tagTitel · ${store.daten.geraetename}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Ueberblick(eigener)
                    if (tag == null) {
                        Kassenstand(store, verein, veranstaltung, eigener)
                    } else {
                        Abschnitt("Kassenstand") {
                            Text(
                                "Der Kassenstand gilt für die ganze Veranstaltung – unter „Alle Tage“ eintragen.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    ArtikelTabelle("Verkaufte Artikel", eigener, verein)
                }
            }
            item {
                Column(Modifier.widthIn(max = 640.dp)) {
                    VerlaufAbschnitt(
                        verein = verein,
                        titel = "${veranstaltung.name}$tagTitel",
                        bestellungen = (veranstaltung.bestellungen + veranstaltung.fremdAbschluesse.flatMap { it.bestellungen }).amTag(tag),
                        mehrereGeraete = veranstaltung.fremdAbschluesse.any { it.enthaeltBestellungen },
                        fehlendeGeraete = fremdeOhneZeit.map { it.geraet },
                        logo = store.logoBild(verein.logoId),
                        plattform = plattform,
                    )
                }
            }
            item {
                Column(Modifier.widthIn(max = 640.dp)) {
                    Abschnitt("Mehrere Kassen zusammenführen") {
                        Text(
                            "Auf den anderen Kassen unten in der Auswertung „Umsatz-Datei teilen“ wählen und an den Kassier " +
                                "schicken. Der Kassier importiert die Dateien hier – oder eine Umsatzliste (CSV) aus Excel.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (f in veranstaltung.fremdAbschluesse) {
                            Card(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                        Text(f.geraet, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "Stand ${datumZeit(f.erstelltAm)} · ${f.anzahlBestellungen} Bestellungen",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        if (!f.enthaeltBestellungen) {
                                            Text(
                                                "Ältere App-Version ohne Uhrzeiten – fehlt in Tagesauswahl und Verlauf. Bitte neu schicken lassen.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                    Text(geld((f.amTag(tag) ?: f).kassenEinnahmeCent), style = MaterialTheme.typography.titleSmall)
                                    IconButton(onClick = { fremdLoeschen = f }) { Icon(Icons.Default.Delete, "Entfernen") }
                                }
                            }
                        }
                        OutlinedButton(onClick = { plattform.dateiOeffnen() }, modifier = Modifier.padding(top = 8.dp)) {
                            Text("Umsätze importieren (Datei oder CSV)")
                        }
                    }
                    if (gesamt != null) {
                        Abschnitt("Gesamt aller Geräte (${fremdeAmTag.size + 1})$tagTitel") {
                            WertZeile("Einnahmen gesamt", geld(gesamt.kassenEinnahmeCent), hervorheben = true)
                            WertZeile("davon Umsatz Artikel", geld(gesamt.artikelUmsatzCent))
                            if (gesamt.pfandEinCent != 0L || gesamt.pfandAusCent != 0L) {
                                WertZeile("Pfand eingenommen / ausgezahlt", "${geld(gesamt.pfandEinCent)} / ${geld(gesamt.pfandAusCent)}")
                            }
                            WertZeile("Bestellungen", gesamt.anzahlBestellungen.toString())
                        }
                        ArtikelTabelle("Artikel aller Geräte", gesamt, verein)
                    }
                    Bestellliste(veranstaltung.copy(bestellungen = veranstaltung.bestellungen.amTag(tag)))
                    Abschnitt("Teilen und Exportieren") {
                        Button(onClick = { umsatzDateiTeilen() }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Share, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Umsatz-Datei teilen (zum Zusammenführen)")
                        }
                        Text(
                            "Alle Bestellungen dieser Kasse mit Uhrzeit – für den Kassier zum Importieren.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        OutlinedButton(onClick = { umsatzCsvTeilen() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Umsätze als CSV (Excel)")
                        }
                        Text(
                            "Eine Zeile pro verkauftem Artikel mit Datum und Uhrzeit, alle Kassen und alle Tage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        OutlinedButton(
                            onClick = { plattform.teileText(auswertungsText(eigener, gesamt, verein, tag)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Zusammenfassung als Text (WhatsApp)")
                        }
                    }
                }
            }
        }
    }

    fremdLoeschen?.let { f ->
        BestaetigenDialog(
            titel = "Abschluss entfernen?",
            text = "Der Abschluss von „${f.geraet}“ wird aus dieser Auswertung entfernt.",
            bestaetigen = "Entfernen",
            onBestaetigen = {
                if (verein != null && veranstaltung != null) {
                    store.veranstaltungAendern(verein.id, veranstaltung.id) { v ->
                        v.copy(fremdAbschluesse = v.fremdAbschluesse.filter { it.id != f.id })
                    }
                }
                fremdLoeschen = null
            },
            onAbbrechen = { fremdLoeschen = null },
        )
    }
}

private fun auswertungsText(eigener: Abschluss, gesamt: Abschluss?, verein: Verein?, tag: LocalDate?): String {
    val zusatz = tag?.let { " – ${tagText(it)}" } ?: ""
    val mitKasse = tag == null
    return if (gesamt == null) eigener.alsText("Abschluss ${eigener.geraet}$zusatz", mitKassenstand = mitKasse, verein = verein)
    else gesamt.alsText("Abschluss aller Geräte$zusatz", mitKassenstand = false, verein = verein) + "\n\n" +
        eigener.alsText("Davon ${eigener.geraet}$zusatz", mitKassenstand = mitKasse, verein = verein)
}

@Composable
private fun Ueberblick(a: Abschluss) {
    Abschnitt("Überblick") {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Einnahmen", style = MaterialTheme.typography.labelLarge)
                Text(geld(a.kassenEinnahmeCent), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                WertZeile("Umsatz Artikel", geld(a.artikelUmsatzCent))
                if (a.pfandEinCent != 0L || a.pfandAusCent != 0L) {
                    WertZeile("Pfand eingenommen", geld(a.pfandEinCent))
                    WertZeile("Pfand ausgezahlt", geld(-a.pfandAusCent))
                }
                WertZeile("Bestellungen", a.anzahlBestellungen.toString())
                val helfer = a.artikel.sumOf { it.helferMenge }
                if (helfer > 0) WertZeile("Helferbuchungen (0 €)", helfer.toString())
                if (a.anzahlStornos > 0) WertZeile("Stornos", "${a.anzahlStornos} (${geld(a.stornoSummeCent)})")
            }
        }
    }
}

@Composable
private fun Kassenstand(store: KassenStore, verein: Verein, veranstaltung: Veranstaltung, a: Abschluss) {
    Abschnitt("Kassenstand") {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                key(veranstaltung.id) {
                    BetragFeld(
                        "Anfangsbestand (Wechselgeld)",
                        veranstaltung.anfangsbestandCent,
                        { wert ->
                            if (wert != null) store.veranstaltungAendern(verein.id, veranstaltung.id) { it.copy(anfangsbestandCent = wert) }
                        },
                        Modifier.fillMaxWidth(),
                    )
                }
                WertZeile("Soll in der Kasse", geld(a.sollBestandCent), Modifier.padding(top = 8.dp), hervorheben = true)
                key(veranstaltung.id) {
                    BetragFeld(
                        "Ist – gezählter Kassenstand",
                        veranstaltung.istBestandCent,
                        { wert -> store.veranstaltungAendern(verein.id, veranstaltung.id) { it.copy(istBestandCent = wert) } },
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
                veranstaltung.istBestandCent?.let { ist ->
                    val differenz = ist - a.sollBestandCent
                    WertZeile(
                        when {
                            differenz == 0L -> "Differenz – stimmt genau"
                            differenz > 0 -> "Differenz (zu viel)"
                            else -> "Differenz (zu wenig)"
                        },
                        geld(differenz),
                        Modifier.padding(top = 8.dp),
                        hervorheben = true,
                        wertFarbe = when {
                            differenz == 0L -> Gruen
                            differenz < 0 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.tertiary
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtikelTabelle(titel: String, a: Abschluss, verein: Verein) {
    Abschnitt(titel) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (a.artikel.isEmpty()) {
                    Text("Noch nichts verkauft.", modifier = Modifier.padding(vertical = 8.dp))
                }
                for ((i, s) in a.artikel.sortiertNach(verein).withIndex()) {
                    if (i > 0) HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.menge}×", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(52.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (s.helferMenge > 0) {
                                Text("davon ${s.helferMenge} Helfer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        Text(geld(s.umsatzCent), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun Bestellliste(veranstaltung: Veranstaltung) {
    var offen by remember { mutableStateOf(false) }
    val liste = veranstaltung.bestellungen.sortedByDescending { it.zeit }
    if (liste.isEmpty()) return
    Abschnitt("Bestellungen (${liste.size})") {
        TextButton(onClick = { offen = !offen }) { Text(if (offen) "Ausblenden" else "Alle Bestellungen anzeigen") }
        if (offen) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    for ((i, b) in liste.withIndex()) {
                        if (i > 0) HorizontalDivider()
                        val deko = if (b.storniert) TextDecoration.LineThrough else TextDecoration.None
                        val farbe = if (b.storniert) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(uhrzeit(b.zeit), modifier = Modifier.width(56.dp), color = farbe, textDecoration = deko)
                            Text(
                                b.positionen.joinToString(", ") { "${it.menge}× ${it.name}" } + if (b.storniert) " (storniert)" else "",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = farbe,
                                textDecoration = deko,
                            )
                            Text(geld(b.positionen.summeCent()), color = farbe, textDecoration = deko)
                        }
                    }
                }
            }
        }
    }
}
