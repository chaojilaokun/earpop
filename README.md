# earpop — 跨生态耳机弹窗

**不限手机品牌、不限耳机品牌。** 让任意 Android 手机（小米 / Redmi、OPPO、vivo、一加、真我、三星、原生 Android……）连接任意蓝牙耳机时，拥有统一、漂亮的连接弹窗；华为 FreeBuds 6i 还能获得完整的控制面板。

Kotlin + Jetpack Compose + Material 3，**GPL-3.0**；主线无需 Root，不依赖任何厂商的智慧生活 / 耳机 App。

> 非官方、独立开发项目：蓝牙协议根据公开资料与抓包分析实现，仅用于设备互操作与个人使用；与华为、小米等厂商无关联。

## 下载安装

| 版本 | 文件 | 大小 | 说明 |
|---|---|---|---|
| v0.1.1 | [**earpop-v0.1.1.apk**](https://github.com/chaojilaokun/earpop/releases/download/v0.1.1/earpop-v0.1.1.apk)（[仓库内副本](dist/earpop-v0.1.1.apk)） | 17.3 MB | Android 8.0+（minSdk 26）；直接下载安装（最新） |

- SHA-256：`95ef2ad48f46fdeba64f98c7445227ce7fc3d579c122210cf937a5828e321508`
- **首次启动会先进入权限引导页**：依次授予「悬浮窗、通知、蓝牙（附近设备）」三个必需权限后才能进入主页；同时建议打开电池无限制 / 自启动（应用内「使用说明」有步骤）。
- v0.1.1 更新：新增首次启动权限引导页；**主页只显示实际已适配的耳机**（华为 FreeBuds 6i 需要连接适配过才会出现；新安装不会预置任何设备），其他蓝牙耳机连接后自动加入「已添加的耳机」。
- 历史版本 v0.1.0 仍可在 [Releases](https://github.com/chaojilaokun/earpop/releases) 下载。
- v0.1.x 为开发阶段构建（debug 签名）；正式上架商店前需换成自己的 release 签名。

## 截图

| 首页（设备 + 已添加的耳机） | 控制面板（FreeBuds 6i） | 设置 |
|---|---|---|
| ![首页](docs/screenshots/home.jpg) | ![控制面板](docs/screenshots/panel-control.jpg) | ![设置](docs/screenshots/settings.jpg) |

## 功能

### 所有品牌耳机都能用的「通用弹窗」

- 任何已配对的蓝牙耳机 / 头戴耳机连接手机时，**自动弹出精简弹窗**：耳机名称 + **电量** + **按类型识别的静态图**（头戴式 / 入耳式 / 夹子式；识别不了默认入耳式）。
- 自动加入首页「已添加的耳机」列表，每个耳机一个小框（图、名称、状态、类型、电量），点击可查看详情或移除。
- **电量来源与系统蓝牙页同源**：HFP `+IPHONEACCEV` 上报 + 系统接口（`BluetoothDevice / BluetoothHeadset.getBatteryLevel` 反射，每 15 秒轮询）；设备不报电量时显示「未上报」。
- 通用耳机不提供控制功能（只弹窗 + 电量）；支持华为、荣耀、小米、Redmi、OPPO、vivo、三星、Sony、Bose、Beats、JBL、QCY、Baseus 等任何走标准蓝牙的耳机。

### HUAWEI FreeBuds 6i（完整控制）

- **连接弹窗卡片**：ACL 连接自动弹出；三段电量环；噪声三态（关闭 / 降噪 / 透传）；**长按「降噪」弹出降噪档位小弹窗**（智慧动态 / 轻度 / 均衡 / 深度）；低时延开关；点卡片外空白、右上角 ✕、下滑关闭；上滑进入控制面板；无自动收起计时。
- **控制面板**：顶部与弹窗同一段 3D 转台耳机动画；电量、噪声三态 + 四档、EQ（默认 / 低音增强 / 高音增强 / 清晰人声 + 古典交响 / Hi-Fi 现场 + 自定义 10 段 3 槽）、双击 / 三击 / 长按手势、佩戴检测（自动暂停）、低时延、双设备连接与主机列表（连接 / 断开 / 设为首选 / 刷新）、查找耳机响铃、BLE 开盖过滤扫描、关于与设备信息。
- **后台监听**：前台服务 + 开机 / 应用更新恢复 / 任务划掉后闹钟重启；打开应用自动恢复监听。
- **悬浮窗卡片外观**：在设备页底部 dock「🎨 卡片背景」中设置 —— 默认 / 磨砂 / 透明玻璃 / 自定义 GIF、WebP 动图或静态图片；面板里有「演示弹窗效果」按钮；**卡片之外的页面不做模糊、不做压暗**。
- **应用不出现在最近任务列表**（仍作为前台服务在后台运行）；桌面图标保留。

### 跨生态通用能力（不限于某个品牌）

- 目前 **协议级深度适配** 的是 HUAWEI FreeBuds 6i（完整控制面板）；**其余任意耳机** 走通用接入（自动弹窗 + 电量 + 类型静态图 + 首页小框）。
- 应用逻辑与手机品牌无关：任何 Android 8.0+ 手机均可安装使用；卡片、监听、通知、自启动引导都是标准 Android API。
- **首次启动先要权限**：启动即显示权限引导页（悬浮窗 / 通知 / 蓝牙，必需；电池无限制与自启动为建议），三项必需权限全部授予后才可进入主页。
- **主页不预置设备**：只有真正连接/适配过的耳机才会出现在主页——FreeBuds 6i 需适配（连接过）后出现「已适配设备」入口，其他蓝牙耳机连接后自动加入「已添加的耳机」小框；全新安装显示空状态提示。
- 想贡献更多型号的协议适配，欢迎提交抓包与命令表 PR（参考 `protocol/` 与 `devices/` 的现有结构）。

## 支持的设备

| 设备 | 支持程度 |
|---|---|
| HUAWEI FreeBuds 6i | 完整：弹窗 + 控制面板 + 协议全部功能 |
| 其他蓝牙耳机 / 头戴式耳机（任意品牌） | 精简弹窗（仅电量 + 类型静态图）+ 首页小框 |
| 手机（任意 Android 手机，小米 / Redmi / OPPO / vivo / 一加 / 三星 / 原生 Android 等） | 完整支持（Android 8.0+；在 Redmi 24129RT7CC / Android 17 / HyperOS V816 上完成真机验证） |

## 构建

要求：JDK 17+、Android SDK Platform 35 + Build-Tools 35.0.0。

```powershell
# Windows PowerShell
$env:JAVA_HOME = "<your-jdk>"
$env:ANDROID_HOME = "<your-android-sdk>"

./gradlew :app:assembleDebug          # 产出 app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest :protocol:test :app:ktlint :protocol:ktlint :app:lintDebug
```

- `local.properties` 写入本机 `sdk.dir`（不入库）。
- `gradle/wrapper/gradle-wrapper.properties` 的 distributionUrl 指向腾讯云 Gradle 镜像（`gradle-8.10.2-bin.zip`）；依赖仓库为 Google Maven（`dl.google.com`）+ Maven Central。
- AGP 8.7.3 / Kotlin 2.1.0 / Compose BOM 2024.12.01 / minSdk 26 / targetSdk 35。
- 应用图标与静态耳机图为 PNG / WebP 资源，均在仓库内（`app/src/main/res`）。

## 权限

- `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN`（Android 12+）、`ACCESS_FINE_LOCATION`（旧版扫描）
- `POST_NOTIFICATIONS`（Android 13+，通知兜底）
- `SYSTEM_ALERT_WINDOW`（悬浮窗卡片）
- `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE`（后台监听服务）
- `REQUEST_COMPANION_RUN_IN_BACKGROUND` / `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND`（CDM 关联后后台运行）
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（电池无限制引导）
- `RECEIVE_BOOT_COMPLETED`（开机恢复监听）

## 项目结构

```
app/                      Android 应用（Compose UI、Service、Session、通用耳机、诊断）
  src/main/java/dev/earpop/app/
    MainActivity.kt       首页（设备瓦片 + 已添加的耳机）、设置页、导航、调试入口
    service/              BudsListenerService、PopupPresenter、ListenerControl、BeaconScanner …
    session/              BudsSessionManager / BudsSessionState（FreeBuds 6i 会话与命令）
    generic/              GenericHeadphonesStore + 类型识别（通用蓝牙耳机）
    settings/             DataStore 偏好、卡片外观（CardAppearanceStore）
    ui/                   BudsPopupCard、GenericPopupCard、PanelScreen、CardBackgroundSheet、动图播放 …
protocol/                 Kotlin/JVM 协议模块（可单独测试）
  src/main/kotlin/dev/earpop/protocol/
    frame/ packet/ command/ session/ device/
  src/test/kotlin/        协议单元测试
devices/huawei_freebuds_6i.json   设备档案（命令、方向、回读、出处、verified）
dist/earpop-v0.1.0.apk    当前发布的安装包（与 Release 附件同一文件）
skills/                   vendored chrisbanes/skills（Compose 动画/状态/性能/组件设计，Apache-2.0）
tools/                    素材生成脚本（3D 转台渲染、静态耳机图、图标等）
docs/
  research.md             P0 侦察报告
  capture.md              抓包与标注步骤
  faq-checklist.md        FAQ 对照自查
  p6-lsposed-evaluation.md P6 支线评估
  _research_parts/        参考仓库原始笔记
  screenshots/            README 截图（首页 / 控制面板 / 设置）
```

## 已知限制

- 通用耳机只提供弹窗与电量，无控制功能；电量依赖耳机上报（HFP `+IPHONEACCEV`）或系统接口可读值（隐藏 API 反射，部分 ROM 可能受限），读不到时显示「电量未上报」。
- 滑动手势（2B / 1E / 1F）参考实现布局冲突，暂未实现。
- FreeBuds 6i 的部分协议命令来自公开逆向资料（OpenFreebuds 等），低时延等仅写不读回；详见 `devices/huawei_freebuds_6i.json` 的 `verified` 标记。
- 需要授予悬浮窗、通知、蓝牙权限，并在系统设置中允许自启动 / 关闭省电限制，才能稳定后台弹窗（见应用内「使用说明」）。
- 应用图标与部分耳机图片为 AI 生成 / 3D 渲染素材，仅用于展示；FreeBuds 6i 产品外观来自参考录屏，版权归华为所有。

## 隐私

- 应用不联网、不上传任何数据；所有设置与设备列表只保存在本地应用私有目录（DataStore）。
- 导出的诊断 JSON 在本地生成，序列号会脱敏。

## 致谢与第三方

- [chrisbanes/skills](https://github.com/chrisbanes/skills)（Apache-2.0，vendored 在 `skills/`）
- [three.js](https://threejs.org/) r160（MIT，用于渲染 3D 转台与静态耳机素材）
- [FreeAIPics](https://freeaipics.com/i/16586/headphone-soft-3d-render-space-grey)（头戴式耳机静态图，站点标注个人/商用免费、无需署名）
- 协议参考：OpenFreebuds、LibreBuds、HuaweiPods 等开源项目与抓包资料（见 `docs/research.md`）

## 许可证

[GPL-3.0](LICENSE)
