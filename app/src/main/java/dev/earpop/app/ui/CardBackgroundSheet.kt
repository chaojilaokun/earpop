package dev.earpop.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.earpop.app.service.PopupPresenter
import dev.earpop.app.settings.CardAppearanceStore
import dev.earpop.app.settings.CardStyle

/**
 * Bottom-sheet opened from the dock button on the device page: chooses the popup-card surface
 * texture (solid / frosted / transparent glass) or a user-picked background image or animated
 * image (GIF / WebP) from the system picker. Persisted in [CardAppearanceStore].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardBackgroundSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val appearance by CardAppearanceStore.state.collectAsState()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                CardAppearanceStore.setBackgroundUri(uri.toString())
                // Immediately demonstrate the freshly picked background on the popup card.
                PopupPresenter.show(context)
            }
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
        ) {
            Text("卡片背景", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                text = "选择弹窗卡片的质感；也可以用自己的图片或动图（GIF / WebP）作为卡片背景。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            Spacer(Modifier.height(18.dp))
            Text("质感", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardStyle.entries.forEach { style ->
                    val selected = appearance.style == style
                    if (selected) {
                        Button(onClick = { CardAppearanceStore.setStyle(style) }, modifier = Modifier.weight(1f)) {
                            Text(style.label)
                        }
                    } else {
                        OutlinedButton(onClick = { CardAppearanceStore.setStyle(style) }, modifier = Modifier.weight(1f)) {
                            Text(style.label)
                        }
                    }
                }
            }
            Text(
                text = CardStyle.entries.firstOrNull { it == appearance.style }?.description ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = "卡片之外的页面保持原样，不做模糊或压暗；只有卡片本身使用所选质感。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = { PopupPresenter.show(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("演示弹窗效果")
            }

            Spacer(Modifier.height(20.dp))
            Text("自定义动画 / 图片", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            appearance.backgroundUri?.let { uri ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .padding(bottom = 10.dp)
                            .background(Color(0xFF363636), RoundedCornerShape(18.dp)),
                ) {
                    CustomCardBackground(uri, Modifier.fillMaxSize())
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.36f)))
                    Text(
                        text = "已设置自定义背景（显示在弹窗卡片上）",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFEDEDF2),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledToneButton(
                    label = "选择图片 / 动图",
                    onClick = { picker.launch(arrayOf("image/*")) },
                    modifier = Modifier.weight(1f),
                )
                if (appearance.backgroundUri != null) {
                    OutlinedButton(
                        onClick = { CardAppearanceStore.setBackgroundUri(null) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("恢复默认")
                    }
                }
            }
            Text(
                text = "支持静态图片与 GIF / WebP 动图（循环播放）；自定义图片优先于「质感」，并叠加暗色蒙版保证文字可读。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun FilledToneButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(onClick = onClick, modifier = modifier) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
