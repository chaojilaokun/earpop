# P6 支线评估：LSPosed 系统级融合（不进主线）

- 状态：评估报告（按任务约定「可选支线，不进主线，先交评估报告」）
- 日期：2026-12-31
- 参考快照：
  - `Nshpiter/HuaweiPods @ 5d78d645`（HyperOS 蓝牙详情页 / 超级岛 / 融合设备中心挂载）
  - `silverpoetry/HyperEars @ 3bf2eb24`（`system-module` 边界，非 LSPosed 现成方案）
  - 任务文档给出的 ColorOS 参考 `ByteJuno/HuaweiPods-ColorOS` 未在本地 refs 中，本报告不对其代码下结论。
- 本文只做评估，不在主线增加任何 Root / Xposed 依赖。

## 1. 结论

1. 系统级融合的技术可行性已被 HuaweiPods 在 HyperOS 上验证：电量、噪声三态/档位可以挂到系统蓝牙详情页与「超级岛」，但**强依赖特定 HyperOS 版本的 MIUI 内部类**，属于高维护成本支线。
2. 对本项目，建议**单开分支 `lsposed/` 与独立模块 `:xposed`**，主线 APK 不包含任何 Hook 代码；待主线（无 Root 弹窗 + 面板）真机验收通过后再启动支线。
3. 推荐架构是「App 独占 SPP 连接 + Hook 进程通过 Binder/ContentProvider 读取状态与下发命令」，而不是让 Hook 进程再建一条 SPP（RFCOMM 控制通道同一时间只应有一个控制者；HuaweiPods 的 hooks 自己也共享一个 controller，避免自建重复连接，见 `HuaweiSharedControlPolicy.kt:37-42`、`README.md:113-115`）。
4. 粗估工作量：HyperOS 详情页 + 超级岛 3–5 周（含 2–3 个 ROM 版本回归），ColorOS 未知（≥2 周），另需一台可解锁 Bootloader/可装 LSPosed 的测试机；上线后每次 HyperOS 大版本都要回归。

## 2. 参考实现的挂载点（HuaweiPods @ 5d78d645）

| 挂载面 | 宿主包 | 入口/做法 | 证据（相对 HuaweiPods 根） |
|---|---|---|---|
| 模块总入口 | — | `HookEntry : XposedModule`，`onPackageLoaded` 只处理首个包，再按包安装 | `app/src/main/java/moe/chenxy/huaweipods/hook/HookEntry.kt:16-26,52-65` |
| 作用域 | `com.android.bluetooth`、`com.android.settings`、`com.milink.service`、`com.xiaomi.bluetooth` | 分别在 `HookEntry.kt:52-64` 注册 | 同上 |
| 系统蓝牙详情页（改设备类型/进入路径） | `com.android.settings` | `SettingsHeadsetHook` 在 `MiuiHeadsetActivity.onCreate` / `MiuiHeadsetActivityPlugin.onCreate` 前改 `MIUI_HEADSET_SUPPORT`、`DEVICE_ID`、`COME_FROM` | `.../hook/SettingsHeadsetHook.kt:305-335` |
| 详情页 UI 注入 | `com.android.settings` | Hook `MiuiHeadsetFragment` 的 `onCreateView` / `onResume` / `onServiceConnected`；动态 `addView` 注入 `HuaweiAncLevelDialView`、`HuaweiAncSubModeSelectorView` | `SettingsHeadsetHook.kt:593-675,772-788,2449-2534` |
| 详情页控制拦截 | `com.android.settings` | 截获 `updateAncMode`、`updateAncLevel`，改发华为 `2B/04` 命令 | `SettingsHeadsetHook.kt:666-673,790-817` |
| 电量 / 上游 Headset 服务 | `com.android.bluetooth`、`com.xiaomi.bluetooth` | `BluetoothUpstreamHeadsetHook` 双向拦截 `IMiuiHeadsetService` binder 与通知电量 | `.../hook/BluetoothUpstreamHeadsetHook.kt:58-89`；`HookEntry.kt:52-64` |
| 超级岛 | `com.xiaomi.bluetooth` | `MiBluetoothToastHook` 注册广播接收器；通知 extras `miui.focus.param` 挂 `FocusNotification.buildV3 { island { ... } }`；tag `BTHeadset<MAC>`、id `10003`；AOD 标题补丁；带 ANC 循环/断开/打开面板 action | `.../hook/MiBluetoothToastHook.kt:174-176,266-321,322-338,339-369,520-550` |
| 常驻电量岛 | `com.xiaomi.bluetooth` | `FocusIslandUtil.showBatteryIsland()`（`FocusNotification.buildV3`，id `10086`） | `.../utils/FocusIslandUtil.kt:36-49,92-135` |
| 融合设备中心（音效同步） | `com.milink.service` | `MiLinkServiceHook` 挂 `com.milink.service`；6i 入口 `syncFreeBuds6iSoundEffectControls()`，白名单内置 1/2/3/9 + 自定义 0x64..0x66 | `.../hook/milink/MiLinkServiceHook.kt:803,2587,2766-2843,4944-4947` |
| 连接控制器 | `com.android.bluetooth` 等 | `HuaweiL2capAncController` 在蓝牙进程内共享一个 RFCOMM 连接；`HuaweiSharedControlPolicy` / `HuaweiSharedControlHost` 决定谁持有 | `.../pods/HuaweiL2capAncController.kt:29-36,549-569`；`.../pods/HuaweiSharedControlPolicy.kt:37-42`；`.../pods/HuaweiSharedControlHost.kt:188-196` |
| 6i 值映射 | — | ANC 四档 03/01/00/02；通透 01/02；EQ 内置 1/2/3/9 + 槽 64..66、op=01 | `.../pods/HuaweiAncLevelProfile.kt:12-28,94-114`；`.../pods/HuaweiEqualizerCodec.kt:56-145` |

补充：
- HyperEars 的 `system-module` 通过隐藏 API 反射 `createRfcommSocket` 固定通道（`system-module/src/main/java/dev/hyperears/runtime/EarbudChannel.kt:153-169`），与 LSPosed 不是同一路线；它的价值是给出「系统侧也要自己持有连接」时的适配边界，本项目**不采纳固定通道**。
- ColorOS：任务文档指向 `ByteJuno/HuaweiPods-ColorOS`，本次未联网核对，其挂载点（设置页/控制中心/流体云等）与 API 稳定性需在启动支线时重新调研。

## 3. 两种可行的支线架构

### A. 独立协议栈（HuaweiPods 路线）

Hook 进程（`com.android.bluetooth`/`com.android.settings`）内直接使用 `:protocol` 建立 SPP 并解析状态；超级岛与详情页都从同一 controller 取数。

- 优点：不依赖我们的 App 存活；与系统 UI 深度耦合时延迟低（蓝牙进程内）。
- 缺点：与主 App **抢占同一个控制通道**（同一副耳机只应有一个控制连接，两个 SPP 客户端会互相踢；参考 `HuaweiSharedControlPolicy.kt` 的共享策略只解决模块内部多入口，不跨进程/跨 App）；把 GPL 协议代码引入系统进程，测试面更大。

### B. App 独占连接 + IPC 给 Hook（推荐）

主 App 仍独占 `SppClient`；Hook 进程渲染系统 UI，通过 `ContentProvider`/AIDL（签名权限保护）读取 `BudsSessionState` 并下发 `setNoiseMode` 等命令；若 App 未运行，Hook 只显示「打开应用」入口。

- 优点：单一控制者，与主线一致；协议与 UI 分离，HuaweiPods 的 Hook 代码只做 UI/生命周期适配；ColorOS 与 HyperOS 可共享同一 IPC 契约。
- 缺点：需要主 App 前台服务保活（已有 `BudsListenerService`）；系统进程绑定第三方服务要处理权限白名单/冻结；每个宿主包各有一份 Hook 适配。

## 4. 风险清单

| 风险 | 说明 | 缓解 |
|---|---|---|
| ROM 版本漂移 | `miui.focus.param`、`FocusNotification`、`MiuiHeadsetFragment` 属非公开 API，HyperOS 小版本即可能变更 | 只支持明确列出的版本；每次升级回归；Hook 失败时静默降级，不阻断系统功能 |
| 变砖/系统 UI 崩溃 | `com.android.settings`/`com.android.bluetooth` 被 Hook 后崩溃会影响系统设置与蓝牙 | 所有 Hook 用 `runCatching`，失败直接跳过；先在测试机验证 |
| LSPosed/root 门槛 | 需要解锁 Bootloader/root/LSPosed 环境；小米社区版限制较多 | 明确支线非默认分发；主线完全无 Root |
| 通道互斥 | 主 App 与 Hook 都建 SPP 会互踢 | 采用方案 B；或在支线中暂停主 App 连接 |
| 权限/隐私 | Hook 能读取通知与电量 | 只在本机处理；诊断与日志沿用 `Diagnostics` 脱敏规则 |
| 与第三方模块冲突 | 其它耳机助手模块也可能 Hook 同一类 | 在支线 README 写明并存条件与停用步骤 |

## 5. 工作量估算（单人，熟悉 Kotlin + LSPosed）

| 模块 | 内容 | 估算 |
|---|---|---|
| Hook 入口与 IPC | `HookEntry`、作用域、`ContentProvider`/AIDL 契约、签名权限 | 3–4 天 |
| HyperOS 蓝牙详情页 | 改设备类型入口、注入降噪档位/通透子模式控件、拦截 `updateAncMode/Level` | 6–8 天（含 2 个 ROM 版本适配） |
| 电量上游 | 拦截 `IMiuiHeadsetService` / 通知电量 | 3–5 天 |
| 超级岛 | `miui.focus.param` 通知 + 常驻电量岛 | 4–6 天 |
| 融合设备中心 | `com.milink.service` 音效同步 | 3–5 天 |
| ColorOS | 重新调研 + 一轮实现 | ≥2 周（未知） |
| 回归与文档 | 2–3 个系统的安装/降级/回滚说明 | 3–5 天 |

## 6. 决策

- **不进主线**：主 App 保持 GPL-3.0、无 Root、无 Xposed 依赖；已交付的 P3/P4/P5 不依赖本报告。
- **建议顺序**：先在 6i 真机上完成主线验收（P3 弹窗、P4 面板、P5 保活/诊断），再开 `lsposed/` 分支按方案 B 实现；本报告作为该分支的起点文档。
- 首次启动支线时需要补：`Magisk/Zygisk + LSPosed` 环境说明、目标 HyperOS 版本号、回滚步骤（停用模块 → 重启 → 验证系统蓝牙/设置可用）。
