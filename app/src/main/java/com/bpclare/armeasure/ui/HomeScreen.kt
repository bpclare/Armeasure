package com.bpclare.armeasure.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.BuildConfig
import com.bpclare.armeasure.Env
import com.bpclare.armeasure.data.Checklists
import com.bpclare.armeasure.data.Item
import com.bpclare.armeasure.update.Release
import com.bpclare.armeasure.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** "Build 3 · 1a2b3c4": what is installed, shown on Home and in Settings. */
val buildLabel get() = "Build ${BuildConfig.VERSION_CODE} · ${BuildConfig.COMMIT}"

/** The update check and install, kept across screens (MainActivity holds it). */
class UpdateModel(private val app: Context) {
    var release by mutableStateOf<Release?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun check(manual: Boolean = false) {
        if (Build.FINGERPRINT == "robolectric") return
        scope.launch {
            if (manual) status = "Checking for updates…"
            val r = withContext(Dispatchers.IO) { runCatching { Updater.fetchLatest(BuildConfig.UPDATE_REPO) }.getOrNull() }
            release = r?.takeIf { Updater.isNewer(it, BuildConfig.VERSION_CODE) }
            if (manual) status = if (release == null) "You have the latest (build ${BuildConfig.VERSION_CODE})." else null
        }
    }

    fun install(ctx: Context) {
        val r = release ?: return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            status = "Allow installs from AR Measure, come back, and tap INSTALL again."
            return
        }
        scope.launch {
            status = "Downloading…"
            val f = withContext(Dispatchers.IO) {
                runCatching {
                    Updater.download(r.apkUrl, File(app.cacheDir, "updates/ar-measure.apk")) { p -> scope.launch { status = "Downloading… $p%" } }
                }.getOrNull()
            }
            if (f == null) {
                status = "The download failed. Try again."
                return@launch
            }
            status = null
            Updater.install(ctx, f)
        }
    }
}

@Composable
fun HomeScreen(env: Env) {
    val ctx = LocalContext.current
    val items = remember(env.version) { env.store.list() }
    val updates = env.updates
    val l = looks()

    Scaffold(
        containerColor = l.paper,
        topBar = {
            TopBar(
                "AR Measure",
                menu = listOf(
                    MenuEntry("Settings") { env.nav.push("settings") },
                    MenuEntry("Trash") { env.nav.push("trash") },
                    MenuEntry("Help") { env.nav.push("help") },
                    MenuEntry("Check for updates") { updates.check(manual = true) },
                ),
                footer = buildLabel,
            )
        },
        bottomBar = { BottomBar { MainButton("New item", Modifier.weight(1f)) { env.nav.push("new") } } },
    ) { pad ->
        Centered {
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                updates.release?.let { r ->
                    item {
                        ListCard(rows = listOf {
                            ListRow(null) {
                                Column(Modifier.weight(1f)) {
                                    Text("Update ready: ${r.title}", fontWeight = FontWeight.Bold)
                                    Muted(updates.status ?: "You have build ${BuildConfig.VERSION_CODE}.")
                                }
                                SecondButton("Install") { updates.install(ctx) }
                            }
                        })
                    }
                }
                if (updates.release == null && updates.status != null) item { Muted(updates.status!!) }
                if (items.isEmpty()) item { Muted("Nothing measured yet. Tap New item to start.", Modifier.padding(4.dp)) }
                else item { ListCard(rows = items.map { item -> { ItemRow(env, item) { env.nav.push("item:${item.id}") } } }) }
            }
        }
    }
}

@Composable
private fun ItemRow(env: Env, item: Item, onClick: () -> Unit) {
    val l = looks()
    val photo = item.live.firstNotNullOfOrNull { it.photo } ?: item.photos.firstOrNull()
    val checklist = env.checklists.get(item.template)
    val photos = item.photos.size + item.live.count { it.photo != null }
    ListRow(onClick) {
        if (photo != null) Thumb(env.store.file(item.id, photo), Modifier.size(56.dp))
        else Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(l.line), contentAlignment = Alignment.Center) {
            Text("↔", color = l.muted, fontSize = 22.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(item.name, fontWeight = FontWeight.Medium, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val photoWords = when (photos) { 0 -> ""; 1 -> " · 1 photo"; else -> " · $photos photos" }
            if (checklist != null && checklist.steps.isNotEmpty()) {
                val done = checklist.steps.count { Checklists.measured(item, it) != null }
                Text("$done of ${checklist.steps.size} measured$photoWords", color = l.muted, fontSize = 14.sp, maxLines = 1)
                Progress(done.toFloat() / checklist.steps.size, modifier = Modifier.padding(top = 6.dp))
            } else {
                Text(
                    (if (item.live.isEmpty()) "Free measuring · none yet" else "${item.live.size} measured") + photoWords,
                    color = l.muted, fontSize = 14.sp, maxLines = 1,
                )
            }
            Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.updatedAt)), color = l.muted, fontSize = 13.sp)
        }
    }
}
