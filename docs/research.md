# P0 侦察报告：HUAWEI FreeBuds 6i 协议与开源参考

- 项目：earpop（跨生态耳机弹窗），工作区 `D:\Dev\earpop`
- 日期：2026-12-31
- 参考快照：`D:\Dev\earpop-refs\<repo>\<repo>-main`（GitHub zip 快照，无 `.git`；commit 来自 GitHub API，记录在 `D:\Dev\earpop-refs\SOURCES.json`）
- 配套产物：
  - 设备档案初稿：`devices/huawei_freebuds_6i.json`（37 条命令，19 条 `verified:true`）
  - 各仓完整笔记（含 40+ 行命令候选）：`docs/_research_parts/*.md`
  - 抓包方法：`docs/capture.md`

> 引用约定：`Repo@短commit:相对路径:行号`。行号均为本轮 `read` 读到的快照行号。
> 证据等级：**captured_6i** = 参考仓库中标注为 6i 的抓包/官方向量或 6i 专项测试；**setter_captured_6i** = 6i 抓包只覆盖写命令；**code_6i_route** = 6i 路由/驱动装配了该能力但无 6i 抓包；**doc_6i** = 文档声称 6i 支持；**family_capture** = 同族机型抓包；**conflicting** = 参考之间字节布局矛盾。

## 0. 结论速览

1. **6i 现代协议的主证据在 HuaweiPods**（`Nshpiter/HuaweiPods @ 5d78d645`）：有 6i 适配层、6i 实机/官方向量测试、机型专属 ANC 档位映射与 EQ 状态抓包。任务文档只把它列为「按需查」，实际是 P0/P1 的第一来源。
2. **librebuds** 有 `freebuds-6i.json` 档案但只有匹配字段与 `verified:null` 的 battery/anc，无 6i 专属抓包；它是弹窗/小岛/通知/磁贴/小组件/Tasker 广播与协议框架最直接的 UI 参考。
3. **OpenFreebuds** 真正支持 6i（v0.15.0 起）：6i 驱动 = 端口 1 + 14 个共享 handler；提供 4 内置 + 2「伪内置」EQ、长按/滑动/查找等共享实现，且有标注 `Real device dumps (FreeBuds 6i)` 的长按测试。
4. **帧格式统一为**：`5A <len:u16 BE> 00 <service> <command> <TLV...> <crc:u16 BE>`，`len = 1 + service/command/TLV 字节数`，总长 `len + 5`，CRC16/XMODEM（大纲/OpenFreebuds/HyperEars/librebuds 一致）。
5. **SPP 用标准 UUID `00001101-0000-1000-8000-00805F9B34FB` 走 SDP**。任务文档中的私有 UUID `00000000-0000-0000-0009-aabbccddeeff` 在 7 个参考仓库里 0 命中；「固定端口 1」只在 OpenFreebuds 6i profile 出现，HuaweiPods 以 SDP 为主、SDP 失败后探测 1..8，HyperEars 探 1/16。按硬约束不写死通道，JSON 中只记运行时兜底策略。
6. **6i 关键映射**：ANC 四档 智慧动态=03 / 轻度=01 / 均衡=00 / 深度=02；通透 人声=01 / 标准=02（默认 02）；从「关」切入先发子模式 `FF` 过渡。与 Pro 3 的档位编码不同。
7. **低时延只有写证据**（2B/6C），无可靠回读；HuaweiPods 文档明确说明界面显示「最近一次成功写入并重连重发」，6i 在 HyperOS 4 上效果待复测。
8. **手势范围超出 refs 可证实范围**：双击/三击有 6i 实机抓包矩阵；长按有 6i 抓包（通话拒接/无）；滑动存在参考之间的布局冲突；任务文档要求的「上滑/下滑分开」「左耳/右耳各 5 种手势任选 9 类动作」无依据，一律实验/未验证。
9. **EQ**：6i 内置 ID 1/2/3/9（默认/低音增强/高音增强/清晰人声）+ 最多 3 个自定义槽 0x64..0x66（10 段，-60..60，名≤24 字节，写操作码 0x01）；「古典交响 / Hi-Fi 现场」两个预设是 OpenFreebuds 的 fake built-in（写固定 10 段曲线，`verified:false`）。
10. **未发现 6i 的 FDEE 开盖广播样本，也没有 Fast Pair**；开盖提前弹窗只能作为默认关闭的实验开关，主线触发用系统蓝牙连接广播。

## 1. 参考仓库与出处

| 短名 | 仓库 / commit | 许可 | 角色 | 6i 证据强度 |
|---|---|---|---|---|
| HuaweiPods | `Nshpiter/HuaweiPods @ 5d78d64596283b7cc16e3984e26c9856110d02f7` | GPL-3.0 | 6i 协议/映射/测试向量、HyperOS Hook 入口 | **最强**：6i 抓包与官方向量、6i 路由 |
| OpenFreebuds | `melianmiko/OpenFreebuds @ d362277b14e5be3cebcf654e2d97cd1855717f55` | GPL-3.0 | 6i driver（端口 1 + handler 组合）、EQ 与手势共享实现 | 中：handler 装配 + 6i 单测 + 6i 长按抓包 |
| librebuds | `librebuds/librebuds @ 0aa3ef05c72633eb56c6f5d9a3c65abda05c6604` | GPL-3.0 | 协议框架、test-vectors、弹窗/小岛/通知/磁贴/小组件/Tasker | 弱：6i 档案仅匹配 + verified:null |
| HyperEars | `silverpoetry/HyperEars @ 3bf2eb240d56b574a594288d548f5ab9d6c2871c` | GPL-3.0 | 严格的 0x5A 编解码/流式分帧/CRC 测试向量、适配器分层 | 无 6i 专属条目 |
| librePods | `librepods-org/librepods @ 89356c08cea3db0b6b54792d9329d09a87cc85fa` | GPL-3.0 | 弹窗与小岛 UI 来源（Apple AACP，无华为协议） | 无 |
| OpenFreebuds 对照 | （同上） | | | |
| TWS-Pods-PC | `Zhaoyi-ya/TWS-Pods-PC @ 3350f424c1ab69c4bc6cff92dd7b603fb0025db2`（已归档） | GPL-3.0 | FreeBuds 3 时代 0x5A 移植、HFP AT 电量 | 仅 FreeBuds 3 |
| orchestra | `thelok1s/orchestra @ 606a3be40cfbc305e825e92b86830e0e5af2214b` | GPL-3.0 | 每机型一份 JSON manifest 的 schema 与加载/门控（无华为条目） | 无华为协议 |

各 warehouse 的 GitHub API 元数据（branch、commit 日期、license、归档状态）在 `D:\Dev\earpop-refs\SOURCES.json`。

## 2. 各仓库协议入口文件

- **HuaweiPods**（`app/src/main/java/moe/chenxy/huaweipods/pods/`）
  - 机型能力：`DeviceCapabilities.kt:118-129`（6i：ANC/通透/状态回读/离散档位/RFCOMM 电量/手势/低时延/充电盒；无 `usesReportedEarbudAvailability`、无 `supportsAncDirectionDial`）
  - 链路：`HuaweiL2capAncController.kt`（RFCOMM 连接与请求队列，类名沿用 L2CAP 但实际 SPP；`SPP_UUID` 见 `:36`，连接候选见 `:549-569`）
  - 帧解析：`HuaweiRfcommResponseParser.kt:184-219`（分帧、TLV、电量/ANC/手势解析）
  - 命令编码：`HuaweiAncPackets.kt`、`HuaweiGestureController.kt`、`HuaweiEqualizerCodec.kt`、`HuaweiLowLatencyController.kt`、`HuaweiFreeBuds7Controller.kt:171-236`（音质优先/双连接/低时延等 setting 帧）
  - 6i 映射：`HuaweiAncLevelProfile.kt:12-28,94-114`；`HuaweiGestureController.kt:585-753,780-873`；`HuaweiEqualizerCodec.kt:56-145`
  - system 挂载：`hook/HookEntry.kt:16-26,52-65`、`hook/SettingsHeadsetHook.kt`、`hook/MiBluetoothToastHook.kt`、`hook/BluetoothUpstreamHeadsetHook.kt`、`hook/milink/MiLinkServiceHook.kt`
- **OpenFreebuds**（`openfreebuds/driver/huawei/`）
  - 6i 装配：`driver/per_model/buds_6i.py:5-33`
  - 帧：`package.py:25-152`；CRC：`utils.py:7-34`；SPP 接收：`driver/generic.py:11-19,128-136`
  - 命令常量：`constants/spp_commands.py:1-21`
  - 核心 handler：`handler/anc.py`、`handler/battery.py`、`handler/config_equalizer.py`、`handler/abstract/multi_tap.py`、`handler/action_long_tap_split.py`、`handler/action_swipe_gesture.py`、`handler/config_auto_pause.py`、`handler/find_earbuds_v2.py`、`handler/low_latency.py`、`handler/dual_connect/handler.py`
  - 6i 单测与抓包：`test/test_buds6i.py`、`test/test_gestures.py:135-171`（标注 Real device dumps (FreeBuds 6i)）
- **librebuds**（`android/protocol/src/main/kotlin/io/github/librebuds/protocol/`）
  - 帧：`frame/LinkFrame.kt:3-25`、`frame/Crc16.kt:3-23`、`frame/FrameReassembler.kt:15-110`
  - 应用层：`Packet.kt:7-30`、`tlv/Tlv.kt`、`command/*.kt`、`profile/Profiles.kt`、`profile/FeatureProfile.kt`、`profile/AncProfile.kt`
  - 档案与向量：`profiles/freebuds-6i.json:1-25`、`test-vectors/README.md:3-28`、`test-vectors/round2/`、`test-vectors/beacon/fdee-round2.jsonl`
  - App：`bt/RfcommLinkFactory.kt`、`session/DeviceSession.kt`、`session/BudsController.kt`、`popup/*`、`overlay/IslandWindow.kt`、`service/BudsService.kt`、`qs/`、`widget/`、`automation/`
- **HyperEars**：`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:1-269`、`protocol/.../HuaweiFreebudsSppCodecTest.kt`、`integration/.../HuaweiFreebudsProtocolAdapter.kt`、`integration/.../HuaweiFreebudsPro3Adapter.kt`
- **TWS-Pods-PC**：`huawei/PROTOCOL.md:1-58`、`huawei/huawei_protocol.py:40-117`、`huawei/transport.py:204-245`
- **librePods**：无华为协议；UI 组件见 `docs/_research_parts/hyper_librepods.md`（弹窗/小岛为 View+XML，设置页为 Compose，Apple 数据模型强耦合）
- **orchestra**：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java`（schema v3/v4）、`IndexStore.java`、`ControlEngine.java:260-286`、`ManifestRepository.java`

## 3. 6i 身份与设备档案

- modelId `000153`、productId `ZAAK`、蓝牙名 `HUAWEI FreeBuds 6i`；别名归一化 `huaweifreebuds6i` / `freebuds6i`。
  - `librebuds@0aa3ef05:profiles/freebuds-6i.json:4-15`；`HuaweiPods@5d78d645:app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:118-129`、`HuaweiDeviceInfoRoutePolicy.kt:13-16`
- librebuds 对 6i 只声明 `battery` / `anc` 且 `verified:null`，README 把它列在 “Other models with basic support (expected to work)”：`librebuds@0aa3ef05:profiles/freebuds-6i.json:17-24`、`README.md:88-96`。
- 配色（天际白/流光紫/幻夜黑）与协议值映射：refs 中无 6i 条目，需实机 `01/07` 回包 TLV25/subModelId 确认；素材必须自绘。
- schema 6i 档案取舍：
  - `capabilities` 用对象 + `status`（verified / experimental / unsupported）/ `evidence` 表达；
  - `commands` 每条带 `command`、`payload`、`direction`、`readback`、`source`、`verified`、`evidence`、`notes`；
  - 值映射（ANC/EQ/手势）按机型放 profile，不进全局枚举——HuaweiPods 用注释与路由强制这一点（`HuaweiAncLevelProfile.kt:3-5`、`HuaweiGestureController.kt:629-649`）。

## 4. 传输与帧格式（定稿依据）

```
5A | LEN_HI LEN_LO | 00 | SERVICE | COMMAND | TLV* | CRC_HI CRC_LO
LEN = 1 (flag) + 1 (service) + 1 (command) + Σ(1 type + 1 length + value)
总长 = LEN + 5（TLV 截止到 总长-2）
TLV = type:u8, length:u8, value[length]
CRC = CRC-16/XMODEM(poly 0x1021, init 0, 无反射, 无最终异或) over [0, total-2)
```

- 一致性来源：`librebuds@0aa3ef05:.../frame/LinkFrame.kt:3-25`（注释写明大端 u16 length=payload+1、flag、CRC 大端）、`OpenFreebuds@d362277b:openfreebuds/driver/huawei/package.py:99-115`、`HyperEars@3bf2eb24:.../HuaweiFreebudsSppCodec.kt:109-145`、`HuaweiPods@5d78d645:.../HuaweiRfcommResponseParser.kt:184-219`（IDLE 边界 5+len）。
- CRC 标准向量：ASCII `123456789` → `0x31C3`（`HyperEars .../HuaweiFreebudsSppCodecTest.kt:253-257`）。
- 帧例（6i 电量查询）：`5A 00 09 00 01 08 01 00 02 00 03 00 FB B9`。
- 分帧：`len` 为 0 或 `total>4096` 重同步（HyperEars 规则 `len<4` 丢帧）；多帧粘包需按 `len+5` 切；分片 flag=1/2/3 见 librebuds `FrameReassembler.kt:68-89`（6i 文档只确认 flag=0 单帧）。
- 连接：`BluetoothDevice.createRfcommSocketToServiceRecord(SPP_UUID)`（librebuds `RfcommLinkFactory.kt:13-25`）；HuaweiPods 在 SDP 失败后按 `[secure SPP, insecure SPP, SDP 候选 UUID, 隐藏通道 1..8]` 尝试（`HuaweiL2capAncController.kt:549-569`）。OpenFreebuds 6i 直接 `_spp_service_port = 1`（`buds_6i.py:11`）是桌面端做法，不照搬。

## 5. 命令表草案（功能视图）

完整字段（payload/模板/回包布局/行号）见 `devices/huawei_freebuds_6i.json`。下表「帧例」均为参考仓库原样十六进制。

### 5.1 电量与噪声控制（6i 已验证）

| 功能 | command | 帧例 | 回读/说明 | 证据 |
|---|---|---|---|---|
| 电量查询 | 01/08 | `5A0009000108010002000300FBB9` | TLV02=[左,右,仓]；TLV03=充电标志；6i 忽略 TLV05，0%=不可用 | `HuaweiPods .../HuaweiAncPacketsTest.kt`、`HuaweiRfcommResponseParserTest.kt:153-166,212-247` |
| 设备信息 | 01/07 | `5A00210001070100...19 00 DFF3` | 固件/序列号/SKU/modelId | 家族向量（`HuaweiAncPacketsTest.kt:256-270`） |
| 噪声状态读 | 2B/2A | `5A0005002B2A0100427E` | TLV01 长 2 = `[subMode, mode]`；7 条 6i 回包向量 | `HuaweiRfcommResponseParserTest.kt:249-264,292-309` |
| 关闭 | 2B/04 | `5A0007002B0401020000D22D` | TLV01=`00 00` | `HuaweiAncPacketsTest.kt:77-87` |
| 关→降噪过渡 | 2B/04 | `5A0007002B04010201FFFFEC` | `[01 FF]`，FF 仅过渡 | `HuaweiAncPacketsTest.kt:226-254` |
| 关→通透过渡 | 2B/04 | `5A0007002B04010202FFAABF` | `[02 FF]` | 同上 |
| 降噪·智慧动态 | 2B/04 | `5A0007002B0401020103D17F` | 档位字节 03 | `HuaweiAncPacketsTest.kt:288-305`；`HuaweiAncLevelProfile.kt:12-21` |
| 降噪·轻度 / 均衡 / 深度 | 2B/04 | `…0101F13D` / `…0100E11C` / `…0102C15E` | 档位 01 / 00 / 02 | 同上 |
| 通透·标准 / 人声 | 2B/04 | `5A0007002B0401020202940D` / `…0201A46E` | 子模式 02 / 01 | `HuaweiAncPacketsTest.kt:345-397` |

> 写入模式帧固定为 `2B 04 | 01 02 | mode | sub`。OpenFreebuds 的 `w_cancel_lvl/w_cancel_dynamic/w_voice_boost` 开关（`handler/anc.py:35-59`）解释了 6i 档位与通透人声为何存在。注意 OpenFreebuds 接收侧未开启 CRC 校验（`package.py:122-134`），本项目必须校验。

> 向量陷阱（P1 实测发现）：HuaweiPods 的部分 6i 测试帧是改过字段但没有重算 CRC 的合成帧，例如 `HuaweiRfcommResponseParserTest.kt:227`（左耳 0% 用例，末尾 CRC 写成 `0000`）与 `:240`（latest 电量帧，同样 `0000`）。这些字节能通过华为 App 那种不校验 CRC 的解析器，但严格解码必须拒绝。`protocol` 的单元测试只采用 CRC 有效的官方抓包（`:155`、`:214`），0%/充电等分支用自建 `Packet` + 编码器生成合法帧测试；`:214` 的 `03` 字段为 `00 00 01`，即充电盒处于充电中。

### 5.2 音效（EQ）

| 功能 | command | 布局 | 证据 |
|---|---|---|---|
| 状态读 | 2B/4A | 请求 `2B4A0200`（帧 `5A0005002B4A02008C46`）；回包 TLV01 supported、02 selectedId、03 内置列表、05 段数=10、06 当前曲线、07 名称、08 自定义槽×36B | `HuaweiEqualizerCodec.kt:21-54`；6i 状态向量 `HuaweiEqualizerCodecTest.kt:11-26,137-144` |
| 内置预设 | 2B/49 | `2B49 0101 <id>`；id 01 默认 / 02 低音 / 03 高音 / 09 清晰人声；帧例 `5A0006002B490101012F1A` 等 4 条 | `HuaweiEqualizerCodecTest.kt:55-79` |
| 自定义写 | 2B/49 | `2B49 | 0101 slot | 0201 0A | 0501 01 | 030A <10 gains> | 04 <len> <utf8>`；slot 64..66；gains -60..60；名称≤24B（HuaweiPods 放宽到 32B） | `HuaweiEqualizerCodec.kt:64-93,136-145`；`HuaweiEqualizerCodecTest.kt:28-53`（整帧例） |
| 古典交响 / Hi-Fi 现场 | 2B/49（自定义曲线） | OpenFreebuds `FAKE_BUILT_IN_PRESETS`：id 200 曲线 `[15,15,10,-5,15,25,15,-5,50,45]`；id 201 曲线 `[-5,20,30,10,0,0,-25,-10,10,0]` | `OpenFreebuds .../config_equalizer.py:9-24,191-257`（**非 6i 抓包，实验**） |
| 写后确认 | 2B/4A | 写后 250ms 重读，比对 selectedId/增益/名称 | `HuaweiSharedControlHost.kt:235-245`、`HuaweiSharedControlPolicy.kt:86-93` |

### 5.3 手势

| 手势 | 读 command | 写 command | 帧布局 | 6i 动作 | 证据 |
|---|---|---|---|---|---|
| 双击 | 01/20 | 01/1F | `01 1F <side> 01 <action>`；side 01 左 / 02 右 | 01 播放/暂停、02 下一首 | 实机矩阵：`HuaweiGestureControllerTest.kt:394-427`（`5A000600011F01010203C1`、`…011F0201016AF2`） |
| 三击 | 01/26 | 01/25 | 同上 | 02 下一首、07 上一首、FF 无 | 同上（`5A00060001250101071726`、`…01250201021ED3`）；三击播放/暂停被拒（测试 123-137） |
| 长按 | 2B/17 | 2B/16 | `2B 16 <type> 01 <action>`，type 01 左 / 02 右 / 04 通话中 | 左右：0A 噪声循环、00 语音助手（参考冲突）、FF 无；通话：00 接听/拒接、FF 无 | OpenFreebuds `test/test_gestures.py:135-171`（标注 6i 实机 dump：`5A0007002B170100020030A7`、`5A0006002B16040100751E`、`…0401FF6BEE`、`…2B160601001B7E`） |
| 滑动 | 2B/1F | 2B/1E | **参考冲突**：HuaweiPods `2B1E<side>01<action>`（00 音量、01 曲目、FF 无）；OpenFreebuds `2B1E0101<v>0201<v>`（仅 00 音量、FF 关） | 未定 | `HuaweiGestureController.kt:115-130,722-753`；`action_swipe_gesture.py:19-47` |

- 6i 通用查询帧：`01/20` `5A000700012001000200E897`、`01/26` `5A0007000126010002002512`、`2B/1F` `5A0007002B1F01000200328A`（`HuaweiGestureController.kt:21-24,305-326`）。
- 结论：P2 手势先做双击/三击（有抓包矩阵）；长按左右耳与通话项标实验并优先验证通话拒接（有 6i dump）；滑动布局需抓包裁决，默认关闭。
- 任务文档的「上滑/下滑分开」「音量加/减」「接听/挂断/拒接」「位置每耳 5 项」与上述动作表不一致：按未验证项处理，不写进已验证能力。

### 5.4 其余控制（参数/回读/证据）

| 功能 | command | 请求/写入 | 回读 | 证据 |
|---|---|---|---|---|
| 低时延 | 2B/6C | `2B6C 0101 00/01`；帧 `5A0006002B6C010100B430` / `…010101A411` | **无可靠回读**；保存最近成功写入并重连重发 | `HuaweiLowLatencyControllerTest.kt:22-54`；`README.md:111`、`docs/support/index.md:57` |
| 佩戴检测（自动暂停） | 2B/11 读 / 2B/10 写 | 读 `2B110100`（帧 `5A0005002B110100772A` 为华为设置表通用）；写 `2B10 0101 <0/1>`（`5A0006002B10010100B977` / `…0101A956`） | 读 TLV01 | OpenFreebuds `config_auto_pause.py:19-33` + `buds_6i.py:21`；HuaweiPods `HuaweiFreeBuds7Controller.kt:185`（通用） |
| 查找响铃/停止 | 2B/5D | `2B5D 0102 <side> <state>`，side 0 左/1 右，state 0 响/1 停 | `2B/5E` 查 TLV2=[side, 0 响 / 1 不响] | OpenFreebuds `find_earbuds_v2.py:9-75`（6i 装配）；librebuds `FindEarbuds.kt` |
| 双设备开关 | 2B/2F 读 / 2B/2E 写 | `5A0005002B2F0100A98E`；`5A0006002B2E01010037C4` / `…01010127E5` | 读回 TLV1 | HuaweiPods README 6i 能力行（`README.md:45`）；帧与 7 系共用 |
| 双设备列表枚举 | 2B/31 | 读 TLV1 | TLV2 count / 3 index / 4 MAC（低字节在前）/ 5 连接码 / 7 preferred / 8 autoConnect / 9 名称 | librebuds `Multipoint.kt:9-31,67-105`（**仅 family 向量，6i 未验证**） |
| 首选主机 / 主机操作 | 2B/32 / 2B/33 | TLV1=MAC / TLV(action)=MAC | 靠 2B/31 枚举确认 | 同上，6i 未验证 |
| 音质优先 | 2B/A3 读 / 2B/A2 写 | 读按空值 TLV：`5A0005002BA30100E7B5`；写 `5A0006002BA2010100A5CE` / `…0101B5EF` | 读回 TLV2 | HuaweiPods README 6i 能力行；**注意** HuaweiPods 源码查询帧为 `…2BA30101F794`（TLV 声明长度 1 无值字节），与 librebuds 空值读请求不一致，待抓包裁决 |
| 佩戴/在仓状态 | 2B/25 | `2B2501000200` | TLV1 左佩戴、TLV2 右佩戴；TLV3/4 在仓 | librebuds `WearDetection.kt:16-43`；OpenFreebuds 6i 默认不读（`state_in_ear.py:18,26-31`） |

## 6. 6i 与 Pro 3 / Pro 4 的已知差异（均为 refs 可证实项）

| 维度 | 6i | Pro 3 | Pro 4 | 出处 |
|---|---|---|---|---|
| modelId | 000153 | 000149 | 000157 | `DeviceCapabilities.kt`、`DeviceInfoRoutePolicy.kt` |
| ANC 四档编码 | 智慧动态 03 / 轻度 01 / 均衡 00 / 深度 02 | 动态 01 / 轻度 00 / 均衡 02 / 深度 03 | 无四档（仅开关两态） | `HuaweiAncLevelProfile.kt:12-28`；`HuaweiAncPacketsTest.kt:307-322`；Pro4 能力 `DeviceCapabilities.kt:154-160` |
| 通透子模式 | 01 人声 / 02 标准，默认 02 | FF / 01，默认 FF | 不支持通透/状态回读 | `HuaweiAncLevelProfile.kt:94-114`；`HuaweiAncPacketsTest.kt:345-397,272-285` |
| ANC 状态回读 | 有（7 条抓包向量） | 有 | 无 | `HuaweiRfcommResponseParserTest.kt:249-264`；`HuaweiAncPacketsTest.kt:272-285` |
| 电量 | RFCOMM 01/08；忽略 TLV05 | RFCOMM | RFCOMM | `HuaweiRfcommResponseParserTest.kt:153-209,212-247` |
| 低时延 | 2B/6C 写；无可靠回读 | 2B/6C 写 | 无此能力标记 | `HuaweiLowLatencyControllerTest.kt:34-54`；`DeviceCapabilities.kt:142-160` |
| 手势 | 双击/三击（抓包矩阵）、长按通话拒接（6i dump）、滑动有冲突 | 另有捏合、滑动音量开关、长按专属码 | 无手势配置 | `HuaweiGestureControllerTest.kt:394-427`；`test_gestures.py:135-171`；`DeviceCapabilities.kt:154-160` |
| EQ | 内置 1/2/3/9 + 10 段自定义槽 64..66，op 01 | 不在 EQ 状态读/内置音效白名单 | 同左 | `HuaweiEqualizerCodecTest.kt:11-79,136-145`；`HuaweiEqualizerCodec.kt:102-134` |
| 音质优先/双设备 | README 声明支持并可回读 | 未在能力表 | 未在能力表 | `README.md:45-49` |
| 旧 2B/08 九档 | 不支持（direction dial=false） | — | — | `HuaweiAncPacketsTest.kt:174-183` |

其他参考口径：librebuds 对 Pro 4 有 EQ 扩展预设 200=symphony、201=hifi_live（`profiles/freebuds-pro-4.json:110-135`），与 OpenFreebuds 的 fake built-in 曲线一致；但这属于 Pro 4 档案，不当作 6i 内置 ID。

## 7. 不能照搬的内容与原因

1. **Pro 3 / Pro 4 / FreeBuds 3 / FreeBuds 6 的档位、预设码、动作码、通道结论**不能塞进 6i：ANC 映射相反（`HuaweiAncLevelProfile.kt:12-28`）；Pro 4 无 ANC 回读；FreeBuds 3 固定 11 字节 `2B/08` 九档与 HFP AT 电量（`TWS-Pods-PC huawei/PROTOCOL.md:13-58`）。
2. **任务文档里的私有 SPP UUID**：refs 0 命中，不能写进 transport；以标准 SPP UUID 走 SDP 为准，通道探测只作兜底（`HuaweiPods .../HuaweiL2capAncController.kt:549-569`）。
3. **librebuds 的 6i 档案不能扩写成「已验证」**：它的 battery/anc 是 `verified:null`，且 `anc.modes` 缺失时的三模式是代码回退，不是硬件结论（`AncProfile.kt:10-22`）。
4. **OpenFreebuds 桌面端直接端口 1、接收不校验 CRC**：不能照搬到 Android；但 handler 级命令布局可参考（`buds_6i.py:11`、`package.py:122-134`）。
5. **HuaweiPods 的 LSPosed 注入代码与资源不进主线**；P6 只出评估报告（`HookEntry.kt:52-65`、`SettingsHeadsetHook.kt`、`MiBluetoothToastHook.kt`）。
6. **GPL-3.0 与素材**：librebuds / librePods 的弹窗窗口与布局来自 LibrePods（GPL-3.0，保留版权声明，`librebuds NOTICE:10-20`、`popup_window.xml:1-3`）；Inter 字体 OFL、Material Symbols Apache-2.0；`popup_*.mp4` 与 `*_freebuds_*.webp` 许可未覆盖，**不搬运**；华为官方图片/动画/字体一律不抓（硬约束 3）。本项目的耳机/充电盒图用 Compose Canvas / VectorDrawable 自绘三配色。
7. **6i 的「古典交响 / Hi-Fi 现场」** 不是内置 ID：OpenFreebuds 的 fake built-in 实现是写固定曲线，若照做必须以实验项对待并先验证 `2B/49` 能否写入 200/201 或复用自定义槽。
8. **6i 长按的语音助手动作**：OpenFreebuds 6i 默认不开放（`action_long_tap_split.py:40-60` + `buds_6i.py:19` 未传 `w_assistant`）；HuaweiPods 代码路径开放（`HuaweiGestureController.kt:830-838`）。冲突未解前只标实验。
9. **BLE 开盖广播**：librebuds 只解 `0xFDEE` 服务数据的两种布局（`FdeeBeacon.kt:70-100,112-224`），6i 无样本；不要假设 6i 广播格式或默认开启扫描。

## 8. 仍待实机确认的清单（进入 P1/P2 前）

- [x] 6i 的 RFCOMM 实际可达通道：真机（Redmi 24129RT7CC / Android 17 / HyperOS V816，2026-12-31）用标准 SPP UUID 经 SDP 连接成功；`dumpsys bluetooth_manager` 记录 `RFCOMM Connection opened : ...:3a:b6 handle:25 scn:1 dlci:2 mtu:990` → SCN=1（SDP 解析所得，未写死）。secure 需求未单独对比（只测了安全 socket）。
- [ ] `2B/A3` 查询的正确 TLV（`2BA30100` vs `2BA30101`）。
- [ ] 滑动（2B/1E、2B/1F）的 TLV 布局与可用动作集。
- [ ] 长按左右耳是否可选语音助手；`2B/16` 左右耳帧的回读形态。
- [ ] 自定义 EQ 槽 0x64..0x66 的写操作码 0x01、名称长度上限（24 vs 32）、古典交响/Hi-Fi 现场如何落地。
- [ ] 低时延写入后的真实效果；是否可选用 `2B/6C` 读 TLV2 做探测（预期不可靠）。
- [ ] 双设备：`2B/2F` 开关回读、`2B/31/32/33` 列表/切换 6i 是否支持。
- [ ] 佩戴检测 `2B/10/11` 与在仓状态 `2B/25` 的 6i 回包。
- [ ] 配色来源：真机 01/07 回包 TLV25 = 0x07（色彩子型号），0x07 对应天际白/流光紫/幻夜黑中的哪一个尚未与官方 App 对照确认；开盖广播是否存在于 0xFDEE 或其他厂商自定义服务未确认。
- [ ] 被其他设备占用时 6i SPP 连接失败的具体错误（用于「接管」提示的判定）。
- [ ] `01/27` 主动推送在 6i 上的字段（是否也含 TLV05）。

抓包步骤见 `docs/capture.md`（HCI 日志 → btsnoop → Wireshark RFCOMM 过滤 → 按命令标注）。

## 9. 对 P1 的落地建议

- `:protocol` 用 HuaweiPods + HyperEars 的编解码思路重写（不复制代码）：`FrameCodec`（encode/decode/流式 reassembler，严格校验 CRC/长度/TLV 边界）、`Tlv`、`Crc16`、`Command` 常量与各 codec。
- 测试向量直接转写本报告中 6i 的抓包帧（电量、7 条 ANC 状态、ANC 写入、手势矩阵、长按、EQ 状态），共约 20 条；再补充 librebuds test-vectors 中同族帧作为回归参考（仅 `any` / 明确非 6i 映射的，不混入 6i 预期值）。
- 请求队列：单飞、按 service/command 配对、超时 2~3s、读回校验与回滚；低时延单独走「desired state + 写出确认」策略。
- 环境：本机有 adb 但无设备连接；有 JDK 21（`C:\Users\Administrator\.dsh\plugins\rea-bundle\vendor\jdk`），无 Android SDK / gradle。P1 先做纯 Kotlin/JVM 的 `:protocol` 模块（下载 Gradle wrapper + Kotlin 插件即可），Android 模块待 SDK 就绪。

## 10. 参考链接

- https://github.com/Nshpiter/HuaweiPods
- https://github.com/melianmiko/OpenFreebuds
- https://github.com/librebuds/librebuds
- https://github.com/silverpoetry/HyperEars
- https://github.com/librepods-org/librepods
- https://github.com/Zhaoyi-ya/TWS-Pods-PC
- https://github.com/thelok1s/orchestra
