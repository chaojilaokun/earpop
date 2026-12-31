package dev.earpop.app.ui

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Renders the user-selected card background (static image or animated GIF/WebP) from a persisted
 * content URI, CENTER_CROP. ImageDecoder handles animation on API 28+; older devices get a static
 * first frame via BitmapFactory.
 */
@Composable
fun CustomCardBackground(
    uri: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val drawable =
        remember(uri) {
            runCatching {
                val parsed = Uri.parse(uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder
                        .decodeDrawable(ImageDecoder.createSource(context.contentResolver, parsed))
                        .also { d ->
                            if (d is AnimatedImageDrawable) d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        }
                } else {
                    context.contentResolver.openInputStream(parsed)?.use { input ->
                        BitmapFactory.decodeStream(input)?.let { BitmapDrawable(context.resources, it) }
                    }
                }
            }.getOrNull()
        }
    if (drawable != null) {
        AndroidView(
            factory = { ctx ->
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageDrawable(drawable)
                    startIfAnimated(drawable)
                }
            },
            modifier = modifier,
            update = { startIfAnimated(it.drawable) },
        )
    }
}

private fun startIfAnimated(drawable: Drawable?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        (drawable as? AnimatedImageDrawable)?.start()
    }
}
