package dev.earpop.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.earpop.app.diagnostics.maskSerial
import dev.earpop.app.session.BudsSessionManager
import dev.earpop.app.session.BudsSessionState
import dev.earpop.app.ui.model.BatteryUi
import dev.earpop.app.ui.model.BudsColor
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.protocol.command.EarSide
import dev.earpop.protocol.command.Gestures6i
import dev.earpop.protocol.command.HostAction
import dev.earpop.protocol.command.HostRow
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.TapKind
import dev.earpop.protocol.command.TransparencySubMode
import kotlin.math.roundToInt

private val SYMPHONY_CURVE = listOf(15, 15, 10, -5, 15, 25, 15, -5, 50, 45)
private val HIFI_LIVE_CURVE = listOf(-5, 20, 30, 10, 0, 0, -25, -10, 10, 0)
private val EQ_FREQS = listOf(60, 120, 250, 500, 1000, 2000, 4000, 8000, 12000, 16000)
private val DOUBLE_OPTIONS = listOf(0x01 to "播放/暂停", 0x02 to "下一首")
private val TRIPLE_OPTIONS = listOf(0x02 to "下一首", 0x07 to "上一首", 0xFF to "无")
private val LONG_OPTIONS = listOf(0x00 to "语音助手", 0x0A to "噪声控制循环", 0xFF to "无")

/**
 * Full-screen control panel (P4): nine sections. Reads the live session snapshot and dispatches
 * every write through [BudsSessionManager] so each change goes write -> readback -> rollback.
 */
@Composable
fun PanelScreen(onBack: () -> Unit) {
    val state by BudsSessionManager.state.collectAsState()
    var showAliasDialog by remember { mutableStateOf(false) }
    var showEqEditor by remember { mutableStateOf(false) }
    var showBgSheet by remember { mutableStateOf(false) }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { PanelHero(state = state, onBack = onBack, onEditAlias = { showAliasDialog = true }) }
            item { BatteryCard(state) }
            item { NoiseCard(state) }
            item { EqualizerCard(state, onOpenEditor = { showEqEditor = true }) }
            item { GestureCard(state) }
            item { SwitchesCard(state) }
            item { FindCard(state) }
            item { AboutCard(state) }
        }
        // Dock-like button for the popup-card appearance settings.
        Surface(
            onClick = { showBgSheet = true },
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("🎨", style = MaterialTheme.typography.titleSmall)
                Text("卡片背景", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showBgSheet) {
        CardBackgroundSheet(onDismiss = { showBgSheet = false })
    }
    if (showAliasDialog) {
        AliasDialog(
            current = state.alias ?: state.name,
            onDismiss = { showAliasDialog = false },
        )
    }
    if (showEqEditor) {
        EqEditorDialog(state = state, onDismiss = { showEqEditor = false })
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun PanelHero(
    state: BudsSessionState,
    onBack: () -> Unit,
    onEditAlias: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF363636),
        contentColor = Color(0xFFEDEDF2),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("← 返回", color = Color(0xFFEDEDF2)) }
                Spacer(Modifier.weight(1f))
                Text(
                    text = state.alias?.takeIf { it.isNotBlank() } ?: state.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFBDBDC6),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = onEditAlias) { Text("编辑", color = Color(0xFFB7C8FF)) }
            }
            ProductArtwork(
                color = BudsColor.SKY_WHITE,
                caseOpen = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor(state.connection)),
                )
                Text(state.connection.label, style = MaterialTheme.typography.labelMedium, color = Color(0xFFBDBDC6))
                val colorText = state.subModelId?.let { "色彩子型号 0x%02X".format(it) } ?: "天际白"
                Text(
                    text = "$colorText · 固件 ${state.firmwareVersion ?: "未获取"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFBDBDC6),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BatteryCard(state: BudsSessionState) {
    SectionCard("电量") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BatteryRing("左耳", state.left)
            BatteryRing("右耳", state.right)
            BatteryRing("充电盒", state.case)
        }
    }
}

@Composable
private fun NoiseCard(state: BudsSessionState) {
    SectionCard("噪声控制") {
        PanelNoiseSegmented(current = state.noise.mode, busy = state.busy)
        if (state.noise.mode == NoiseMode.CANCELLATION) {
            Spacer(Modifier.height(8.dp))
            listOf(NoiseLevel.ADAPTIVE, NoiseLevel.LIGHT, NoiseLevel.BALANCED, NoiseLevel.DEEP).forEach { level ->
                SelectRow(
                    label = level.panelLabel(),
                    selected = state.noise.subMode == level.code,
                    enabled = !state.busy,
                ) {
                    BudsSessionManager.setNoiseLevel(level)
                }
            }
        }
        if (state.noise.mode == NoiseMode.TRANSPARENCY) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("透传人声", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "人声增强子模式（02 / 01）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.noise.subMode == TransparencySubMode.VOICE.code,
                    onCheckedChange = { BudsSessionManager.setTransparencyVoice(it) },
                    enabled = !state.busy,
                )
            }
        }
    }
}

@Composable
private fun EqualizerCard(
    state: BudsSessionState,
    onOpenEditor: () -> Unit,
) {
    val eq = state.equalizer
    val busy = state.busy || eq == null
    SectionCard("音效") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("默认", eq?.selectedId == 0x01, !busy, Modifier.weight(1f)) {
                BudsSessionManager.selectBuiltInPreset(0x01)
            }
            PresetChip("低音增强", eq?.selectedId == 0x02, !busy, Modifier.weight(1f)) {
                BudsSessionManager.selectBuiltInPreset(0x02)
            }
            PresetChip("高音增强", eq?.selectedId == 0x03, !busy, Modifier.weight(1f)) {
                BudsSessionManager.selectBuiltInPreset(0x03)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("清晰人声", eq?.selectedId == 0x09, !busy, Modifier.weight(1f)) {
                BudsSessionManager.selectBuiltInPreset(0x09)
            }
            val symphonySelected =
                eq?.selectedCustom?.let { it.name == "古典交响" && it.gains == SYMPHONY_CURVE } == true
            PresetChip("古典交响", symphonySelected, !busy, Modifier.weight(1f)) {
                BudsSessionManager.applyCurvePreset("古典交响", SYMPHONY_CURVE)
            }
            val hifiSelected =
                eq?.selectedCustom?.let { it.name == "Hi-Fi 现场" && it.gains == HIFI_LIVE_CURVE } == true
            PresetChip("Hi-Fi 现场", hifiSelected, !busy, Modifier.weight(1f)) {
                BudsSessionManager.applyCurvePreset("Hi-Fi 现场", HIFI_LIVE_CURVE)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("自定义…", false, !busy) { onOpenEditor() }
            Spacer(Modifier.weight(1f))
        }
        val customs = eq?.customPresets.orEmpty()
        if (customs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "已保存的自定义（槽 0x64..0x66，最多 3 组）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            customs.forEach { preset ->
                PresetChip(
                    label = "槽 ${preset.id - 0x63} · ${preset.name}",
                    selected = eq?.selectedId == preset.id,
                    enabled = !busy,
                ) {
                    BudsSessionManager.selectCustomPreset(preset.id)
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (eq == null) {
            Text(
                text = "未获取（连接后读取 2B/4A 状态）。古典交响 / Hi-Fi 现场以自定义曲线写入自定义槽（槽满时覆盖最旧/同名槽）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "当前选中 id=0x%02X；写操作码 0x01；增益为协议原始有符号值".format(eq.selectedId),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GestureCard(state: BudsSessionState) {
    SectionCard("手势") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "左耳",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                GestureDropdown("双击", state.doubleTap?.left, DOUBLE_OPTIONS, !state.busy) {
                    BudsSessionManager.setTapAction(TapKind.DOUBLE, EarSide.LEFT, it)
                }
                GestureDropdown("三击", state.tripleTap?.left, TRIPLE_OPTIONS, !state.busy) {
                    BudsSessionManager.setTapAction(TapKind.TRIPLE, EarSide.LEFT, it)
                }
                GestureDropdown("长按", state.longPress?.left, LONG_OPTIONS, !state.busy) {
                    BudsSessionManager.setLongPressAction(Gestures6i.LONG_PRESS_LEFT, it)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "右耳",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                GestureDropdown("双击", state.doubleTap?.right, DOUBLE_OPTIONS, !state.busy) {
                    BudsSessionManager.setTapAction(TapKind.DOUBLE, EarSide.RIGHT, it)
                }
                GestureDropdown("三击", state.tripleTap?.right, TRIPLE_OPTIONS, !state.busy) {
                    BudsSessionManager.setTapAction(TapKind.TRIPLE, EarSide.RIGHT, it)
                }
                GestureDropdown("长按", state.longPress?.right, LONG_OPTIONS, !state.busy) {
                    BudsSessionManager.setLongPressAction(Gestures6i.LONG_PRESS_RIGHT, it)
                }
            }
        }
    }
}

@Composable
private fun SwitchesCard(state: BudsSessionState) {
    SectionCard("开关") {
        SwitchLine(
            title = "佩戴检测",
            subtitle = "自动暂停（2B / 10 / 11）",
            checked = state.wearDetection == true,
            enabled = !state.busy && state.wearDetection != null,
        ) { BudsSessionManager.setWearDetection(it) }
        SwitchLine(
            title = "低时延",
            subtitle = "仅写不读回（2B / 6C）",
            checked = state.lowLatencyOn,
            enabled = !state.busy,
        ) { BudsSessionManager.setLowLatency(it) }
        SwitchLine(
            title = "双设备连接",
            subtitle = "2B / 2E / 2F",
            checked = state.dualConnect == true,
            enabled = !state.busy && state.dualConnect != null,
        ) { BudsSessionManager.setDualConnect(it) }
        if (state.dualConnect == true) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已连接设备",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { BudsSessionManager.refreshHosts() }, enabled = !state.busy) {
                    Text("刷新")
                }
            }
            if (state.hosts.isEmpty()) {
                Text(
                    text = "未读取到主机列表",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.hosts.forEach { host ->
                HostRowItem(host = host, busy = state.busy)
            }
        }
        SwitchLine(
            title = "BLE 开盖过滤扫描",
            subtitle = "低功耗过滤扫描 0xFDEE 广播（开盖提示，耗电）",
            checked = state.bleScanEnabled,
            enabled = true,
        ) { BudsSessionManager.setBleScanEnabled(it) }
    }
}

@Composable
private fun HostRowItem(
    host: HostRow,
    busy: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = host.name ?: host.mac,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text =
                "${host.mac} · ${if (host.playing) {
                    "正在播放"
                } else if (host.connected) {
                    "已连接"
                } else {
                    "未连接"
                }}" +
                    (if (host.preferred) " · 首选" else ""),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                onClick = {
                    val action = if (host.connected) HostAction.DISCONNECT else HostAction.CONNECT
                    BudsSessionManager.executeHostAction(action, host.mac)
                },
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(if (host.connected) "断开" else "连接")
            }
            TextButton(
                onClick = { BudsSessionManager.setPreferredHost(host.mac) },
                enabled = !busy && !host.preferred,
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text("设为首选")
            }
        }
    }
}

@Composable
private fun FindCard(state: BudsSessionState) {
    SectionCard("查找耳机") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { BudsSessionManager.toggleRing(dev.earpop.protocol.command.FindSide.LEFT) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.ringingLeft) "停止左耳" else "左耳响铃")
            }
            FilledTonalButton(
                onClick = { BudsSessionManager.toggleRing(dev.earpop.protocol.command.FindSide.RIGHT) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.ringingRight) "停止右耳" else "右耳响铃")
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "2B / 5D 响铃或停止，2B / 5E 轮询确认。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutCard(state: BudsSessionState) {
    SectionCard("关于") {
        AboutLine("型号", "HUAWEI FreeBuds 6i（modelId ${state.modelId ?: "000153"} / productId ZAAK）")
        AboutLine(
            "序列号",
            state.serialNumber?.let { "脱敏显示：${maskSerial(it)}" }
                ?: "未获取（连接后脱敏显示，如 ••••1234）",
        )
        AboutLine("固件版本", state.firmwareVersion ?: "未获取（01/07）")
        AboutLine("协议档案", "devices/huawei_freebuds_6i.json（P0 draft，37 条命令 / 19 条 verified）")
        AboutLine(
            "verified 状态",
            "实机验证：电量、噪声三态+四档、EQ 写入（古典交响 / Hi-Fi 现场）、双击/三击/长按、低时延、佩戴检测、双设备连接、查找响铃、BLE 开盖扫描与语音助手。",
        )
        AboutLine("会话", "${state.connection.label} · ${state.address ?: "未连接"}")
    }
}

@Composable
private fun AboutLine(
    label: String,
    value: String,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SwitchLine(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun SelectRow(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PanelNoiseSegmented(
    current: NoiseMode,
    busy: Boolean,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        NoiseMode.entries.forEach { mode ->
            val selected = mode == current
            Surface(
                onClick = {
                    if (!busy) {
                        when (mode) {
                            NoiseMode.OFF -> BudsSessionManager.setNoiseMode(NoiseMode.OFF)
                            NoiseMode.CANCELLATION ->
                                if (current == NoiseMode.CANCELLATION) {
                                    BudsSessionManager.setNoiseMode(NoiseMode.CANCELLATION)
                                } else {
                                    BudsSessionManager.setNoiseLevel(NoiseLevel.BALANCED)
                                }
                            NoiseMode.TRANSPARENCY ->
                                if (current == NoiseMode.TRANSPARENCY) {
                                    BudsSessionManager.setNoiseMode(NoiseMode.TRANSPARENCY)
                                } else {
                                    BudsSessionManager.setTransparencyVoice(false)
                                }
                        }
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(11.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                contentColor =
                    if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                modifier = Modifier.weight(1f).height(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = mode.panelLabel(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor =
            if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun GestureDropdown(
    title: String,
    current: Int?,
    options: List<Pair<Int, String>>,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            Surface(
                onClick = { expanded = true },
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = optionLabel(current, options),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text("▾", style = MaterialTheme.typography.labelMedium)
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (code, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            expanded = false
                            onSelect(code)
                        },
                    )
                }
            }
        }
    }
}

private fun optionLabel(
    current: Int?,
    options: List<Pair<Int, String>>,
): String =
    options.firstOrNull { it.first == current }?.second
        ?: current?.let { "0x%02X".format(it) }
        ?: "—"

@Composable
private fun BatteryRing(
    label: String,
    battery: BatteryUi,
) {
    val percent = battery.percent
    val ringColor =
        when {
            percent == null -> MaterialTheme.colorScheme.outlineVariant
            percent < 10 -> Color(0xFFE53935)
            percent < 20 -> Color(0xFFF59E0B)
            else -> MaterialTheme.colorScheme.primary
        }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { ((percent ?: 0).coerceIn(0, 100)) / 100f },
                modifier = Modifier.size(54.dp),
                strokeWidth = 4.dp,
                color = ringColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (battery.charging) {
                Text(text = "⚡", style = MaterialTheme.typography.labelSmall, color = ringColor)
            }
        }
    }
}

@Composable
private fun AliasDialog(
    current: String,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设备别名") },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(24) },
                    singleLine = true,
                    label = { Text("只改本机显示名") },
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "不会写入耳机；仅保存在本次会话。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    BudsSessionManager.setAlias(value)
                    onDismiss()
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun EqEditorDialog(
    state: BudsSessionState,
    onDismiss: () -> Unit,
) {
    val existing = state.equalizer?.customPresets.orEmpty()
    var slot by remember { mutableIntStateOf(0x64) }
    val presetForSlot = existing.firstOrNull { it.id == slot }
    var name by remember(slot) { mutableStateOf(presetForSlot?.name ?: "自定义 ${slot - 0x63}") }
    var gains by remember(slot) { mutableStateOf(presetForSlot?.gains ?: List(10) { 0 }) }
    val nameBytes = name.trim().toByteArray(Charsets.UTF_8).size
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier =
                    Modifier
                        .padding(20.dp)
                        .heightIn(max = 620.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "自定义音效（10 段）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0x64, 0x65, 0x66).forEachIndexed { index, s ->
                        PresetChip("槽 ${index + 1}", selected = slot == s, enabled = true) { slot = s }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { v ->
                        if (v.toByteArray(Charsets.UTF_8).size <= 24) name = v
                    },
                    singleLine = true,
                    label = { Text("预设名称（UTF-8 ≤24 字节）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                EQ_FREQS.forEachIndexed { index, freq ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${freq}Hz",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(54.dp),
                        )
                        Slider(
                            value = gains[index].toFloat(),
                            onValueChange = { v ->
                                gains =
                                    gains.toMutableList().also {
                                        it[index] = v.roundToInt().coerceIn(-60, 60)
                                    }
                            },
                            valueRange = -60f..60f,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${gains[index]} dB",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(56.dp),
                        )
                    }
                }
                Text(
                    text = "增益为协议原始有符号值（-60..60），物理 dB 换算待实机确认。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (name.isNotBlank()) {
                                BudsSessionManager.saveCustomPreset(slot, name, gains)
                                onDismiss()
                            }
                        },
                        enabled = !state.busy && nameBytes in 1..24,
                    ) {
                        Text("保存并应用")
                    }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        }
    }
}

private fun statusColor(connection: BudsConnection): Color =
    when (connection) {
        BudsConnection.CONNECTED -> Color(0xFF4CAF50)
        BudsConnection.CONNECTING -> Color(0xFFF59E0B)
        BudsConnection.DISCONNECTED -> Color(0xFF9E9E9E)
    }

private fun NoiseMode.panelLabel(): String =
    when (this) {
        NoiseMode.OFF -> "关闭"
        NoiseMode.CANCELLATION -> "降噪"
        NoiseMode.TRANSPARENCY -> "透传"
    }

private fun NoiseLevel.panelLabel(): String =
    when (this) {
        NoiseLevel.ADAPTIVE -> "智慧动态"
        NoiseLevel.LIGHT -> "轻度"
        NoiseLevel.BALANCED -> "均衡"
        NoiseLevel.DEEP -> "深度"
    }
