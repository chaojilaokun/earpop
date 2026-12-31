package dev.earpop.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.earpop.app.generic.GenericHeadphone
import dev.earpop.app.generic.HeadphoneType
import dev.earpop.app.settings.CardAppearance
import dev.earpop.app.settings.CardStyle

/** Static product image for a generic headphone form factor (in-ear / over-ear / clip-on). */
@Composable
fun HeadphoneTypeImage(
    type: HeadphoneType,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(type.drawable),
        contentDescription = type.label,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

/**
 * Simple popup card for non-FreeBuds Bluetooth headphones: name, static form-factor artwork and
 * battery only (no controls). Uses the same card surface options (solid / frosted / glass / custom
 * background image) as the main popup card.
 */
@Composable
fun GenericPopupCard(
    device: GenericHeadphone,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    appearance: CardAppearance = CardAppearance(),
) {
    val shape = RoundedCornerShape(30.dp)
    val backgroundUri = appearance.backgroundUri
    val surfaceColor =
        when {
            backgroundUri != null -> Color.Transparent
            appearance.style == CardStyle.FROSTED -> Color(0xFF2E2E31).copy(alpha = 0.92f)
            appearance.style == CardStyle.GLASS -> Color(0xFF2A2A2E).copy(alpha = 0.64f)
            else -> CARD_BG_GENERIC
        }
    val border =
        if (backgroundUri != null || appearance.style == CardStyle.GLASS) {
            BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
        } else {
            null
        }
    Surface(
        shape = shape,
        color = surfaceColor,
        contentColor = CARD_ON_GENERIC,
        tonalElevation = 0.dp,
        shadowElevation = 14.dp,
        border = border,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (backgroundUri != null) {
                Box(modifier = Modifier.matchParentSize().background(CARD_BG_GENERIC)) {
                    CustomCardBackground(backgroundUri, Modifier.matchParentSize())
                    Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.36f)))
                }
            } else if (appearance.style == CardStyle.GLASS) {
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.03f)),
                                ),
                            ),
                )
            } else if (appearance.style == CardStyle.FROSTED) {
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.07f), Color.Transparent, Color.Black.copy(alpha = 0.05f)),
                                ),
                            ),
                )
            }
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier =
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (device.connected) Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline),
                        )
                        Text(
                            text = if (device.connected) "已连接" else "未连接",
                            style = MaterialTheme.typography.labelMedium,
                            color = CARD_MUTED_GENERIC,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier =
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                                .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "✕", style = MaterialTheme.typography.labelMedium, color = CARD_MUTED_GENERIC)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    HeadphoneTypeImage(type = device.type, modifier = Modifier.fillMaxSize())
                }

                Spacer(Modifier.height(6.dp))
                val battery = device.battery?.coerceIn(0, 100)
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { (battery ?: 0) / 100f },
                            modifier = Modifier.size(84.dp),
                            strokeWidth = 6.dp,
                            color =
                                when {
                                    battery == null -> MaterialTheme.colorScheme.outlineVariant
                                    battery < 10 -> Color(0xFFE53935)
                                    battery < 20 -> Color(0xFFF59E0B)
                                    else -> MaterialTheme.colorScheme.primary
                                },
                            trackColor = Color(0xFF4A4A4E),
                        )
                        Text(
                            text = if (battery == null) "—" else "$battery%",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(text = "耳机电量", style = MaterialTheme.typography.labelMedium, color = CARD_MUTED_GENERIC)
                    if (battery == null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "设备未上报电量",
                            style = MaterialTheme.typography.labelSmall,
                            color = CARD_MUTED_GENERIC,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "${device.type.label} · 仅显示电量",
                    style = MaterialTheme.typography.labelSmall,
                    color = CARD_MUTED_GENERIC,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private val CARD_BG_GENERIC = Color(0xFF363636)
private val CARD_ON_GENERIC = Color(0xFFF0F0F4)
private val CARD_MUTED_GENERIC = Color(0xFFBDBDC6)
