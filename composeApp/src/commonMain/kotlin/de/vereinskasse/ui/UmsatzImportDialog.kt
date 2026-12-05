package de.vereinskasse.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.vereinskasse.logik.CsvFehler
import de.vereinskasse.logik.KassenStore
import de.vereinskasse.logik.UmsatzCsvErgebnis
import de.vereinskasse.logik.geld
import de.vereinskasse.logik.jetzt
import de.vereinskasse.logik.summeCent
import de.vereinskasse.logik.umsatzCsvImportieren
import de.vereinskasse.logik.umsatzCsvLesen

/** Vorschau und Import einer Umsatzliste (CSV mit Datum, Uhrzeit, Kasse …). */
@Composable
fun UmsatzCsvImportDialog(store: KassenStore, text: String, fertig: () -> Unit) {
    val verein = store.aktiverVerein
    val veranstaltung = store.aktiveVeranstaltung
    if (verein == null || veranstaltung == null) {
        HinweisDialog(
            "Umsätze importieren",
            "Bitte zuerst den Verein und die Veranstaltung auswählen, zu der die Umsätze gehören.",
            fertig,
        )
        return
    }
    val ergebnis: Result<UmsatzCsvErgebnis> = remember(text) {
        try {
            Result.success(umsatzCsvLesen(text, verein))
        } catch (e: CsvFehler) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(CsvFehler("Die Umsatzliste konnte nicht gelesen werden."))
        }
    }
    val e = ergebnis.getOrElse {
        HinweisDialog("Import nicht möglich", it.message ?: "Unbekannter Fehler", fertig)
        return
    }
    val eigene = store.daten.geraetename
    val importierbar = e.kassen.filter { !it.kasse.equals(eigene, ignoreCase = true) }
    val andereVeranstaltung = e.veranstaltungen.filter { !it.equals(veranstaltung.name, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = fertig,
        title = { Text("Umsätze importieren?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("In die Veranstaltung „${veranstaltung.name}“ (${verein.name}):", fontWeight = FontWeight.Bold)
                for (k in e.kassen) {
                    val gueltig = k.bestellungen.filter { !it.storniert }
                    val zusatz = when {
                        k.kasse.equals(eigene, ignoreCase = true) -> " – eigene Kasse, wird übersprungen"
                        veranstaltung.fremdAbschluesse.any { it.geraet.equals(k.kasse, ignoreCase = true) } -> " – ersetzt den bisherigen Stand"
                        else -> ""
                    }
                    Text(
                        "• ${k.kasse}: ${gueltig.size} Bestellungen, ${geld(gueltig.sumOf { it.positionen.summeCent() })}$zusatz",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (andereVeranstaltung.isNotEmpty()) {
                    Text(
                        "Achtung: Die Datei stammt von „${andereVeranstaltung.joinToString()}“.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (e.fehler.isNotEmpty()) {
                    Column(Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            if (e.fehler.size == 1) "1 Zeile wird übersprungen:" else "${e.fehler.size} Zeilen werden übersprungen:",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        for (f in e.fehler.take(20)) Text("• $f", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                store.aendern { it.umsatzCsvImportieren(verein.id, veranstaltung.id, e, jetzt()) }
                fertig()
            }, enabled = importierbar.isNotEmpty()) { Text("Importieren") }
        },
        dismissButton = { TextButton(onClick = fertig) { Text("Abbrechen") } },
    )
}
