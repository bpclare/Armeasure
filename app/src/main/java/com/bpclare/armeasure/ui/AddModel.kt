// "ADD A 3D FILE" ON AN ITEM (Bryan, Dec 12: open the Creality Pika's files, "Yes, build it now"). The phone's file
// picker opens; the chosen file is copied in, read and thinned on a background thread while a small "Opening" box
// shows, and the new scan opens. A file AR Measure cannot read says why and adds nothing.
package com.bpclare.armeasure.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bpclare.armeasure.Env
import com.bpclare.armeasure.scan.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Starts "Add a 3D file" for the item; call the returned function from its menu. Shows "Opening…" while it works. */
@Composable
fun rememberAddModel(env: Env, itemId: String): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var opening by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = displayName(ctx, uri)
        opening = name
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { addFrom(ctx, env.store, itemId, uri, name) } }
            opening = null
            env.changed()
            r.onSuccess { env.nav.push("scan:$itemId:${it}") }
                .onFailure { Toast.makeText(ctx, "Couldn't open $name: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    opening?.let { OpeningBox(it) }
    return remember(pick) { { pick.launch(arrayOf("*/*")) } }
}

/** Copies the picked file in and adds it as a scan; returns the scan's id. */
fun addFrom(ctx: Context, store: com.bpclare.armeasure.data.Store, itemId: String, uri: Uri, name: String): String {
    val work = File(ctx.cacheDir, "import-${System.nanoTime()}").apply { mkdirs() }
    try {
        val copy = File(work, "picked")
        (ctx.contentResolver.openInputStream(uri) ?: error("the file could not be read")).use { input -> copy.outputStream().use { input.copyTo(it) } }
        return ModelStore.add(store, itemId, copy, name, File(work, "unzip")).id
    } finally {
        work.deleteRecursively()
    }
}

private fun displayName(ctx: Context, uri: Uri): String =
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "3D file"

/** A small box while a file is read: big Pika files can take a little while. Back cannot close it (it ends on its own). */
@Composable
fun OpeningBox(name: String, words: String = "Opening $name…") {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        title = { Text(words) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text("A big model takes a minute: it is thinned to fit the phone. The original file is kept with the item.")
            }
        },
    )
}
