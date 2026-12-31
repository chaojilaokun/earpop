package dev.earpop.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.bluetooth.BluetoothManager
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import dev.earpop.app.diagnostics.Diagnostics
import dev.earpop.app.diagnostics.DiagnosticsLog
import dev.earpop.app.generic.GenericHeadphone
import dev.earpop.app.generic.GenericHeadphonesStore
import dev.earpop.app.service.ListenerControl
import dev.earpop.app.service.PopupPresenter
import dev.earpop.app.session.BudsSessionManager
import dev.earpop.app.session.BudsSessionState
import dev.earpop.app.settings.AdaptedDevicesStore
import dev.earpop.app.settings.CardAppearanceStore
import dev.earpop.app.settings.SettingsStore
import dev.earpop.app.ui.HeadphoneTypeImage
import dev.earpop.app.ui.PanelScreen
import dev.earpop.app.ui.ProductArtwork
import dev.earpop.app.ui.model.BudsColor
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.app.ui.theme.EarpopTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.regex.Pattern

private enum class AppScreen { HOME, PANEL, SETTINGS, PERMISSIONS }

class MainActivity : ComponentActivity() {
    private val screen = MutableStateFlow(AppScreen.HOME)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BudsSessionManager.init(applicationContext)
        CardAppearanceStore.init(applicationContext)
        GenericHeadphonesStore.init(applicationContext)
        AdaptedDevicesStore.init(applicationContext)
        handleDebugIntent(intent)
        screen.value =
            when {
                intent.getBooleanExtra(EXTRA_OPEN_PANEL, false) -> AppScreen.PANEL
                !corePermissionsGranted(applicationContext) -> AppScreen.PERMISSIONS
                else -> AppScreen.HOME
            }
        hideTaskFromRecents()
        // Resume listening whenever the app is opened (unless the user tapped "停止监听").
        lifecycleScope.launch {
            if (SettingsStore.listeningEnabled(applicationContext) && missingPermissions(applicationContext).isEmpty()) {
                ListenerControl.startNow(applicationContext)
            }
        }
        setContent {
            EarpopTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val current by screen.collectAsState()
                    when (current) {
                        AppScreen.HOME ->
                            HomeScreen(
                                onOpenDevice = { screen.value = AppScreen.PANEL },
                                onOpenSettings = { screen.value = AppScreen.SETTINGS },
                            )
                        AppScreen.PANEL -> PanelScreen(onBack = { screen.value = AppScreen.HOME })
                        AppScreen.SETTINGS -> SettingsScreen(onBack = { screen.value = AppScreen.HOME })
                        AppScreen.PERMISSIONS -> PermissionsScreen(onDone = { screen.value = AppScreen.HOME })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDebugIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_PANEL, false)) {
            screen.value = AppScreen.PANEL
        }
    }

    override fun onResume() {
        super.onResume()
        hideTaskFromRecents()
    }

    /**
     * Keep the UI out of the recents/task-switcher list (manifest flag covers new tasks; this also
     * applies to tasks that already existed before an update). The foreground listener service is
     * unaffected and keeps running while the task is hidden.
     */
    private fun hideTaskFromRecents() {
        runCatching {
            getSystemService(ActivityManager::class.java)?.appTasks?.forEach { it.setExcludeFromRecents(true) }
        }
    }

    /** Debug-only hook used on test devices to preview the generic headphone UI without hardware. */
    private fun handleDebugIntent(intent: Intent) {
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        val name = intent.getStringExtra(EXTRA_DEBUG_GENERIC_NAME) ?: return
        val address = intent.getStringExtra(EXTRA_DEBUG_GENERIC_ADDR) ?: "AA:BB:CC:DD:EE:01"
        GenericHeadphonesStore.onConnected(applicationContext, address, name)
        val battery = intent.getIntExtra(EXTRA_DEBUG_GENERIC_BATTERY, -1)
        if (battery in 0..100) {
            GenericHeadphonesStore.onBattery(applicationContext, address, battery)
        }
        PopupPresenter.showGeneric(applicationContext, address)
    }

    companion object {
        const val EXTRA_OPEN_PANEL = "open_panel"
        private const val EXTRA_DEBUG_GENERIC_NAME = "debug_generic_name"
        private const val EXTRA_DEBUG_GENERIC_BATTERY = "debug_generic_battery"
        private const val EXTRA_DEBUG_GENERIC_ADDR = "debug_generic_addr"
    }
}

/** Main page: adapted devices as tiles; clicking a tile opens its control page. */
@Composable
private fun HomeScreen(
    onOpenDevice: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val session by BudsSessionManager.state.collectAsState()
    val generic by GenericHeadphonesStore.devices.collectAsState()
    val budsAdapted by AdaptedDevicesStore.freeBudsAdapted.collectAsState()
    val context = LocalContext.current
    var infoDevice by remember { mutableStateOf<GenericHeadphone?>(null) }
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("设备", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "跨生态耳机弹窗",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier =
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                Text("⚙", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(18.dp))
        if (budsAdapted) {
            Text(
                text = "已适配设备",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DeviceTile(state = session, onClick = onOpenDevice)
            Spacer(Modifier.height(16.dp))
        }
        if (generic.isNotEmpty()) {
            Text(
                text = "已添加的耳机",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                generic.forEach { device ->
                    GenericDeviceTile(device = device, onClick = { infoDevice = device })
                }
            }
        }
        if (!budsAdapted && generic.isEmpty()) {
            Text(
                text =
                    "还没有已适配的耳机\n连接任意蓝牙耳机后会自动出现在这里：\n" +
                        "· 华为 FreeBuds 6i 连接后显示完整控制面板入口；\n" +
                        "· 其他蓝牙耳机显示为电量弹窗 + 静态类型图。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
    }
    infoDevice?.let { device ->
        AlertDialog(
            onDismissRequest = { infoDevice = null },
            title = { Text(device.name) },
            text = {
                Text(
                    "类型：${device.type.label}\n" +
                        "状态：${if (device.connected) "已连接" else "未连接"}\n" +
                        "耳机电量：${device.battery?.let { "$it%" } ?: "未上报"}\n\n" +
                        "该耳机仅支持连接弹窗与电量显示（通用弹窗）。",
                )
            },
            confirmButton = { TextButton(onClick = { infoDevice = null }) { Text("关闭") } },
            dismissButton = {
                TextButton(
                    onClick = {
                        GenericHeadphonesStore.remove(context, device.address)
                        infoDevice = null
                    },
                ) { Text("移除") }
            },
        )
    }
}

@Composable
private fun DeviceTile(
    state: BudsSessionState,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(96.dp, 64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF363636)),
                contentAlignment = Alignment.Center,
            ) {
                ProductArtwork(color = BudsColor.SKY_WHITE, caseOpen = true, modifier = Modifier.width(86.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = state.alias?.takeIf { it.isNotBlank() } ?: state.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier =
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.connection == BudsConnection.CONNECTED) {
                                        Color(0xFF4CAF50)
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                    )
                    Text(
                        text = state.connection.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val connected = state.connection == BudsConnection.CONNECTED
                val left = state.left.percent
                val right = state.right.percent
                val case = state.case.percent
                Text(
                    text =
                        if (connected) {
                            "左 ${left?.let { "$it%" } ?: "—"} · 右 ${right?.let { "$it%" } ?: "—"} · 盒 ${case?.let { "$it%" } ?: "—"}"
                        } else {
                            "点击进入控制面板"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Small tile for an automatically-added generic headphone (static type artwork + battery). */
@Composable
private fun GenericDeviceTile(
    device: GenericHeadphone,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(96.dp, 64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF363636)),
                contentAlignment = Alignment.Center,
            ) {
                HeadphoneTypeImage(
                    type = device.type,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier =
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (device.connected) {
                                        Color(0xFF4CAF50)
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                    )
                    Text(
                        text = if (device.connected) "已连接" else "未连接",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "· ${device.type.label} · 仅弹窗",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text =
                        if (device.battery != null) {
                            "耳机电量 ${device.battery}%"
                        } else if (device.connected) {
                            "耳机电量未上报"
                        } else {
                            "点击查看详情"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** First-launch onboarding: the app asks for its core permissions before showing the home page. */
@Composable
private fun PermissionsScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) refresh++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val overlayAllowed = remember(refresh) { Settings.canDrawOverlays(context) }
    val notificationsOn = remember(refresh) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    val bluetoothOn = remember(refresh) { bluetoothGranted(context) }
    val coreReady = overlayAllowed && notificationsOn && bluetoothOn

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(20.dp))
        Text("欢迎使用", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text("跨生态耳机弹窗", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "不限手机与耳机品牌。开始前需要先授予以下权限，应用才能在耳机连接时自动弹出卡片。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                PermissionRow(
                    title = "悬浮窗权限（必需）",
                    subtitle = "在其他应用上层显示耳机弹窗卡片",
                    granted = overlayAllowed,
                ) {
                    val intent =
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }
                SettingsDivider()
                PermissionRow(
                    title = "通知权限（必需）",
                    subtitle = "无悬浮窗权限或锁屏时改用通知展示，并显示监听服务状态",
                    granted = notificationsOn,
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                }
                SettingsDivider()
                PermissionRow(
                    title = "蓝牙权限（必需）",
                    subtitle = "发现并连接耳机（附近设备）",
                    granted = bluetoothOn,
                ) {
                    permissionLauncher.launch(bluetoothPermissions())
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "建议（非必需）",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = "· 电池无限制：省电策略设为「无限制」\n· 自启动：在系统应用设置中允许本应用自启动，并在最近任务中锁定本应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { openBatterySettings(context) }, modifier = Modifier.fillMaxWidth()) {
                    Text("打开电池设置")
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onDone,
            enabled = coreReady,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(if (coreReady) "全部就绪，进入应用" else "请先授予以上核心权限")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "已授权项会自动打勾；从系统设置返回后状态会即时刷新。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(18.dp))
    }
}

/** Settings: background listener, permissions (granted ones collapse to a check), tools. */
@Composable
private fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val session by BudsSessionManager.state.collectAsState()
    val listening by ListenerControl.running.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    var showHelp by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) refresh++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                val version =
                    runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    }.getOrNull() ?: "0.1.0"
                val report =
                    Diagnostics.buildReport(
                        session = BudsSessionManager.state.value,
                        appVersion = version,
                        sdkInt = Build.VERSION.SDK_INT,
                    )
                runCatching {
                    context.contentResolver
                        .openOutputStream(uri)
                        ?.bufferedWriter()
                        ?.use { it.write(report) }
                }
            }
        }
    val cdmLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val ok = result.resultCode == Activity.RESULT_OK
            DiagnosticsLog.log("companion consent result ok=$ok")
            Toast.makeText(context, if (ok) "已关联设备" else "未关联", Toast.LENGTH_SHORT).show()
        }
    val overlayAllowed = remember(refresh) { Settings.canDrawOverlays(context) }
    val notificationsOn = remember(refresh) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    val bluetoothGranted = remember(refresh) { bluetoothGranted(context) }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Spacer(Modifier.width(4.dp))
            Text("设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))

        Text(
            text = "后台监听",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (listening) Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (listening) "监听服务运行中" else "监听服务未运行",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = if (listening) "耳机连接时自动弹出卡片" else "开启后在后台监听耳机连接",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (listening) {
                    TextButton(onClick = { ListenerControl.stop(context) }) { Text("停止") }
                } else {
                    Button(
                        onClick = {
                            val missing = missingPermissions(context)
                            if (missing.isEmpty()) {
                                ListenerControl.start(context)
                            } else {
                                permissionLauncher.launch(missing.toTypedArray())
                            }
                        },
                    ) {
                        Text("开启")
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "保活建议：最近任务中锁定本应用；系统设置允许「自启动」；省电策略设为「无限制」。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(18.dp))
        Text(
            text = "权限",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                PermissionRow(
                    title = "悬浮窗权限",
                    subtitle = "在其他应用上层显示弹窗卡片",
                    granted = overlayAllowed,
                ) {
                    val intent =
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }
                SettingsDivider()
                PermissionRow(
                    title = "通知权限",
                    subtitle = "无悬浮窗权限或锁屏时以通知展示",
                    granted = notificationsOn,
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                }
                SettingsDivider()
                PermissionRow(
                    title = "蓝牙权限",
                    subtitle = "连接并控制 FreeBuds 6i（附近设备）",
                    granted = bluetoothGranted,
                ) {
                    permissionLauncher.launch(bluetoothPermissions())
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            text = "工具",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { openBatterySettings(context) }, modifier = Modifier.weight(1f)) {
                Text("电池无限制")
            }
            OutlinedButton(
                onClick = {
                    associateDevice(context) { sender ->
                        cdmLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("关联设备")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { exportLauncher.launch("earpop-diagnostics.json") },
                modifier = Modifier.weight(1f),
            ) {
                Text("导出诊断")
            }
            OutlinedButton(
                onClick = { PopupPresenter.show(context) },
                modifier = Modifier.weight(1f),
            ) {
                Text("显示弹窗卡片")
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { showHelp = true }, modifier = Modifier.fillMaxWidth()) {
            Text("使用说明")
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "earpop · GPL-3.0 · v0.1.0",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(18.dp))
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("使用说明") },
            text = {
                Text(
                    "· 开启「后台监听」后，耳机断开连接时卡片会自动收起；合盖/放回充电盒时耳机断开，卡片随之关闭。\n" +
                        "· 弹窗卡片可点右上角 ✕、下滑关闭，或点卡片外的空白区域关闭；上滑打开控制面板。\n" +
                        "· 未授予悬浮窗权限或锁屏时，弹窗会自动降级为通知。\n" +
                        "· 在设备页的控制面板底部「卡片背景」里可切换磨砂 / 透明玻璃，或选择自己的图片 / GIF / WebP 动图作为卡片背景。\n\n" +
                        "若系统提示「受限设置」：打开应用信息 → 右上角 ⋮ → 允许受限设置，再开启悬浮窗/通知权限。\n\n" +
                        "保活建议：最近任务中长按/下拉锁定本应用；应用信息中开启「自启动」；省电策略设为「无限制」。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showHelp = false
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                ) {
                    Text("打开应用信息")
                }
            },
            dismissButton = { TextButton(onClick = { showHelp = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun SettingsDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)))
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onRequest: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (granted) {
            Text(
                text = "已授权 ✓",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF4CAF50),
            )
        } else {
            OutlinedButton(onClick = onRequest) { Text("去授权") }
        }
    }
}

private fun bluetoothPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

private fun corePermissionsGranted(context: Context): Boolean =
    Settings.canDrawOverlays(context) &&
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        bluetoothGranted(context)

private fun bluetoothGranted(context: Context): Boolean =
    bluetoothPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

private fun missingPermissions(context: Context): List<String> {
    val needed = ArrayList<String>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.BLUETOOTH_SCAN
        }
    } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        needed += Manifest.permission.ACCESS_FINE_LOCATION
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_COARSE_LOCATION
        }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        needed += Manifest.permission.POST_NOTIFICATIONS
    }
    return needed
}

private fun associateDevice(
    context: Context,
    onChooser: (IntentSender) -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "需要 Android 13 及以上", Toast.LENGTH_SHORT).show()
        return
    }
    val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return
    val bondedAddress = findBondedFreeBuds6i(context)
    val requestBuilder = AssociationRequest.Builder().setSingleDevice(false)
    if (bondedAddress != null) {
        requestBuilder.addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(bondedAddress).build())
        DiagnosticsLog.log("companion associate via bonded classic device")
    } else {
        requestBuilder.addDeviceFilter(
            BluetoothLeDeviceFilter
                .Builder()
                .setNamePattern(Pattern.compile("(?i).*FreeBuds 6i.*"))
                .build(),
        )
        DiagnosticsLog.log("companion associate via BLE name filter")
    }
    val request = requestBuilder.build()
    val executor = ContextCompat.getMainExecutor(context)
    try {
        manager.associate(
            request,
            executor,
            object : CompanionDeviceManager.Callback() {
                override fun onDeviceFound(chooserLauncher: IntentSender) {
                    DiagnosticsLog.log("companion chooser shown")
                    onChooser(chooserLauncher)
                }

                override fun onFailure(error: CharSequence?) {
                    DiagnosticsLog.log("companion association failed")
                    Toast.makeText(context, "关联失败：${error ?: "未知"}", Toast.LENGTH_SHORT).show()
                }
            },
        )
    } catch (_: SecurityException) {
        DiagnosticsLog.log("companion associate refused: SecurityException")
        Toast.makeText(context, "需要蓝牙 / 附近设备权限", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        DiagnosticsLog.log("companion associate failed: ${e.javaClass.simpleName}: ${e.message}")
        Toast
            .makeText(
                context,
                "关联失败：${e.javaClass.simpleName}: ${e.message?.take(60)}",
                Toast.LENGTH_LONG,
            ).show()
    }
}

@SuppressLint("MissingPermission")
private fun findBondedFreeBuds6i(context: Context): String? {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
    return try {
        adapter.bondedDevices
            .firstOrNull { it.name?.contains("FreeBuds 6i", ignoreCase = true) == true }
            ?.address
    } catch (_: SecurityException) {
        null
    }
}

private fun openBatterySettings(context: Context) {
    val pkg = Uri.parse("package:${context.packageName}")
    val direct =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(direct) }.isSuccess) return
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
