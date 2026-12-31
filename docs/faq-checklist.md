# FAQ 自查清单（对照 LibreBuds README「FAQ and troubleshooting」）

依据：`D:\Dev\earpop-refs\librebuds\librebuds-main\README.md:228-317`（LibreBuds @ 0aa3ef05）。
本文件是 P5「对照 LibreBuds 的常见问题清单自查」的记录：左列是 LibreBuds 的 FAQ 条目，右列是 earpop 当前（2026-12-31）的对应实现/待办。

## 1. 条目对照

| # | LibreBuds FAQ 条目 | earpop 自查结果 |
|---|---|---|
| 1 | **弹窗在开盖时不出现**：检查「开盖弹窗」开关；授予「附近设备」与「显示在其他应用上层」（含受限设置）；蓝牙开启且耳机已配对；每次开盖只弹一次，合盖几秒后再试；息屏时可能延迟；蓝牙开关后第一次开盖可能不弹 | 主触发为已配对 6i 的 `ACTION_ACL_CONNECTED`；实验区「BLE 开盖过滤扫描」默认关，开启后低功耗过滤扫描 0xFDEE 服务数据（modelId 000153 的开盖/近距 beacon，8s 冷却），6i 广播格式未抓包验证；弹窗需监听服务在运行；权限 BLUETOOTH_CONNECT/SCAN（12+）或 ACCESS_FINE_LOCATION+COARSE（<12）；同一地址 5 秒防抖。**待补**：息屏延迟与蓝牙开关后的重试引导文案 |
| 2 | **弹窗显示为通知而不是卡片**：锁屏属正常；否则是未授「显示在其他应用上层」 | 已实现：`Settings.canDrawOverlays == false` 或 `KeyguardManager.isKeyguardLocked` → 通知降级（含三段电量与三态 Action）。某些 ROM 另有「后台弹出界面」权限，需在真机验证时补充到应用信息引导 |
| 3 | **后台停止更新**：应用信息 → 电池 → 无限制 | 已实现「电池无限制」按钮（`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，失败回退到电池优化列表）；`BudsListenerService` 为 `connectedDevice` 前台服务；已声明 `REQUEST_COMPANION_RUN_IN_BACKGROUND` 与 `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` 并在首页提供「关联设备」（CompanionDeviceManager，Android 11+）。**待补**：部分 ROM 的自启动/后台锁定引导文案 |
| 4 | **「被另一台设备控制」**：另一台手机/电脑占着控制通道时，点「接管」 | 卡片有「被其他设备控制」横幅 + 「接管」（重新连接当前设备）；**待补**：真实占用检测（当前 `controlledByOther` 只是 UI 状态位）；SPP 被华为智慧音频占用时先提示关闭/重试 |
| 5 | **某个设置不生效或显示 Experimental**：标「实验」表示机型支持但未实机确认，附诊断导出反馈 | 关于页与实验区列出 verified 状态；未确认项都标「实验」/默认关；诊断导出已实现（`Diagnostics`，JSON，自动去 MAC 与序列号） |
| 6 | **Tasker/自动化命令无响应** | earpop 暂无 Tasker 接口（不在 P0-P6 交付范围）；后续如需要，可借鉴 LibreBuds 的 `AutomationReceiver`（`automation/Automation.kt`、`README.md:163-221`） |
| 7 | **列表里没有耳机**：列表只显示当前连着的 FreeBuds | earpop 的会话只针对当前连接的 6i；没有全局设备列表，符合现状 |

## 2. earpop 自己的常见问题（调研阶段补充）

| 现象 | 可能原因 | 处理 |
|---|---|---|
| 控制面板点击无反应 / 一直显示「未获取」 | 未连接或 SPP 未建立成功（6i 控制通道是经典蓝牙 RFCOMM/SPP，不是 BLE GATT） | 先在系统蓝牙里连上 6i；确认授权 BLUETOOTH_CONNECT；听不到响应时查看诊断导出 events |
| 电量/降噪能读，但低时延或手势报错 | 这些命令在 6i 上部分只有源码/文档证据（实验项） | 保持「实验」开关默认关；反馈诊断导出 |
| 断开后弹窗还在 | 断开广播未到达或被系统杀掉 | 前台服务 + 电池无限制 + CDM 关联；`onDisconnected` 会关闭 overlay 并取消通知 |
| 同时开着华为智慧音频 | 华为控制通道互斥，第三方 SPP 可能连不上 | 关闭智慧音频后重试；或点「接管」重连（待补真实占用检测） |
| 查找响铃后按钮不恢复 | 6i 的 `2B/5E` 状态轮询未确认 | 界面提示「响铃未确认」并按回滚停止；记录诊断导出 |
| 无法保存自定义 EQ 名称 | 名称超过协议 24 字节（中文 8 字）或槽位不存在 | 缩短名称；当前面板输入框限制 12 字符，后续改为按 UTF-8 字节限制 |

## 3. 诊断导出内容（脱敏）

`导出诊断` 生成 JSON：generatedAt、appVersion、sdkInt、connection、三段电量（percent/charging）、噪声 mode/subMode、EQ selectedId/customCount、lowLatencyDesired、wearDetection、dualConnect、hostCount、protocolProfile（id/modelId）与最近 ≤200 条事件。
不包含：设备地址、MAC（事件中的 MAC 还会再被 `<mac>` 替换）、序列号（`maskSerial` 只在本机关于页显示末 4 位；报告不写入）、设备别名。
