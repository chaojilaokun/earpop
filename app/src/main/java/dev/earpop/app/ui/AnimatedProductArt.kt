package dev.earpop.app.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import dev.earpop.app.R
import dev.earpop.app.ui.model.BudsColor

/**
 * Product hero art: an animated WebP turntable (208 frames, 33 ms, ~6.93 s per full 360° turn)
 * built from the user-provided reference recording; the ~22° the recording does not show is
 * mirrored from the symmetric opposite-side frames (per-object flip, logo/stem text restored).
 * Played with ImageDecoder/AnimatedImageDrawable. On API < 28 it falls back to BudsArtwork.
 */
@Composable
fun ProductArtwork(
    color: BudsColor,
    caseOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val drawable =
            remember(context) {
                runCatching {
                    ImageDecoder
                        .decodeDrawable(ImageDecoder.createSource(context.resources, R.drawable.earbuds_turntable))
                        .also { d ->
                            if (d is AnimatedImageDrawable) d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        }
                }.getOrNull()
            }
        if (drawable != null) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageDrawable(drawable)
                        (drawable as? AnimatedImageDrawable)?.start()
                    }
                },
                modifier = modifier.fillMaxWidth().aspectRatio(ART_ASPECT),
                update = { (it.drawable as? AnimatedImageDrawable)?.start() },
            )
            return
        }
    }
    BudsArtwork(color = color, caseOpen = caseOpen, modifier = modifier)
}

private const val ART_ASPECT = 900f / 390f
