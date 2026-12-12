// The Android half of export: the ZIP saved to Downloads/AR Measure, or handed to the share sheet (email, Drive,
// Messages...).
package com.bpclare.armeasure.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.bpclare.armeasure.data.Item
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.export.ZipExport
import java.io.File

object Exports {
    /** Saves a scan's log ZIP to Downloads/AR Measure/Scan logs; returns where it went. */
    fun saveScanLog(ctx: Context, name: String, write: (java.io.OutputStream) -> Unit): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AR Measure/Scan logs")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Downloads refused the file")
        ctx.contentResolver.openOutputStream(uri)!!.use { write(it) }
        return "Downloads/AR Measure/Scan logs/$name"
    }

    private fun scanBase(item: Item, scan: com.bpclare.armeasure.data.Scan) = "${ZipExport.safe(item.name)}-${ZipExport.safe(scan.name)}"

    /** A scan's two 3D files (GLB as saved, OBJ made from it) written by `write`. */
    private fun scanFiles(store: Store, item: Item, scan: com.bpclare.armeasure.data.Scan, write: (String, String, (java.io.OutputStream) -> Unit) -> Unit) {
        val glb = store.file(item.id, scan.file)
        val base = scanBase(item, scan)
        write("$base.glb", "model/gltf-binary") { out -> glb.inputStream().use { it.copyTo(out) } }
        val mesh = glb.inputStream().buffered().use { com.bpclare.armeasure.scan.MeshFiles.readGlb(it) }
        write("$base.obj", "model/obj") { out -> com.bpclare.armeasure.scan.MeshFiles.writeObj(mesh, out, scan.name) }
        // A model opened from another scanner's file also sends that file as it came (Bryan, Dec 12: the Pika).
        val original = scan.source?.let { store.file(item.id, it) }?.takeIf { it.isFile }
        if (original != null) {
            write("$base-original.${original.extension}", "application/octet-stream") { out -> original.inputStream().use { it.copyTo(out) } }
        }
    }

    /** Saves a scan's OBJ and GLB to Downloads/AR Measure; returns where they went. */
    fun saveScanFiles(ctx: Context, store: Store, item: Item, scan: com.bpclare.armeasure.data.Scan): String {
        scanFiles(store, item, scan) { name, mime, body ->
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AR Measure")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Downloads refused the file")
            ctx.contentResolver.openOutputStream(uri)!!.use { body(it) }
        }
        return "Downloads/AR Measure/${scanBase(item, scan)}.obj and .glb" + if (scan.source != null) ", and the original file" else ""
    }

    /** Writes a scan's OBJ and GLB to the cache and returns the share sheet's intent for both. */
    fun shareScanIntent(ctx: Context, store: Store, item: Item, scan: com.bpclare.armeasure.data.Scan): Intent {
        val uris = ArrayList<android.net.Uri>()
        scanFiles(store, item, scan) { name, _, body ->
            val f = File(ctx.cacheDir, "exports/$name")
            f.parentFile?.mkdirs()
            f.outputStream().use { body(it) }
            uris += FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .putExtra(Intent.EXTRA_SUBJECT, "${item.name}: ${scan.name} (3D scan)")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share ${scan.name}")
    }

    /** Saves the ZIP to Downloads/AR Measure; returns where it went. */
    fun saveToDownloads(ctx: Context, store: Store, item: Item): String {
        val name = ZipExport.fileName(item)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AR Measure")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Downloads refused the file")
        ctx.contentResolver.openOutputStream(uri)!!.use { ZipExport.write(item, store.dir(item.id), it, Prefs.unit(ctx)) }
        return "Downloads/AR Measure/$name"
    }

    /** Writes the ZIP to the cache and returns the share sheet's intent (start it on the main thread). */
    fun shareIntent(ctx: Context, store: Store, item: Item): Intent {
        val f = File(ctx.cacheDir, "exports/${ZipExport.fileName(item)}")
        f.parentFile?.mkdirs()
        f.outputStream().use { ZipExport.write(item, store.dir(item.id), it, Prefs.unit(ctx)) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, item.name)
            .putExtra(Intent.EXTRA_TEXT, ZipExport.summary(item, Prefs.unit(ctx)))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share ${item.name}")
    }
}
