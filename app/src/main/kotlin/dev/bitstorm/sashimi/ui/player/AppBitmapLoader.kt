package dev.bitstorm.sashimi.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSourceBitmapLoader
import coil3.imageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture

/** The media session's pictures through the app's own image loader. */
@OptIn(UnstableApi::class)
internal class AppBitmapLoader(
    private val context: Context,
) : BitmapLoader {
    private val files = DataSourceBitmapLoader.Builder(context).build()

    override fun supportsMimeType(mimeType: String): Boolean = Util.isBitmapFactorySupportedMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = files.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val picture = SettableFuture.create<Bitmap>()
        val request =
            ImageRequest
                .Builder(context)
                .data(uri.toString())
                // Goes to the system, in another process.
                .allowHardware(false)
                .listener(
                    onCancel = { picture.cancel(false) },
                    onError = { _: ImageRequest, result: ErrorResult -> picture.setException(result.throwable) },
                    onSuccess = { _: ImageRequest, result: SuccessResult -> picture.set(result.image.toBitmap()) },
                ).build()
        context.imageLoader.enqueue(request)
        return picture
    }
}
