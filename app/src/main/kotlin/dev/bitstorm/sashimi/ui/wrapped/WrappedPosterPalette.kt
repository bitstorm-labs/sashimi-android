package dev.bitstorm.sashimi.ui.wrapped

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import dev.bitstorm.sashimi.core.wrapped.WrappedPosterColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Card colours from a poster: dark muted swatch first, then dominant, then muted, through
 * [WrappedPosterColors.fromSwatch]. Null when the poster can't load or yields no swatch, and
 * the card keeps its fixed palette: decoration only, so a failure has nothing to show.
 */
suspend fun loadPosterColors(
    context: Context,
    url: String,
): WrappedCardColors? =
    try {
        val request =
            ImageRequest
                .Builder(context)
                .data(url)
                .allowHardware(false) // Palette reads the pixels
                .build()
        val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap
        bitmap?.let {
            withContext(Dispatchers.Default) {
                val palette = Palette.from(it).generate()
                (palette.darkMutedSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch)?.let { swatch ->
                    val argb = WrappedPosterColors.fromSwatch(swatch.rgb)
                    WrappedCardColors(Color(argb.background), Color(argb.text), Color(argb.secondary))
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
