// THE LOOK (Bryan, Nov 29: "Build it as shown"; mockups in docs/design/mockups-2026-11-29). Taken from a tape measure:
// cool neutral screens, tape-blade yellow with black ink for the main action and the readout (the most readable pair
// in sun), green only for "measured", red only for delete. Numbers and titles in a condensed tape-print face (Barlow
// Semi Condensed, "Tape print for numbers"), body text in the phone's own. Light or dark follows the phone; the camera
// stays dark. Field-app sizes: 16sp body, 48dp taps, 56dp for the bottom bar.
package com.bpclare.armeasure.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.R
import com.bpclare.armeasure.geo.LengthUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The AR green: the ring, the lines, the photos' drawing (always on the camera, so one shade). */
val Green = Color(0xFF3DDC84)

/** Tape-blade yellow and its ink: the same in light and dark (it is a material, not a theme). */
val Blade = Color(0xFFF6C324)
val BladeInk = Color(0xFF141414)

/** The tape-print face for numbers and titles. */
val Tape = FontFamily(
    Font(R.font.barlow_semi_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_semi_condensed_bold, FontWeight.Bold),
)

/** The look's own colors beyond Material's: read with [looks]. */
@Immutable
data class Looks(
    val paper: Color,
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val done: Color,
    val nextTint: Color,
    val danger: Color,
)

private val LightLooks = Looks(
    paper = Color(0xFFF2F4F3), surface = Color.White, ink = Color(0xFF15191B), muted = Color(0xFF4B5358),
    line = Color(0xFFD8DDDF), done = Color(0xFF1D7A46), nextTint = Color(0xFFFFF4D1), danger = Color(0xFFB3261E),
)
private val DarkLooks = Looks(
    paper = Color(0xFF111416), surface = Color(0xFF1B1F22), ink = Color(0xFFEEF1F2), muted = Color(0xFFB3BCC1),
    line = Color(0xFF2D3337), done = Color(0xFF4CC38A), nextTint = Color(0xFF2B2611), danger = Color(0xFFFF8A80),
)

val LocalLooks = staticCompositionLocalOf { LightLooks }

/** The look's colors for this screen (light or dark). */
@Composable
fun looks(): Looks = LocalLooks.current

private fun scheme(l: Looks, dark: Boolean) = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    // Neutral throughout: Material's default lavender tones meant nothing here (review, Nov 29).
    primary = l.ink, onPrimary = l.paper,
    secondary = l.ink, onSecondary = l.paper,
    secondaryContainer = l.ink, onSecondaryContainer = l.paper,
    primaryContainer = l.line, onPrimaryContainer = l.ink,
    tertiary = l.done, onTertiary = l.paper,
    background = l.paper, onBackground = l.ink,
    surface = l.surface, onSurface = l.ink,
    surfaceVariant = l.line, onSurfaceVariant = l.muted,
    surfaceTint = l.surface,
    surfaceBright = l.surface, surfaceDim = l.paper,
    surfaceContainerLowest = l.surface, surfaceContainerLow = l.surface, surfaceContainer = l.surface,
    surfaceContainerHigh = l.surface, surfaceContainerHighest = l.surface,
    outline = l.muted, outlineVariant = l.line,
    error = l.danger, onError = l.paper,
    inverseSurface = l.ink, inverseOnSurface = l.paper, inversePrimary = Blade,
)

private val Type = Typography().let { t ->
    t.copy(
        bodyLarge = t.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
        labelLarge = t.labelLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontFamily = Tape, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 28.sp),
    )
}

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val l = if (dark) DarkLooks else LightLooks
    CompositionLocalProvider(LocalLooks provides l) {
        MaterialTheme(colorScheme = scheme(l, dark), typography = Type, content = content)
    }
}

/** Screens keep a readable width on the Fold opened up or a tablet: centered, at most 720 dp wide. */
@Composable
fun Centered(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 720.dp).fillMaxSize(), content = content)
    }
}

object Prefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    fun unit(ctx: Context) = runCatching { LengthUnit.valueOf(p(ctx).getString("unit", "IN")!!) }.getOrDefault(LengthUnit.IN)
    fun setUnit(ctx: Context, u: LengthUnit) = p(ctx).edit().putString("unit", u.name).apply()
    /** Save a log of each scan to Downloads (Bryan, Nov 29; on to start, while scanning is being tuned). */
    fun scanLogs(ctx: Context) = p(ctx).getBoolean("scanLogs", true)
    fun setScanLogs(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean("scanLogs", on).apply()
    /** How sure the depth must be for the scan to use it (Bryan, Nov 29: "A setting I can change"); Normal to start. */
    fun depthSureness(ctx: Context) = runCatching { com.bpclare.armeasure.scan.DepthSureness.valueOf(p(ctx).getString("depthSureness", "NORMAL")!!) }
        .getOrDefault(com.bpclare.armeasure.scan.DepthSureness.NORMAL)
    fun setDepthSureness(ctx: Context, s: com.bpclare.armeasure.scan.DepthSureness) = p(ctx).edit().putString("depthSureness", s.name).apply()
}

/** A picture decoded no bigger than it needs to be (its longest side about maxPx). */
fun decodeSampled(file: File, maxPx: Int): Bitmap? {
    if (!file.isFile) return null
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, o)
    var s = 1
    while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })
}

/** A photo from the system camera made upright (its EXIF turn applied) and at most 2560 px a side, saved over itself. */
fun normalizePhoto(file: File) {
    val turn = when (runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    val src = decodeSampled(file, 2560) ?: return
    val k = minOf(1f, 2560f / maxOf(src.width, src.height))
    val m = Matrix().apply { postScale(k, k); postRotate(turn) }
    val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
}

/** A photo, loaded off the main thread. description: what a screen reader says (photos are named for what they show). */
@Composable
fun Thumb(
    file: File?,
    modifier: Modifier = Modifier,
    maxPx: Int = 400,
    crop: Boolean = true,
    description: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val bmp by produceState<ImageBitmap?>(null, file?.path, file?.lastModified()) {
        value = file?.let { f -> withContext(Dispatchers.IO) { runCatching { decodeSampled(f, maxPx)?.asImageBitmap() }.getOrNull() } }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(looks().line)
            .let { if (description != null) it.semantics { contentDescription = description } else it }
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit) }
    }
}
