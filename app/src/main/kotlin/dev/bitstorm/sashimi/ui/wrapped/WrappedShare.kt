package dev.bitstorm.sashimi.ui.wrapped

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import java.io.File

/** Shares the summary card as a PNG through a cache-backed FileProvider. */
object WrappedShare {
    private const val PNG_QUALITY = 100

    /** Writes [bitmap] to `cacheDir/wrapped/sashimi-wrapped-<year>.png`, overwriting any earlier one. */
    fun writePng(
        bitmap: Bitmap,
        cacheDir: File,
        year: Int,
    ): File {
        val dir = File(cacheDir, "wrapped").apply { mkdirs() }
        val file = File(dir, "sashimi-wrapped-$year.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        return file
    }

    /** Blocking (file write); call off the main thread. */
    fun share(
        context: Context,
        image: ImageBitmap,
        year: Int,
    ) {
        // The recorded layer is hardware-backed; PNG encoding needs a software copy.
        val soft = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val file = writePng(soft, context.cacheDir, year)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.wrappedshare", file)
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, null)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
