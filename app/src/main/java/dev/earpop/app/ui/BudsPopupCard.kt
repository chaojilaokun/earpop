package dev.earpop.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.earpop.app.settings.CardAppearance
import dev.earpop.app.settings.CardStyle
import dev.earpop.app.ui.model.BatteryUi
import dev.earpop.app.ui.model.BudsCardUi
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.TransparencySubMode
import kotlinx.coroutines.launch

/**
 * Bottom popup card: status, self-drawn product art, three battery rings, three-way noise
 * control, quick actions and the "open panel" hint. Drag down (with live offset) or the × chip
 * dismisses; swipe up or tap opens the panel. Stay visible until dismissed or disconnected.
 * Host decides how it is shown (system overlay or notification fallback).
 */
@Composable
fun BudsPopupCard(
    state: BudsCardUi,
    onNoiseModeClick: (NoiseMode) -> Unit,
    onLowLatencyToggle: (Boolean) -> Unit,
    onTakeOver: () -> Unit,
    onOpenPanel: () -> Unit,
    onDismiss: () -> Unit,
    onNoiseLevelClick: (NoiseLevel) -> Unit = {},
    onClose: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
    appearance: CardAppearance = CardAppearance(),
) {
    val scope = rememberCoroutineScope()
    val dragOffset = remember { Animatable(0f) }
    val dismissPx = with(LocalDensity.current) { 120.dp.toPx() }
    val openPx = with(LocalDensity.current) { 90.dp.toPx() }
    var contentShown by remember { mutableStateOf(false) }
    var showLevelPopup by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { contentShown = true }

    val shape = RoundedCornerShape(30.dp)
    val backgroundUri = appearance.backgroundUri
    val surfaceColor =
        when {
            backgroundUri != null -> Color.Transparent
            appearance.style == CardStyle.FROSTED -> Color(0xFF2E2E31).copy(alpha = 0.92f)
            appearance.style == CardStyle.GLASS -> Color(0xFF2A2A2E).copy(alpha = 0.64f)
            else -> CARD_BG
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
        contentColor = CARD_ON,
        tonalElevation = 0.dp,
        shadowElevation = 14.dp,
        border = border,
        modifier =
            modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = dragOffset.value
                    val fraction = (dragOffset.value / (dismissPx * 4f)).coerceIn(0f, 0.45f)
                    alpha = 1f - fraction
                }.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { scope.launch { dragOffset.stop() } },
                        onDragEnd = {
                            val total = dragOffset.value
                            scope.launch {
                                when {
                                    total >= dismissPx -> {
                                        onDismiss()
                                        dragOffset.snapTo(0f)
                                    }
                                    total <= -openPx -> {
                                        onOpenPanel()
                                        dragOffset.snapTo(0f)
                                    }
                                    else -> dragOffset.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 520f))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
                        },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            scope.launch {
                                dragOffset.snapTo((dragOffset.value + amount).coerceIn(-openPx * 1.6f, dismissPx * 3f))
                            }
                        },
                    )
                }.clickable { onOpenPanel() },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (backgroundUri != null) {
                Box(modifier = Modifier.matchParentSize().background(CARD_BG)) {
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
                                    listOf(
                                        Color.White.copy(alpha = 0.07f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.05f),
                                    ),
                                ),
                            ),
                )
            }
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                AnimatedVisibility(
                    visible = state.controlledByOther,
                    enter = fadeIn(tween(200)) + slideInVertically { -it / 2 },
                    exit = fadeOut(tween(150)),
                ) {
                    ControlledBanner(onTakeOver = onTakeOver)
                }
                if (state.controlledByOther) Spacer(Modifier.height(10.dp))

                // Title row: model name, connection state with dot, and the close chip.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = state.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    ConnectionStatus(state.connection)
                    Spacer(Modifier.width(6.dp))
                    CloseChip(onClose)
                }

                Spacer(Modifier.height(10.dp))

                // Self-drawn buds + case, appearing with a small pop after the card slides in.
                AnimatedVisibility(
                    visible = contentShown,
                    enter =
                        fadeIn(tween(240, delayMillis = 60)) +
                            scaleIn(
                                initialScale = 0.9f,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = 320f),
                            ),
                ) {
                    val artPlate = backgroundUri != null || appearance.style != CardStyle.SOLID
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (artPlate) {
                                        Modifier
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(Color(0xFF363636))
                                            .padding(horizontal = 6.dp, vertical = 6.dp)
                                    } else {
                                        Modifier
                                    },
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ProductArtwork(color = state.color, caseOpen = state.caseOpen)
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    BatteryItem("左耳", state.left)
                    BatteryItem("右耳", state.right)
                    BatteryItem("充电盒", state.case)
                }

                Spacer(Modifier.height(16.dp))

                NoiseSegmented(
                    current = state.noise.mode,
                    busy = state.busy,
                    onSelect = onNoiseModeClick,
                    onLongPress = { showLevelPopup = true },
                )
                val subLabel =
                    when {
                        state.cancellationLevel != null ->
                            "降噪档位：${state.cancellationLevel!!.label()}（长按「降噪」切换）"
                        state.transparencySubMode != null ->
                            if (state.transparencySubMode == TransparencySubMode.VOICE) "透传：人声增强" else "透传：标准"
                        else -> null
                    }
                AnimatedContent(
                    targetState = subLabel,
                    transitionSpec = {
                        (fadeIn(tween(220)) + slideInVertically { it / 2 }) togetherWith
                            (fadeOut(tween(150)) + slideOutVertically { -it / 2 })
                    },
                    label = "noiseSub",
                ) { target ->
                    if (target != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = target,
                            style = MaterialTheme.typography.labelSmall,
                            color = CARD_MUTED,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                QuickActions(
                    state = state,
                    onLowLatencyToggle = onLowLatencyToggle,
                )

                state.message?.let { message ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFF8A80),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "点击查看控制面板",
                    style = MaterialTheme.typography.labelSmall,
                    color = CARD_MUTED,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
            }

            // Small popup listing the cancellation levels; opened by long-pressing "降噪".
            AnimatedVisibility(
                visible = showLevelPopup,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140)),
                modifier = Modifier.matchParentSize(),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { showLevelPopup = false },
                )
            }
            AnimatedVisibility(
                visible = showLevelPopup,
                enter =
                    fadeIn(tween(160, delayMillis = 30)) +
                        scaleIn(
                            initialScale = 0.88f,
                            animationSpec = spring(dampingRatio = 0.66f, stiffness = 420f),
                        ),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.94f, animationSpec = tween(120)),
                modifier = Modifier.align(Alignment.Center),
            ) {
                NoiseLevelPopup(
                    current = state.cancellationLevel,
                    busy = state.busy,
                    onPick = { level ->
                        onNoiseLevelClick(level)
                        showLevelPopup = false
                    },
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun CloseChip(onClose: () -> Unit) {
    Box(
        modifier =
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f))
                .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "✕",
            style = MaterialTheme.typography.labelMedium,
            color = CARD_MUTED,
        )
    }
}

@Composable
private fun ControlledBanner(onTakeOver: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.tertiaryContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "被其他设备控制",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.weight(1f),
        )
        Surface(
            onClick = onTakeOver,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.tertiary,
            contentColor = MaterialTheme.colorScheme.onTertiary,
        ) {
            Text(
                text = "接管",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ConnectionStatus(connection: BudsConnection) {
    val targetDot =
        when (connection) {
            BudsConnection.CONNECTED -> Color(0xFF4CAF50)
            BudsConnection.CONNECTING -> Color(0xFFF59E0B)
            BudsConnection.DISCONNECTED -> MaterialTheme.colorScheme.outline
        }
    val dot by animateColorAsState(targetValue = targetDot, animationSpec = tween(350), label = "statusDot")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dot))
        AnimatedContent(
            targetState = connection,
            transitionSpec = {
                (fadeIn(tween(200)) + slideInVertically { it / 2 }) togetherWith
                    (fadeOut(tween(150)) + slideOutVertically { -it / 2 })
            },
            label = "statusText",
        ) { target ->
            Text(
                text = target.label,
                style = MaterialTheme.typography.labelMedium,
                color = CARD_MUTED,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BatteryItem(
    label: String,
    battery: BatteryUi,
    modifier: Modifier = Modifier,
) {
    val percent = battery.percent
    val targetRingColor =
        when {
            percent == null -> MaterialTheme.colorScheme.outlineVariant
            percent < 10 -> Color(0xFFE53935)
            percent < 20 -> Color(0xFFF59E0B)
            else -> MaterialTheme.colorScheme.primary
        }
    val ringColor by animateColorAsState(targetValue = targetRingColor, animationSpec = tween(400), label = "batteryColor")
    val progress by animateFloatAsState(
        targetValue = ((percent ?: 0).coerceIn(0, 100)) / 100f,
        animationSpec = tween(650),
        label = "batteryProgress",
    )
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(50.dp),
                strokeWidth = 4.dp,
                color = ringColor,
                trackColor = CARD_TRACK,
            )
            Text(
                text = if (percent == null) "—" else "$percent%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = CARD_MUTED,
            )
            if (battery.charging) {
                Text(text = "⚡", style = MaterialTheme.typography.labelSmall, color = ringColor)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoiseSegmented(
    current: NoiseMode,
    busy: Boolean,
    onSelect: (NoiseMode) -> Unit,
    onLongPress: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF454548))
                .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        NoiseMode.entries.forEach { mode ->
            val selected = mode == current
            val bg by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                animationSpec = tween(220),
                label = "noiseBg",
            )
            val fg by animateColorAsState(
                targetValue =
                    if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        CARD_MUTED
                    },
                animationSpec = tween(220),
                label = "noiseFg",
            )
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(bg)
                        .combinedClickable(
                            enabled = !busy,
                            role = Role.Button,
                            onClick = { onSelect(mode) },
                            onLongClick = { if (mode == NoiseMode.CANCELLATION) onLongPress() },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = mode.label(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = fg,
                )
            }
        }
    }
}

@Composable
private fun QuickActions(
    state: BudsCardUi,
    onLowLatencyToggle: (Boolean) -> Unit,
) {
    if (!state.lowLatencySupported) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "低时延",
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
        Switch(
            checked = state.lowLatencyOn,
            onCheckedChange = onLowLatencyToggle,
            enabled = !state.busy,
        )
    }
}

@Composable
private fun NoiseLevelPopup(
    current: NoiseLevel?,
    busy: Boolean,
    onPick: (NoiseLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF424246),
        contentColor = CARD_ON,
        tonalElevation = 0.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text("降噪档位", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "选择降噪程度",
                style = MaterialTheme.typography.labelSmall,
                color = CARD_MUTED,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(8.dp))
            listOf(NoiseLevel.ADAPTIVE, NoiseLevel.LIGHT, NoiseLevel.BALANCED, NoiseLevel.DEEP).forEach { level ->
                val selected = current == level
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !busy) { onPick(level) }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(18.dp)
                                .border(
                                    width = 2.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else CARD_MUTED,
                                    shape = CircleShape,
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = level.label(),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Text(
                            text = level.description(),
                            style = MaterialTheme.typography.labelSmall,
                            color = CARD_MUTED,
                        )
                    }
                    if (selected) {
                        Text(
                            text = "✓",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

private fun NoiseLevel.description(): String =
    when (this) {
        NoiseLevel.ADAPTIVE -> "根据环境自动调节降噪深度"
        NoiseLevel.LIGHT -> "轻度降噪，保留更多环境声"
        NoiseLevel.BALANCED -> "均衡降噪（默认）"
        NoiseLevel.DEEP -> "深度降噪，尽量隔绝环境声"
    }

private fun NoiseMode.label(): String =
    when (this) {
        NoiseMode.OFF -> "关闭"
        NoiseMode.CANCELLATION -> "降噪"
        NoiseMode.TRANSPARENCY -> "透传"
    }

private fun NoiseLevel.label(): String =
    when (this) {
        NoiseLevel.ADAPTIVE -> "智慧动态"
        NoiseLevel.LIGHT -> "轻度"
        NoiseLevel.BALANCED -> "均衡"
        NoiseLevel.DEEP -> "深度"
    }

// Fixed dark palette taken from the reference card recording (#363636 background).
private val CARD_BG = Color(0xFF363636)
private val CARD_ON = Color(0xFFF0F0F4)
private val CARD_MUTED = Color(0xFFBDBDC6)
private val CARD_TRACK = Color(0xFF4A4A4E)
