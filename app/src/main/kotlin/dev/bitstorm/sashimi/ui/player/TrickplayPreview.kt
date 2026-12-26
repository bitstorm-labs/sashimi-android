package dev.bitstorm.sashimi.ui.player

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.size.Size
import coil3.toBitmap
import dev.bitstorm.sashimi.core.model.TrickplayInfo
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.trickplay.TileRect
import dev.bitstorm.sashimi.core.trickplay.TrickplayFrame
import dev.bitstorm.sashimi.core.trickplay.TrickplayMath
import dev.bitstorm.sashimi.core.trickplay.TrickplayTrack

private val ThumbWidth = 160.dp

/** Slider thumb half-width: Material3's track starts/ends this far in from the edges. */
private val TrackInset = 10.dp

/**
 * Scrub thumbnail (Jellyfin trickplay) shown above the scrubber while the user
 * drags it, centred over the scrub position and clamped to the bar. Draws
 * nothing when [track] is null, the duration is unknown, or the sheet has not
 * loaded yet -- an empty frame reads as a broken thumbnail.
 *
 * Jellyfin's sheets load through Coil with the client's `Authorization` header (the
 * trickplay endpoint requires auth; the artwork endpoints do not). [client] is
 * the item's own server, which is not the active one for a title opened from
 * another server.
 */
@Composable
fun TrickplayPreview(
    client: MediaServerClient,
    track: TrickplayTrack?,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    if (track == null || durationMs <= 0) return
    val info = track.info
    val frame = TrickplayMath.frameAt(info, positionMs)
    val sheet = rememberTrickplaySheet(client, track, frame.sheetIndex) ?: return

    BoxWithConstraints(modifier) {
        val thumbHeight = ThumbWidth * info.height.toFloat() / info.width.toFloat()
        val fraction = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val knobX = TrackInset + (maxWidth - TrackInset * 2) * fraction
        val x = (knobX - ThumbWidth / 2).coerceIn(0.dp, (maxWidth - ThumbWidth).coerceAtLeast(0.dp))
        Box(
            Modifier
                .offset(x = x)
                .size(ThumbWidth, thumbHeight)
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
        ) {
            TrickplayCell(sheet, frame.cellOn(sheet, info), Modifier.size(ThumbWidth, thumbHeight))
        }
    }
}

/** On a sheet of one the picture is all there is, a little larger or smaller than it was said to be. */
internal fun TrickplayFrame.cellOn(
    sheet: ImageBitmap,
    info: TrickplayInfo,
): TileRect = if (info.isSinglePicture) TileRect(0, 0, sheet.width, sheet.height) else cell

private val TrickplayInfo.isSinglePicture get() = tileWidth == 1 && tileHeight == 1

/** One thumbnail out of its [sheet]. */
@Composable
internal fun TrickplayCell(
    sheet: ImageBitmap,
    cell: TileRect,
    modifier: Modifier,
) {
    // A sheet smaller than the cell (e.g. a short final sheet) has no
    // frame here; draw nothing rather than a garbage crop.
    if (cell.x + cell.width > sheet.width || cell.y + cell.height > sheet.height) return
    Canvas(modifier) {
        drawImage(
            image = sheet,
            srcOffset = IntOffset(cell.x, cell.y),
            srcSize = IntSize(cell.width, cell.height),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
    }
}

/** Loads one tile sheet at full size; null until it arrives or if it fails. */
@Composable
internal fun rememberTrickplaySheet(
    client: MediaServerClient,
    track: TrickplayTrack,
    sheetIndex: Int,
): ImageBitmap? {
    val context = LocalContext.current
    val key = Triple(track.itemId, track.info.width, sheetIndex)
    var loaded by remember(track) { mutableStateOf<Pair<Triple<String, Int, Int>, ImageBitmap>?>(null) }
    LaunchedEffect(key) {
        val request = trickplayRequest(context, client, track, sheetIndex) ?: return@LaunchedEffect
        val bitmap =
            context.imageLoader
                .execute(request)
                .image
                ?.toBitmap()
        if (bitmap != null) loaded = key to bitmap.asImageBitmap()
    }
    // Only the sheet for THIS position: a neighbouring sheet's cell is the wrong frame. Where each
    // sheet is one picture, the last one stays until the next is there, or there'd be none while the thumb moves.
    return loaded?.takeIf { it.first == key || track.info.isSinglePicture }?.second
}

/** For sheet [sheetIndex] from whatever kind of server [client] is; null when it can't be asked. */
internal fun trickplayRequest(
    context: Context,
    client: MediaServerClient,
    track: TrickplayTrack,
    sheetIndex: Int,
): ImageRequest? {
    client.trickplayTileURL(track.mediaSourceId, sheetIndex)?.let { return trickplaySheetRequest(context, it, authorization = null) }
    val connection = client.connection() ?: return null
    val url = connection.trickplayTileURL(track.itemId, track.info.width, sheetIndex, track.mediaSourceId)
    return trickplaySheetRequest(context, url, connection.authorization)
}

/**
 * One trickplay tile sheet, fetched with the server's `Authorization` header (the
 * trickplay endpoint requires auth; the artwork endpoints do not).
 */
internal fun trickplaySheetRequest(
    context: Context,
    url: String,
    authorization: String?,
): ImageRequest =
    ImageRequest
        .Builder(context)
        .data(url)
        .apply {
            authorization?.let { httpHeaders(NetworkHeaders.Builder().set(JellyfinClient.AUTHORIZATION_HEADER, it).build()) }
        }
        // Crop maths is in the sheet's own pixels, so it must not be downsampled.
        .size(Size.ORIGINAL)
        // A 10x10 sheet of 320px thumbnails is 3200x1800: RGB_565 halves
        // that (JPEG has no alpha), and it stays out of the memory cache
        // so it cannot evict the poster art. The disk cache still makes
        // re-visiting a sheet cheap.
        .allowHardware(false)
        .bitmapConfig(Bitmap.Config.RGB_565)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .build()
