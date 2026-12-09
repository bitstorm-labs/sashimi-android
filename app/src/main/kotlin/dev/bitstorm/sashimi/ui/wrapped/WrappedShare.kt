package dev.bitstorm.sashimi.ui.wrapped

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import java.io.File

/** Shares the summary card as a PNG through a cache-backed FileProvider. */
object WrappedShare {
    private const val PNG_QUALITY = 100

    /** Writes [bitmap] to `cacheDir/wrapped/sashimi-wrapped-<year>.png`, replacing any earlier share image. */
    fun writePng(
        bitmap: Bitmap,
        cacheDir: File,
        year: Int,
    ): File {
        val dir = File(cacheDir, "wrapped").apply { mkdirs() }
        dir.listFiles { f -> f.name.startsWith("sashimi-wrapped-") && f.name.endsWith(".png") }?.forEach { it.delete() }
        val file = File(dir, "sashimi-wrapped-$year.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        return file
    }

    /** Writes the PNG and returns its content Uri. Blocking: call on an IO dispatcher. */
    fun prepare(
        context: Context,
        image: ImageBitmap,
        year: Int,
    ): Uri {
        // The recorded layer is hardware-backed; PNG encoding needs a software copy.
        val soft = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val file = writePng(soft, context.cacheDir, year)
        return FileProvider.getUriForFile(context, "${context.packageName}.wrappedshare", file)
    }

    /** Opens the system chooser for [uri]. Call on the main thread. */
    fun launch(
        context: Context,
        uri: Uri,
    ) {
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        val chooser = Intent.createChooser(send, null)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /** Prepare then launch, in one call (tests and simple callers). */
    fun share(
        context: Context,
        image: ImageBitmap,
        year: Int,
    ) = launch(context, prepare(context, image, year))

    /** Logs (no titles or URLs) and tells the user; the caller has already let cancellation through. */
    fun failed(
        context: Context,
        error: Throwable,
    ) {
        Log.w("WrappedShare", "share failed: ${error.javaClass.simpleName}")
        Toast.makeText(context, "Couldn't share your year", Toast.LENGTH_SHORT).show()
    }
}
