// Parts of the scan screen kept apart so that screen does not grow (global rules: no file grows): the size and units
// words for a model opened from another scanner's file (Bryan, Dec 12: the Pika), the units box, and renaming.
package com.bpclare.armeasure.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.scan.FileUnits
import com.bpclare.armeasure.scan.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Size 11¾ × 1½ × 1 in, with the file read in millimeters." Plus how fine the kept detail is, when it was thinned. */
fun fileWords(size: DoubleArray, units: FileUnits, detailMeters: Double?, unit: com.bpclare.armeasure.geo.LengthUnit): String {
    val dims = when (unit) {
        com.bpclare.armeasure.geo.LengthUnit.IN -> size.joinToString(" × ") { com.bpclare.armeasure.geo.fmtIn(it * com.bpclare.armeasure.geo.M_TO_IN) } + " in"
        com.bpclare.armeasure.geo.LengthUnit.CM -> size.joinToString(" × ") { com.bpclare.armeasure.geo.fmtCm(it) } + " cm"
    }
    val thinned = detailMeters?.let {
        val mm = it * 1000
        " Thinned to fit the phone: detail to about ${if (mm < 10) String.format(java.util.Locale.US, "%.1f", mm) else mm.toInt().toString()} mm."
    } ?: ""
    return "Size $dims, with the file read in ${units.label.lowercase()}. If that is not the real size, ⋯ then The file's units.$thinned"
}

/** Which units the file was saved in. Changing them reads the file again and rescales what was measured on it. */
@Composable
fun UnitsDialog(now: FileUnits, onClose: () -> Unit, onPick: (FileUnits) -> Unit) {
    var pick by remember { mutableStateOf(now) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("The file's units") },
        text = {
            Column {
                Text("A 3D file does not say its units. Scanners like the Pika save millimeters.", Modifier.padding(bottom = 8.dp))
                FileUnits.entries.forEach { u ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { pick = u },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = pick == u, onClick = { pick = u })
                        Text(u.label, fontSize = 16.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (pick == now) onClose() else onPick(pick) }) { Text("Use these") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** The units box and its work: reading the file again in the chosen units, with "Reading it again" while it runs. */
@Composable
fun FileUnitsBox(env: com.bpclare.armeasure.Env, itemId: String, scanId: String, name: String, units: FileUnits?, open: Boolean, onClose: () -> Unit, onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var rereading by remember { mutableStateOf<FileUnits?>(null) }
    // Back closes the box first (on the phone the box's own window does this; here it holds for every path).
    androidx.activity.compose.BackHandler(enabled = open) { onClose() }
    if (open && units != null) {
        UnitsDialog(units, onClose = onClose) { u ->
            onClose()
            rereading = u
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching { ModelStore.setUnits(env.store, itemId, scanId, u, java.io.File(ctx.cacheDir, "units-${System.nanoTime()}")) }
                }
                rereading = null
                onDone()
                env.changed()
                r.onFailure { android.widget.Toast.makeText(ctx, "Couldn't read it again: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
            }
        }
    }
    rereading?.let { OpeningBox(name, "Reading it again in ${it.label.lowercase()}…") }
}

/** Renames a scan; Save with a blank name changes nothing. */
@Composable
fun RenameScanDialog(now: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(now) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Rename scan") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                if (name.isNotBlank()) onSave(name.trim())
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
