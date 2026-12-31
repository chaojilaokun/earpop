# librebuds 只读侦察笔记（面向「跨生态耳机弹窗」P0）

- 参考仓库：`D:\Dev\earpop-refs\librebuds\librebuds-main`（只读，未改动；目录内无 `.git`，为 `librebuds-main` 解包快照）
- 来源 commit（任务给定）：`0aa3ef05c72633eb56c6f5d9a3c65abda05c6604`（librebuds/librebuds）
- 约定：下文所有 `路径:行号` 均相对参考仓库根；行号为 read 工具读到的真实行号。字节/取值均照抄源码，不推演。
- 代码许可：GPL-3.0（`LICENSE`；`README.md:361-362`），Android 13+（`README.md:13`）。

---

## 0. 结论速览（先看这 8 条）

1. **有 FreeBuds 6i 档案**，但只有匹配字段 + 两个 `verified:null` 的能力：`profiles/freebuds-6i.json:1-25`。它被 README 归入「basic support（battery and noise control，expected to work）」：`README.md:88-96`、`README.md:95`。
2. **全仓库没有 6i 专属协议数据/测试向量**：对 `000153|ZAAK|6i` 的全仓检索仅命中 `README.md:95` 与 `profiles/freebuds-6i.json` 的 7 行；`test-vectors/` 下无 `freebuds-6i` 模型行（见 §4 统计）。
3. 6i 的 `art` 是 `"generic"`，没有专属配色、渲染或弹窗视频条目：`profiles/freebuds-6i.json:16`、`android/app/src/main/java/io/github/librebuds/ui/components/ColourVariants.kt:29-31`（仅 8 个型号有配色表）、`android/app/src/main/java/io/github/librebuds/ui/components/ProductArt.kt:29-78`（无 6i override）、`android/app/src/main/java/io/github/librebuds/popup/PopupVideos.kt:13-22`（无 6i 视频）。
4. 6i 的低时延/手势/EQ/查找/佩戴/双连接/语音语言 **均未在档案中列出**，因此 App 对这些项**不会发起探测、读取，UI 也不显示**（由 `profile.supports` 控制：`android/app/src/main/java/io/github/librebuds/session/BudsController.kt:250-288`、`android/app/src/main/java/io/github/librebuds/ui/model/SettingsModel.kt:132-160`）。
5. 6i 的 `anc` 只写了 `verified:null`、**没有 `modes` 字段**；`ancModes()` 对「缺少 modes」的档案**默认返回 off/cancellation/awareness 三种模式**，但 `cancellationLevels()` / `awarenessModes()` 因缺少数组而为空：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/profile/AncProfile.kt:10-22`、`:29-33`、`android/protocol/src/main/kotlin/io/github/librebuds/protocol/profile/FeatureProfile.kt:34-44`。这是「回退逻辑」，不是 6i 真机验证结论。
6. 协议层：SPP/RFCOMM 用固定 SPP UUID 走 SDP（`createRfcommSocketToServiceRecord`），**没有硬编码 RFCOMM channel 号**：`android/app/src/main/java/io/github/librebuds/bt/RfcommLinkFactory.kt:13-25`、`:44-46`；链接帧为 `0x5A + BE u16(len=payload+1) + flag + payload + CRC16/XMODEM(BE)`：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/frame/LinkFrame.kt:3-25`；CRC 实现在 `android/protocol/src/main/kotlin/io/github/librebuds/protocol/frame/Crc16.kt:3-23`；分片重组在 `android/protocol/src/main/kotlin/io/github/librebuds/protocol/frame/FrameReassembler.kt:15-110`。
7. 开盖弹窗数据源是 BLE 服务数据 UUID `0xFDEE`（不是 Fast Pair）：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/beacon/FdeeBeacon.kt:70-100`、`android/app/src/main/java/io/github/librebuds/beacon/BeaconScanner.kt:56-78`。全仓 grep `Fast Pair/fastpair/FastPair` **零命中**。
8. 6i 是否真有 FDEE 开盖广播、其 compact/close-range 帧长什么样、是否支持 2B/6C 低时延回读等，**参考仓库没有 6i 证据**，必须真机抓包/探测。

---

## 1. profiles 目录（40 个 JSON）与 6i 档案

### 1.1 档案 Schema（`Profiles.kt`）

- `Match(sku, modelId, productId, btName)` 四个字符串列表，均有默认空列表：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/profile/Profiles.kt:8-14`。
- `Profile(id, name, match, art="generic", capabilities: Map<String, JsonObject>)`：`Profiles.kt:16-24`。
- `supports(capability)` = key 是否在 capabilities 里：`Profiles.kt:25`。
- `verifiedOn(capability)` = capability 对象的 `verified` 为字符串才返回值，否则 null（表示「实验性」）：`Profiles.kt:27-29`；UI 把所有无 verified 日期且被列出的 capability 标为 experimental：`android/app/src/main/java/io/github/librebuds/ui/model/SettingsModel.kt:89`、`:160`；README 说明：`README.md:71-72`、`README.md:313-314`。
- 匹配优先级：SKU → beacon modelId → btName（btName 用户可改，放最后）：`Profiles.kt:33-39`；匹配不到返回 `GENERIC`（只含空 battery/anc）：`Profiles.kt:46-50`。
- 档案 JSON 以 `includeUnknownKeys` 忽略未知键的方式反序列化：`Profiles.kt:44`、`:52-53`。

### 1.2 FreeBuds 6i 档案全文逐字段

文件 `profiles/freebuds-6i.json`（共 25 行）：

| 字段 | 值 | 行号 |
|---|---|---|
| `id` | `freebuds-6i` | `profiles/freebuds-6i.json:2` |
| `name` | `FreeBuds 6i` | `profiles/freebuds-6i.json:3` |
| `match.sku` | `[]` | `profiles/freebuds-6i.json:5` |
| `match.modelId` | `["000153"]` | `profiles/freebuds-6i.json:6-8` |
| `match.productId` | `["ZAAK"]` | `profiles/freebuds-6i.json:9-11` |
| `match.btName` | `["HUAWEI FreeBuds 6i"]` | `profiles/freebuds-6i.json:12-14` |
| `art` | `generic` | `profiles/freebuds-6i.json:16` |
| `capabilities.battery` | `{"verified": null}` | `profiles/freebuds-6i.json:18-20` |
| `capabilities.anc` | `{"verified": null}` | `profiles/freebuds-6i.json:21-23` |

**没有**：`anc.modes`、`cancellationLevels`、`awarenessModes`、`gestures`、`equalizer`、`lowLatency`、`multipoint`、`language`、`wear`、`findEarbuds`、`soundQuality`、`caseTone`、`batteryCycles`、`singleBudAnc`、`dropDetection`、`adaptiveVolume`、`headControl`、`pickupMode`、`spatialAudio`、`pinch` 等（文件到 25 行结束）。

说明：`match.modelId`/`productId` 同时被设备信息（`DeviceInfo.modelId/sku`）与 FDEE beacon 的 modelId 匹配使用（`Profiles.kt:34-37`、`android/app/src/main/java/io/github/librebuds/beacon/PopupRules.kt:73-78`）；6i 的 `000153` 只是档案键，不代表仓库里有对应的 6i beacon 样本。

### 1.3 其他华为 FreeBuds 的可参考档案（同类字段已在这些档案中出现）

- **FreeBuds 6**（最接近 6i 的已验证型号，但注意是 6 不是 6i）：`profiles/freebuds-6.json:1-201`
  - match: sku `BTFT0020`、modelId `000155/000161`、productId `ZAAL/ZAAQ`、btName `HUAWEI FreeBuds 6`（`:4-19`）；art `round`（`:20`）。
  - anc: modes `off/cancellation`、cancellationLevels `[3,1,0]`（`:25-36`）；wear（`:37-39`）；gestures 双/三击、长按、滑动选项表（`:40-85`）；equalizer presets/offered/custom/extended（`:86-144`）；lowLatency（`:145-147`）；soundQuality options `0 connectivity/1 quality`（`:148-154`）；multipoint（`:155-157`）；language（`:158-160`）；singleBudAnc、dropDetection、adaptiveVolume、headControl actions（`:161-177`）；findEarbuds、restReminder、pickupMode（`:178-186`）；languageWrite、spatialAudio(headTracking true)、caseTone、batteryCycles 均 `verified:null`（`:187-199`）。
- **FreeBuds Pro 3**：`profiles/freebuds-pro-3.json:1-210`。anc 含 `off/cancellation/awareness`、cancellationLevels `[3,1,0,2]`、awarenessModes `[2,1]`（`:23-40`）；gestures 含 longPress/noiseCycle/swipe（`:44-71`）；EQ（`:72-128`）；lowLatency、soundQuality、multipoint、language（`:129-144`）；pinch 5 个 slot（`:145-189`）；findEarbuds/restReminder/pickupMode（`:190-198`）；languageWrite/spatialAudio/caseTone `verified:null`（`:199-208`）。
- **FreeBuds Pro 4**：`profiles/freebuds-pro-4.json:1-232`。与 Pro 3 类似，且 headControl（`:198-205`）、earTip（`:206-208`）；batteryCycles（`:228-230`）。
- **FreeBuds Pro 5**：`profiles/freebuds-pro-5.json:1-246`（anc 含 awarenessLevel true、cancellationLevelNames、aiConversation 等）。
- **FreeBuds 5 / 4 / 5i / 7i / A1 / Neo / SE 3** 也各有档案；其中 5i/7i 与 6i 一样只有 battery/anc + verified:null（`profiles/freebuds-5i.json:1-27`、`profiles/freebuds-7i.json:1-25`），A1/SE 3 只有 battery/gestures/equalizer/lowLatency（如 `profiles/freebuds-se-3.json`）。全目录 capability 出现次数（脚本统计）：battery 40、anc 37、gestures 10、equalizer 10、wear 8、lowLatency 8、findEarbuds 7、multipoint 7、restReminder 7、language/languageWrite 各 6、soundQuality/spatialAudio 各 6、pickupMode 5、caseTone 4、pinch 4、hdCall 3、batteryCycles 3、headControl 3、singleBudAnc/adaptiveVolume/earTip 各 2、aiConversation/dropDetection 各 1。6i 只有前两类。

### 1.4 能力键与 JSON 字段语义（由读取代码定义，供 6i 扩展时对齐）

- `battery`：只需 `verified`（无参数）：`profiles/freebuds-6.json:22-24`。
- `anc`：`modes` 字符串数组（`off/cancellation/awareness`，未知名忽略；**缺该数组=三种都给**）：`AncProfile.kt:10-22`；`cancellationLevels` 数字数组，按数组顺序展示，仅在 modes 含 cancellation 时生效：`AncProfile.kt:24-33`；`cancellationLevelNames` 可为档位字节起别名：`AncProfile.kt:35-44`；`awarenessModes` 数组（2 standard、1 voice、4 adaptive 的显示顺序）：`FeatureProfile.kt:34-41`；`awarenessLevel: true` 才有自适应 awareness 滑杆：`FeatureProfile.kt:43-44`。
- `gestures`：按 `doubleTap/tripleTap/longPress/swipe/noiseCycle` 子键读取 `options/hiddenOptions/inCallOptions/inCall/bothSides`：`android/app/src/main/java/io/github/librebuds/session/BudsController.kt:342-348`（`profileGestures()`）；子键与协议 Gesture 枚举对应 `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Gestures.kt:9-15`。
- `equalizer`：`presets` 码→名、`offered` 列表、`custom` 布尔、`extended` 码→10 个增益：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/profile/FeatureProfile.kt:71-81`；`offered` 与 `presets` 在 `SettingsModel.kt:141-146` 使用。
- `soundQuality`：`options` 对象（0 connectivity / 1 quality）：`profiles/freebuds-6.json:148-154`；`soundQuality` 显示要求 `options`（`SettingsModel.kt:150-153`）。
- 功能开关类（`singleBudAnc/adaptiveVolume/aiConversation/dropDetection/headControl/earTip/spatialAudio`）：键名到 Feature 枚举映射见 `FeatureProfile.kt:20-29`；`headControl.actions` 见 `FeatureProfile.kt:57-58`；`spatialAudio.headTracking`、`stableConnection` 见 `FeatureProfile.kt:60-69`；`pinch.slots[{type,scene,options}]` 见 `FeatureProfile.kt:46-55`。
- `findEarbuds/restReminder/pickupMode/caseTone/batteryCycles/language/lowLatency/multipoint/wear`：仅作为「能力是否列出」的开关，参数基本只有 `verified`（对应读取逻辑见 §6）。
- **配色**不在 profile 里：来自 `art` 形状 + `ColourVariants` 表（profileId+variant，variant=`subModelId`，来自设备信息 TLV25 或 beacon subModelId）：`android/app/src/main/java/io/github/librebuds/ui/components/ColourVariants.kt:18-30`、`android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/DeviceInfo.kt:25-26`、`android/app/src/main/java/io/github/librebuds/beacon/BeaconReceiver.kt:99-100`；`ProductArt` 以 profileId/variant 覆盖形状：`ProductArt.kt:8-14`、`:80-82`。

---

## 2. 协议层（SPP / SDP / 0x5A 分帧 / CRC / TLV）

### 2.1 SPP / RFCOMM 通道

- 检测用 SPP UUID：`00001101-0000-1000-8000-00805f9b34fb`（`android/app/src/main/java/io/github/librebuds/companion/Detection.kt:15-16`），识别条件：设备已匹配档案；或（含 SPP UUID 且名字含 huawei/freebuds）；或地址曾记录：`Detection.kt:25-41`。
- 连接：`adapter.getRemoteDevice(address).createRfcommSocketToServiceRecord(SPP_UUID)` 后 `socket.connect()`：`android/app/src/main/java/io/github/librebuds/bt/RfcommLinkFactory.kt:13-25`；SPP UUID 常量 `:44-46`。**通过 SDP 解析服务记录，没有写死 RFCOMM 通道号**，也没有自定义 SDP 查询代码（依赖 Android `createRfcommSocketToServiceRecord`）；本仓库不含反射 `createRfcommSocket(channel)` 之类的通道猜测。
- RFCOMM 读写在 IO dispatcher：`RfcommLinkFactory.kt:27-42`。
- 会话：串行单请求在飞；回复按 service/command 配对而非到达顺序；每包同时以 `packets` 流发出：`android/app/src/main/java/io/github/librebuds/session/DeviceSession.kt:31-46`；读循环把 RX 字节先交 `FrameReassembler`：`DeviceSession.kt:67-80`。

### 2.2 0x5A 帧格式与编解码

- 帧格式：`0x5A` + 大端 u16 length（= payload 字节数 + 1）+ flag + payload + CRC16/XMODEM（大端，覆盖前面全部字节）：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/frame/LinkFrame.kt:3-10`。
- 编码：只构造单帧 flag=0；`out` 长 `payload.size+6`，crc 覆盖 `out[0..size-2)`，写入最后两字节（高字节在前）：`LinkFrame.kt:12-25`。
- 帧总长 = 大端 u16（bytes[1..2]）+ 5（`0x5A`+2 长度字节+CRC 2 字节之外再加 1 个 flag 字节）：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/frame/FrameReassembler.kt:18`、`:45`。
- CRC-16/XMODEM：多项式 `0x1021`，初值 0，不反射，无最终异或；查表 256 项：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/frame/Crc16.kt:3-12`；`xmodem(data, from, to)` 逐字节：`Crc16.kt:16-23`；整帧（含 CRC）校验为 0：`FrameReassembler.kt:21`、`:52`。
- 重组器行为（`FrameReassembler.kt:15-110`）：
  - 非法/非 0x5A 前导字节跳过至下一个 0x5A；`0x7F/0x89/0x8A` 视为同通道上的其他方言，记为 `FOREIGN_DIALECT`（`:18-20`、`:91-95`、`:109`）。
  - 长度非法（`total < 6` 或 `> 4096`）丢 1 字节重同步（`:46-49`，常量 `:104-105`）；CRC 错也丢 1 字节（`:52-55`）。
  - flag=0 单帧：payload = `frame[4..size-2)`（`:68-71`）。
  - flag=1/2/3 首/中/尾分片：flag 在 byte3，索引在 byte4，数据从 byte5 起；索引必须 0,1,2...，中间/尾片先到则 `FRAGMENT_SEQUENCE`；最小分片帧长 7（`:24-27`、`:72-89`、`:106-108`）。
  - 未知 flag → `UNKNOWN_FLAG`（`:72`）；不完整帧留缓冲，`reset()` 清空（`:27`、`:62-66`）。
- 应用层：`Packet = service(1B) + command(1B) + TLV...`，命令显示为 `%02X/%02X`：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/Packet.kt:7-18`；`fromPayload` 在 payload<2 时返回 null：`:23-26`；读请求 = 每个字段一个空值 TLV：`:28-29`。
- TLV：type(1B) + declaredLength(1B) + value；`declaredLength` 默认= value.size，个别帧显式声明与值长度不同（手势 swipe）；parse 越界长度被截断、单尾 type 忽略：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/tlv/Tlv.kt:6-12`、`:31-46`；encode 写 `type`、`declaredLength`、`value`：`:48-56`。
- 状态记录 TLV 0x7F：4 字节大端；`SUCCESS=100000`、`UNSUPPORTED=100003`；无状态记录返回 null：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Status.kt:7-29`。
- 请求超时/重试默认：3 s、2 次重试、连续 3 次无应答放弃会话：`DeviceSession.kt:40-46`；可选读用短超时、0 重试且不计入放弃：`BudsController.kt:250-259`。

---

## 3. 测试向量（test-vectors）格式与样例

- 格式：每行一个 JSON；字段 `id`、`model`（profile id 或 `any`）、`synthetic`（true=按上报值重建，false=原始抓包）、`source`、`hex`（一整条链路帧，大写两位十六进制、空格分隔）、`expect.cmd`（`SS/CC`）、`expect.tlv`（TLV 类型十进制字符串→值 hex，`""` 为空）：`test-vectors/README.md:3-20`。
- Beacon 区（`beacon/`）：只存 FDEE service data，不经链路帧测试；`expect` 为 null 表示解析器必须拒绝；字段 `format/modelId/subModelId/caseOpen/flags/lid/state/case/left/right`：`test-vectors/README.md:22-27`。
- 样例（链路帧）：`test-vectors/round1/battery.jsonl:2`（`5A 00 10 00 01 08 01 01 4A 02 03 64 54 4A 03 03 00 00 00 55 36`，Pro 2）；`test-vectors/round2/battery.jsonl:2`（FreeBuds 6 电量回复 `01/08`）；`test-vectors/round2/anc-read.jsonl:2`（FreeBuds 6 `2B/2A` 回复 `TLV1 00 00`）；`test-vectors/round2/equalizer.jsonl:2`（FreeBuds 6 `2B/4A`）；`test-vectors/round2/device-info.jsonl:2`（FreeBuds 6 `01/07`）。Beacon 样例：`test-vectors/beacon/fdee-round2.jsonl:1`（FreeBuds 3 compact OPEN，flags 03FF，modelId 000027）。
- 向量文件统计（脚本按 `model` 去重；**均无 freebuds-6i**）：
  - `beacon/fdee-round2.jsonl` 71 行：any, freebuds-3/4/5/6, pro-2/3/4/5。
  - `round1/anc.jsonl` 8、`battery.jsonl` 4、`settings.jsonl` 11（仅 any/freebuds-5/6/pro-2）。
  - `round2/`：anc-read 6、anc-write-ack 1（仅 pro-3）、battery-push 1（仅 freebuds-5）、battery 3、device-info 3、dual-connect 3、equalizer 3、language 3、long-press 3、multipoint-control-ack 3（仅 pro-3）、multipoint-hosts 8、multipoint-push 7、noise-control-cycle 3、slide 3、wear-detection 3、wear-state 5。
- 测试入口：`android/protocol/src/test/kotlin/io/github/librebuds/protocol/TestVectorsTest.kt`、`.../beacon/BeaconVectorsTest.kt`（README 说明 `:19-24`）。

---

## 4. 6i 相关结论汇总（只写源码能证明的）

| 问题 | 结论 | 证据 |
|---|---|---|
| 档案是否存在 | 存在，`id=freebuds-6i`，name `FreeBuds 6i` | `profiles/freebuds-6i.json:2-3` |
| 识别键 | modelId `000153`、productId `ZAAK`、btName `HUAWEI FreeBuds 6i`、sku 空 | `profiles/freebuds-6i.json:5-14` |
| 是否「已验证」 | 否。battery、anc 均 `verified:null` → UI 显示为 Experimental 项 | `profiles/freebuds-6i.json:18-23`、`SettingsModel.kt:160`、`README.md:309-314` |
| 支持的能力（档案列出） | 仅 battery、anc | `profiles/freebuds-6i.json:17-24` |
| 低时延回读 | 档案未列 `lowLatency`；连接时不会发 `2B/6C` 的 probe/read，UI 不显示低时延开关；因此**源码中无 6i 低时延回读证据**（协议层命令本身有回读能力，见 §6） | `BudsController.kt:266-276`、`SettingsModel.kt:148`、`profiles/freebuds-6i.json:17-24` |
| Fast Pair | 全仓零命中，未实现 | grep `Fast Pair` / `fast pair` / `fastpair` / `FastPair` 均无匹配（仓库全文检索） |
| BLE 开盖广播 | App 只扫 FDEE service data（UUID `0xFDEE`）；6i 档案的 modelId 可参与 beacon 匹配，但**无 6i beacon 样本/向量**，是否广播未知 | `FdeeBeacon.kt:70-100`、`BeaconScanner.kt:56-78`、`PopupRules.kt:73-94`、`test-vectors/beacon/fdee-round2.jsonl`（无 6i） |
| 弹窗展示 | 若收到 6i 的 FDEE compact/close-range 且 profile 匹配并通过气泡规则，会以通用矢量/无专属素材方式弹出；compact 帧还要求 profile 是已配对设备或已关联档案 | `BeaconReceiver.kt:95-101`、`PopupRules.kt:84-95`、`PopupArt.kt:17-42` |
| 降噪模式 | 因缺 `modes`，`ancModes()` 回退三者全给；档位列表为空 | `AncProfile.kt:10-22`、`:29-33` |
| 配色 | 无专属配色表条目；`art=generic` 得到通用图 | `ColourVariants.kt:29-31`、`profiles/freebuds-6i.json:16`、`ProductArt.kt:80-114` |

---

## 5. 命令表候选

> 方向：H→E = 主机(手机)→耳机；E→H = 耳机→主机（主动推送/报告）。
> payload 用 TLV 记法：`T<type>=<value hex>`，`T<type>` 空值表示该 TLV 只有 type+len=00；`Packet.read(id, a, b, ...)` 即对每个 type 发一个空值 TLV（`Packet.kt:28-29`、`Tlv.kt:48-56`）。帧外层统一按 `LinkFrame.encode` 包装（`LinkFrame.kt:12-25`）。
> 「verified」列：优先写 6i 证据；源码无 6i 证据就明确写「无 6i 证据」，并注明其他型号是否被标 verified。

| 功能 | command | payload | 方向 | readback | source(路径:行) | verified(源码标注/6i 证据) |
|---|---|---|---|---|---|---|
| 设备信息查询 | `01/07` | 读请求 TLV 1,2,3,4,5,6,7,8,9,10,15,24,25,27 各空值（字节序列 = 各 `TT 00`） | H→E | 回复 TLV3 平台、TLV7 固件、TLV9 序列号、TLV10 `SKU-modelId`、TLV15 SKU、TLV25 subModelId、TLV27 MAC（6 字节，低字节在前）；TLV10 在 `-` 后取 modelId | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/DeviceInfo.kt:8-29`、`:32-42` | 6i 档案 modelId/productId 借此匹配（`Profiles.kt:34-37`）；无 6i 向量 |
| 电量查询 | `01/08` | 读请求 TLV1,2,3 空值；扩展探测 TLV1..6 空值 | H→E | 回复 TLV1 总电量、TLV2 `[左,右,仓]`、TLV3 充电标志同序（非 0 即充电）；TLV2 第三字节=仓已由 round2 证实 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Battery.kt:18-37`、`:39-55` | 6i profile battery `verified:null`；无 6i 向量 |
| 电量推送 | `01/27` | 无请求 | E→H | 同 `01/08` 解析 | `Battery.kt:19-20`、`:39-40` | 无 6i 证据（向量仅 freebuds-5：`test-vectors/round2/battery-push.jsonl:1`） |
| 降噪状态读 | `2B/2A` | 读请求 TLV1 空值（`01 00`） | H→E | 回复 TLV1 = `[level, mode]`（value[0]=level、value[1]=mode，**与写入顺序相反**）；TLV2 = adaptive awareness 档位 0..10 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Anc.kt:27-48` | 6i profile anc `verified:null`；无 6i 向量（round2 anc-read 只有 freebuds-5/6/pro-3） |
| 降噪写 | `2B/04` | TLV1 = `[mode(0 off/1 cancellation/2 awareness), level]` → `01 02 <mode> <level>` | H→E | 先看回复 TLV2 状态（0=成功）；随后 H 重发 `2B/2A` 读回，按 mode（awareness 只比 mode、cancellation 需 mode+level）确认 | `Anc.kt:27-41`、`:59-64`、`:78-79`；`android/app/src/main/java/io/github/librebuds/session/BudsController.kt:397-403` | 6i 无证据；anc-write-ack 向量仅 Pro 3（`test-vectors/round2/anc-write-ack.jsonl:1`） |
| 自适应 awareness 档位写 | `2B/04` | TLV1 = `[02 04]`（mode=2,sub=4），TLV3=`01`，TLV4=level(0..10) → `01 02 02 04 03 01 01 04 01 <level>` | H→E | 回复 TLV2 状态非 0 失败；再 `2B/2A` 读回 TLV2 == level | `Anc.kt:50-57`、`:73-79`；`BudsController.kt:800-812` | 6i 无证据（6i 无 awarenessModes/awarenessLevel） |
| 佩戴检测开关读 | `2B/11` | 读请求 TLV1 空值 | H→E | 回复 TLV1 = 0/1 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/WearDetection.kt:15-34` | 6i 无证据 |
| 佩戴检测开关写 | `2B/10` | TLV1 = 0/1（`01 01 00/01`） | H→E | writeAndConfirm：写后读 `2B/11` 比对 | `WearDetection.kt:21-28`；`BudsController.kt:435-436` | 6i 无证据 |
| 佩戴/在仓状态读 | `2B/25` | 读请求 TLV1、TLV2 空值 | H→E（部分型号也 E→H 推送） | 回复 TLV1 左佩戴、TLV2 右佩戴（0/1）；TLV3/4 为左右在仓标志，正常佩戴解析不用，但充电仓提示音命令用它判断双耳在仓 | `WearDetection.kt:16-43`、`:45-56`；`android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/CaseTone.kt:33-41` | 6i 无证据（round2 wear-state 仅 freebuds-5/6/pro-3） |
| 双击 读 / 写 | `01/20` / `01/1F` | 读请求 TLV1,2（通话场景再加 TLV4）；写 TLV1=左值、TLV2=右值、TLV4=通话值（各 1 字节有符号，-1=off） | H→E | 读回复 TLV1 左、TLV2 右、TLV4 通话、TLV3 支持列表、TLV6 通话支持列表；写回复 TLV3（通话 TLV6）结果码：0 左成功、1 左拒绝、2 右成功、3 右拒绝；被拒或非 SUCCESS → 失败，无任何 ack 时才重读确认 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Gestures.kt:9-15`、`:33-60`、`:67-103`；`BudsController.kt:559-603` | 6i 无证据 |
| 三击 读 / 写 | `01/26` / `01/25` | 同上 | H→E | 同上 | `Gestures.kt:9-15`、`:48-103` | 6i 无证据 |
| 长按 读 / 写 | `2B/17` / `2B/16` | 同上 | H→E | 同上；`2B/17` 有 freebuds-6 向量（`test-vectors/round2/long-press.jsonl:2`） | `Gestures.kt:9-15`；`test-vectors/round2/long-press.jsonl:2` | 6i 无证据 |
| 降噪循环 读 / 写 | `2B/19` / `2B/18` | 同上（noiseCycle 选项） | H→E | 同上；freebuds-6 有读向量（`test-vectors/round2/noise-control-cycle.jsonl:2`） | `Gestures.kt:9-15`；`test-vectors/round2/noise-control-cycle.jsonl:2` | 6i 无证据 |
| 滑动 读 / 写 | `2B/1F` / `2B/1E` | 读 TLV1,2 空；写：TLV1 = 值（1 字节），TLV2 声明长度 2 但值 1 字节（`Tlv(2, byteArrayOf(it), declaredLength=2)`，照 vendor app 逐字节复刻） | H→E | 同手势读回复；`2B/1F` 有 freebuds-6 向量（`test-vectors/round2/slide.jsonl:2`） | `Gestures.kt:38-41`、`:69-73`；`test-vectors/round2/slide.jsonl:2` | 6i 无证据 |
| 均衡器读 | `2B/4A` | 只请求 TLV2 空值（`02 00`；注释：FreeBuds 5 不回应 TLV1..8 全请求） | H→E（每次选择后设备也推送同帧） | 回复 TLV2 = active 预设（无符号）、TLV3 = 可用预设 id 列表（0xFF 填充过滤）、TLV8 = 自定义预设每条 36 字节（id 1B + 1B + 10 个有符号增益 + 24B 名称，名称起点 offset 12） | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Equalizer.kt:22-63` | 6i 无证据（freebuds-6 有向量 `test-vectors/round2/equalizer.jsonl:2`） |
| 均衡器选择（内置预设） | `2B/49` | TLV1 = 预设 id（`01 01 <id>`） | H→E | 设备稍后回 `2B/49` 带 Status（TLV 0x7F 4 字节大端；SUCCESS=100000），成功即确认；再读 `2B/4A` 仅刷新列表，无 status 时才用读回决定 | `Equalizer.kt:65`、`:98-102`；`Status.kt:7-29`；`BudsController.kt:618-650` | 6i 无证据 |
| 均衡器自定义/扩展写 | `2B/49` | TLV1=id，TLV2=10（`0A`），TLV5=操作码（0 PREVIEW/1 SAVE/2 DELETE），TLV3=10 个单字节有符号增益（-60..60），TLV4=名称（≤24 字节；扩展预设名=id 的 ASCII） | H→E | 回复 Status；SAVE/DELETE 后重读 `2B/4A` 的 TLV8 检查 id 在/不在 | `Equalizer.kt:18-19`、`:67-86`；`BudsController.kt:818-841` | 6i 无证据 |
| 扩展预设可用性查询 | `2B/A8` | bare read：TLV1 声明长度 1、值 0（payload 末尾 `01 01`；与 vendor app 逐字节一致） | H→E | 回复 TLV1==1 → 可用；带 Status 且无 TLV1 → 不可用 | `Equalizer.kt:88-96`；`android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/SimpleSwitches.kt:34-38` | 6i 无证据 |
| 低时延探测 | `2B/6C` | 请求 TLV3 空值（`03 00`） | H→E | 回复 TLV3 存在：0=普通低时延、1=动态低时延；无 TLV3=该型号无此开关；有 SUCCESS 状态但无 TLV3 则记 unsupported | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/LowLatency.kt:9-28`；`BudsController.kt:266-276` | **无 6i 证据**（6i profile 无 lowLatency；协议模块有 `CapabilityProbe` 会探测但 App 未调用，见 §7） |
| 低时延读 | `2B/6C` | 请求 TLV2 空值（`02 00`） | H→E | 回复 TLV2 单字节 0/1 | `LowLatency.kt:19`、`:32-36` | 无 6i 证据 |
| 低时延写 | `2B/6C` | TLV1 = 0/1（`01 01 00/01`） | H→E | 回复带 Status 且 SUCCESS 即接受；无 Status（旧固件回显值）时用 `2B/6C` 读 TLV2 比对 | `LowLatency.kt:30`；`BudsController.kt:439-448` | 无 6i 证据；freebuds-6/pro-3/pro-4 档案 lowLatency 均 `verified:"2026-12-26"`（`profiles/freebuds-6.json:145-147`、`freebuds-pro-3.json:129-131`、`freebuds-pro-4.json:137-139`） |
| 音质优先读 | `2B/A3` | 请求 TLV1 空值 | H→E | 回复 TLV1 = 能力（≥1 才提供）、TLV2 = 当前值（0 connectivity / 1 quality） | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/SoundQuality.kt:8-32` | 6i 无证据 |
| 音质优先写 | `2B/A2` | TLV1 = 0/1 | H→E | 写后 `2B/A3` 读回比对；空间音频占用优先时拒绝非 connectivity(0) | `SoundQuality.kt:15-19`；`BudsController.kt:449-453` | 6i 无证据 |
| 双连接开关读 | `2B/2F` | 请求 TLV1 空值 | H→E | 回复 TLV1 单字节 0/1 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Multipoint.kt:41-61` | 6i 无证据 |
| 双连接开关写 | `2B/2E` | TLV1 = 0/1 | H→E | `2B/2F` 读回比对 | `Multipoint.kt:42`、`:63`；`BudsController.kt:454-455` | 6i 无证据 |
| 双连接主机枚举 | `2B/31` | 读请求 TLV1 空值 | H→E（每台主机一包） | 回复 TLV2=count、TLV3=index、TLV4=MAC 6 字节（**线序低字节在前，展示时反转**）、TLV5=连接码（0 未连、>0 已连、9 正在播音频）、TLV7=preferred(1)、TLV8=autoConnect(1)、TLV9=名称 UTF-8 | `Multipoint.kt:9-31`、`:41-45`、`:67-83`、`:96-105`；`HostCollector` `:122-137` | 6i 无证据（freebuds-6 有向量 `test-vectors/round2/multipoint-hosts.jsonl:4-6`） |
| 首选主机 | `2B/32` | TLV1 = MAC 6 字节（发前反转成线序） | H→E | 无 ack；靠 `2B/31` 枚举里该 MAC 的 preferred 位确认 | `Multipoint.kt:42`、`:86`；`BudsController.kt:456-459` | 6i 无证据 |
| 主机操作 | `2B/33` | TLV 类型 = 动作码（1 CONNECT、2 DISCONNECT、4 ENABLE_AUTO_CONNECT、5 DISABLE_AUTO_CONNECT；3 解绑不提供），值 = MAC 6 字节（反转） | H→E | 无 ack；靠 `2B/31` 主机列表验证 | `Multipoint.kt:33-39`、`:42-45`、`:88-89` | 6i 无证据（ack 向量仅 Pro 3：`test-vectors/round2/multipoint-control-ack.jsonl:1-3`） |
| 双连接变更推送 | `2B/36` | 设备主动 | E→H | 只判 `id==CHANGED`，不解析内容 | `Multipoint.kt:45`、`:53`、`:91` | 无 6i 证据（向量仅 freebuds-5/pro-3） |
| 语音语言读 | `0C/02` | 读请求 TLV1,2,3 空值 | H→E | TLV1 当前语言 tag（很多设备省略）、TLV3 逗号分隔支持列表 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/VoiceLanguage.kt:11-20`、`:33-42` | 6i 无证据 |
| 语音语言写 | `0C/01` | TLV1 = 语言 tag ASCII | H→E | 回复 Status；只允许写设备上报列表里的 tag（由调用方约束） | `VoiceLanguage.kt:14`、`:22-31` | 6i 无证据（6i 也无 `language`/`languageWrite`） |
| 查找耳机 响铃/停止 | `2B/5D` | TLV1 = `[side(0 左/1 右), 0 ring/1 stop]` | H→E | 回复同 `2B/5D`，TLV2 = `[side, result]`（0=完成）；无应答时用 `2B/5E` 查询决定 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/FindEarbuds.kt:22-35`、`:43-53`；`BudsController.kt:843-869` | 6i 无证据 |
| 查找耳机 状态查询 | `2B/5E` | 查询 TLV1 = side（`01 01` 后跟 00 或 01） | H→E | 回复/报告 TLV2 = `[side, value]`，value=0 表示正在响 | `FindEarbuds.kt:29`、`:35-41` | 6i 无证据 |
| 功能能力查询 | `2B/B3` | TLV1 = 1（首次；收到要求再问的回复后改 0），随后按 vendor 顺序追加能力 TLV：`0A:00, 02:00, 03:00, 04:00, 09:00, 0B:00, 0E:00, 12:00, 21:空, 11:空, 07:00, 14:01, 16:00, 15:00, 19:00, 25:00, 29:00, 2A:空, 2B:空, 36:00` | H→E | 回复 TLV1=1 表示要求再问（App 会再发 first=false 版本）；其余 TLV 首字节为该能力；spatialAudio 需至少 2 字节才算完整 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/FeatureSwitch.kt:38-79` | 每次连接都发（`BudsController.kt:304-311`）；6i 被回答哪些能力：**无 6i 证据** |
| 功能开关读 | `2B/B4` | TLV1 = feature key + 字段：headControl 仅 key；spatialAudio 加 TLV2、TLV3 空；其余加 TLV2 空 | H→E | 回复 TLV1=key、TLV2=state、TLV3/4=两个附加值 | `FeatureSwitch.kt:29-36`、`:81-107` | 6i 档案未列任何 feature 能力，App 不会读 |
| 功能开关写 | `2B/B4` | TLV1 = key，TLV2/TLV3/TLV4 之一 = value（TLV2 状态；headControl TLV3 点头/TLV4 摇头；spatialAudio TLV3 房间） | H→E | 回复同 key 的 `2B/B4` 新状态即接受；否则再读回 | `FeatureSwitch.kt:91-97`；`BudsController.kt:652-674` | 6i 无证据 |
| 功能 key/capability 映射（参考） | 同 `2B/B4`、`2B/B3` | `ADAPTIVE_VOLUME(0x03,0x02)`、`SINGLE_BUD_ANC(0x07,0x05)`、`DROP_DETECTION(0x09,0x07)`、`EAR_TIP(null,0x08)`、`HEAD_CONTROL(0x0B,0x0B)`、`AI_CONVERSATION(0x19,0x1B)`、`SPATIAL_AUDIO(0x16,0x18)`（括号=capability TLV, key） | — | — | `FeatureSwitch.kt:14-27`、`FeatureProfile.kt:20-29` | 6i 无证据 |
| 空间音频值域（参考） | `2B/B4` | TLV2 模式：0 off/1 head tracking/2 fixed；TLV3 房间 0..3（0 默认/1 影院/2 电影院/3 音乐厅） | H→E/E→H | 状态 TLV2/3/4 | `FeatureSwitch.kt:54-61` | 6i 无证据 |
| 充电仓提示音读 | `2B/B1` | 读请求 TLV2、TLV3 空值 | H→E | 回复 TLV3=1 表示支持；TLV2=1 on/0 off/2 未知 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/CaseTone.kt:13-31` | 6i 无证据 |
| 充电仓提示音写 | `2B/B1` | TLV1 = 0/1 | H→E | 充电仓只在双耳在仓且开盖时接受（先 `2B/25` 读 TLV3/4 判断左右在仓） | `CaseTone.kt:19-41` | 6i 无证据 |
| 电池循环次数（只读） | `2B/B4` | TLV1 = 特征 key `0D`，TLV2 空值 | H→E | 回复 TLV2 左、TLV3 右，各 2 字节**低字节在前**；0xFFFF=无值；TLV4/5 为序列号，故意不解析 | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/BatteryCycles.kt:12-31` | 6i 无证据；6i profile 无 batteryCycles |
| 久坐提醒 读 / 写 | `2B/61` / `2B/60` | 读请求 TLV1 空值；写 TLV1 = 0/1 | H→E | 读回复 TLV1；写回复 Status | `SimpleSwitches.kt:31-32` | 6i 无证据 |
| 高清通话 读 / 写 | `2B/46` / `2B/45` | 读为 bare read（TLV1 声明 1 值 0）；写 TLV1=0/1 | H→E | 读回复 TLV1；写 Status | `SimpleSwitches.kt:40-41` | 6i 无证据 |
| 拾音模式 读 / 写 | `2B/42` / `2B/41` | 读 bare read；写 TLV1 = 0 SURROUNDINGS / 1 VOICES | H→E | 读回复 TLV1；写 Status | `SimpleSwitches.kt:43-47` | 6i 无证据 |
| 捏合手势读 | `2B/93` | TLV1 = type（0 单击/1 双击/2 三击/3 捏住）、TLV2 = scene（1 通话/2 非通话/0 捏住） | H→E | 回复 TLV1..2 同槽位，TLV3 左动作、TLV4 右动作（0xFF=无操作） | `android/protocol/src/main/kotlin/io/github/librebuds/protocol/command/Pinch.kt:9-50` | 6i 无证据 |
| 捏合手势写 | `2B/92` | TLV1=type、TLV2=scene、TLV3=左动作、TLV4=右动作（可只给一侧） | H→E | vendor app 不判断写回复，靠重读 `2B/93` 确认 | `Pinch.kt:17-38` | 6i 无证据 |

---

## 6. UI 组件来源（文件:行）

### 6.1 开盖弹窗 —— 卡片（CARD 样式，底部卡片+模型动画）

- 决策：`popupAction(enabled, style, canDrawOverlays, notificationsAllowed, locked)` → ISLAND/CARD/Notification/Nothing；锁屏时只走通知：`android/app/src/main/java/io/github/librebuds/popup/PopupPresenter.kt:27-56`。
- 展示入口：`PopupPresenter.show`（按设置分发 island/card；失败回退通知）：`PopupPresenter.kt:110-145`。
- 卡片实现：`PopupWindow`（`TYPE_APPLICATION_OVERLAY`、底部居中、宽屏 400dp、`popup_window` 布局、`FLAG_DIM_BEHIND` 等）：`android/app/src/main/java/io/github/librebuds/popup/PopupWindow.kt:59-68`、`:86-113`；`open(model, art)` 在 `:146`；布局 `android/app/src/main/res/layout/popup_window.xml:1-96`（name/status/popup_art/left_battery/right_battery/case_battery 控件 id 见 `:29-39`、`:51-58`、`:60-65`、`:74-93`）。
- 卡片素材选择：`artFor(profileId, shape, videos, variant, colours)`；形状动画表 `stem→avd_stem_open`、`round→avd_round_open`、`generic→avd_generic_open`；有配色视频或 profile 视频则 VIDEO，否则 VECTOR 矢量图：`android/app/src/main/java/io/github/librebuds/popup/PopupArt.kt:8-42`。
- 视频表（仅 3/4/5/6/pro-2..5，**无 6i**）：`android/app/src/main/java/io/github/librebuds/popup/PopupVideos.kt:6-22`。
- 配色视频/图片表（profileId→variant→ColourArt）：`android/app/src/main/java/io/github/librebuds/ui/components/ColourVariants.kt:29-30`（表头，各型号键 `:31`、`:49`、`:67`、`:93`、`:119`、`:137`、`:171`、`:205`）。
- 弹窗自动关闭：卡片 12 s、岛 4.5 s：`PopupPresenter.kt:103-107`。
- 通知兜底（channel `popup`，id=2，60 s 超时，标题=型号名，正文=三电量摘要，点击开 App）：`PopupPresenter.kt:112-114`、`:183-210`。

### 6.2 开盖弹窗 —— 顶部小岛（ISLAND 样式）

- `PopupIsland`：包装 `IslandWindow`，调用 `window.show(title, 0, host, ProductArt.thumbnail(art, profileId, variant), IslandType.CASE_OPEN, autoCloseMillis=4500)`；打开后跟随连接状态刷新电量：`android/app/src/main/java/io/github/librebuds/popup/PopupIsland.kt:15-76`（show 调用 `:53-59`，跟随 `:65-76`）。
- 小岛窗口本体（`IslandHost` 接口、`IslandType` 枚举、`IslandWindow` 类、`show(...)` 方法、`update/close/forceClose`）：`android/app/src/main/java/io/github/librebuds/overlay/IslandWindow.kt:7-18`（IslandHost/IslandType 在 `:7-71` 段）、`:75`（class）、`:185`（show）、`:668`（close）、`:733`（forceClose）；布局 `android/app/src/main/res/layout/island_window.xml`。
- 小岛宿主单例（弹窗与连接岛互斥）：`android/app/src/main/java/io/github/librebuds/overlay/ConnectionIslandSlot.kt:9-25`；弹窗/连接岛互斥规则：`PopupPresenter.kt:69-92`、`:140`、`:147-152`。
- 数据模型：`PopupModel(title, art, batteries, connected, profileId, variant)`，`popupModel(beacon, profile)` / `popupModel(profile, levels, variant)` 把 beacon 电量与充电状态转成 UI `Battery`；连接后用控制通道的精确电量替换 beacon 值：`android/app/src/main/java/io/github/librebuds/popup/PopupModel.kt:14-45`。

### 6.3 弹窗触发链（BLE）

- 常驻 BLE 扫描：过滤 `ScanFilter` 服务数据 UUID = `FdeeBeacon.SERVICE_UUID`（0000fdee-…），结果通过 PendingIntent 交给 `BeaconReceiver`：`android/app/src/main/java/io/github/librebuds/beacon/BeaconScanner.kt:25-30`、`:56-88`。
- `BeaconReceiver.onReceive`：忽略 MATCH_LOST；在 `BtWorker` 里 `judge()` 后主线程逐个 `PopupPresenter.show`：`BeaconReceiver.kt:42-62`。
- `judge()`：取 `serviceData`→`FdeeBeacon.parse`（`judgeBatch`）；更新 LastBeacon、CaseOpenings、冷却、记录判定日志；对 SHOW 生成 `PopupModel` 与 `artFor(...)`：`BeaconReceiver.kt:70-104`；`PopupRules.decideCompact`（caseOpen、known、opening.shown、RSSI 阈值 -80、20 s 冷却）：`android/app/src/main/java/io/github/librebuds/beacon/PopupRules.kt:20-51`；close-range `decide`（closeRangeEnabled、known、referenceRssi−margin、30 s 冷却）：`:53-63`；`popupProfile`/`compactProfile` 档案匹配规则：`:66-95`。
- FDEE 解析：service UUID `0000fdee-0000-1000-8000-00805f9b34fb`（`FdeeBeacon.kt:74-75`）；`01 01`/`01 00` 是 close-range TLV 布局、`01 02` 是 compact（`:90-100`、`:102`）；compact 帧结构 `01 02 <flags:2> <st> 00 <modelId:3> <subModel> 03 <state> AB [case] [left] [right] [tail:2]`（`:112-167`）；close-range 记录固定长度表（`:85-88`、`:173-224`）；电量字节 bit7=充电、低 7 位=百分比（`:5-10`）；0x00 不报、>100 非电量（`:169-171`）。只解码 2 种布局，其他（含带经典蓝牙地址的 extended identification）返回 null（`:90-94`）。

### 6.4 通知 / 磁贴 / 小组件 / Live Update

- 常驻连接通知（连接期间才有；`BudsService`）：`android/app/src/main/java/io/github/librebuds/service/BudsService.kt:79`（class）、`:129-133`（channel `FreeBuds connected`，IMPORTANCE_LOW）、`:535`（`notificationContent`）；Live Update（Android 16；状态栏=先耗尽的耳机电量；锁屏噪声控制按钮）：`android/app/src/main/java/io/github/librebuds/service/LiveUpdate.kt:14-32`、`BudsService.kt:405-421`；README：`README.md:149-161`。
- 快捷设置磁贴：`BudsTileService`（`android/app/src/main/java/io/github/librebuds/qs/BudsTileService.kt:15-43`）、`TileModel`（`:8-16`）、`QuickSettingsDialogActivity`（`android/app/src/main/java/io/github/librebuds/qs/QuickSettingsDialogActivity.kt:47-76`）；Manifest 注册 `android/app/src/main/AndroidManifest.xml:45-55`。
- 电量小组件：`android/app/src/main/java/io/github/librebuds/widget/BatteryWidget.kt:13-20`；布局 `android/app/src/main/res/layout/widget_battery.xml`；Manifest `:57-60`。
- 噪声控制小组件：`android/app/src/main/java/io/github/librebuds/widget/NoiseControlWidget.kt:27-58`（含 `io.github.librebuds.action.SET_NOISE_MODE`）、`:70-95`；布局 `android/app/src/main/res/layout/widget_noise_control.xml`；更新器 `android/app/src/main/java/io/github/librebuds/widget/WidgetUpdater.kt:17-24`；Manifest `:62-68`。
- 连接小岛（耳机连上/切到另一台设备时的小条，带 Take over/Undo）：`IslandWindow`/`IslandType`、`BudsService.kt:292-330`、`android/app/src/main/java/io/github/librebuds/overlay/IslandRules.kt:10-20`；README：`README.md:66`。

### 6.5 Tasker / 自动化广播

- 入口 Receiver：`android/app/src/main/java/io/github/librebuds/automation/AutomationReceiver.kt:25-84`（`exported=true`、权限校验在 App 内通过开关控制）；Manifest 导出与 intent-filter：`android/app/src/main/AndroidManifest.xml:106-116`。
- 动作/额外字段：`Automation.kt:15-33`（`SET_NOISE_CONTROL`、`SET_LOW_LATENCY`、`GET_STATE`、`STATE`、`RESULT`；extra `noise_control`、`low_latency`、`trigger`=change/request；结果 `set_noise_control`/`set_low_latency`）；解析函数 `parseRequest` `:61-73`；拒绝原因判定 `refusal` `:78-90`；失败原因 `:90-103`；STATE 携带项 `:114-131`；链接等待 4 s `:134-144`。
- 广播发送器：`android/app/src/main/java/io/github/librebuds/automation/AutomationBroadcaster.kt:22-...`（`start` `:29`；`SETTLE_MILLIS=500` `:39`；`sendAutomation` `:52`）。
- 文档化接口与示例（Tasker 6.7.9 + FreeBuds 6 测过）：`README.md:163-221`；SET 结果原因列表 `:196-202`；手势不能反过来触发 Tasker `:220-221`。

### 6.6 电容/手势/设置等页面（参考，不逐一展开）

- 设备页 `android/app/src/main/java/io/github/librebuds/ui/screens/DeviceScreen.kt:137`；功能分区 `ui/screens/FeatureSections.kt`；设置模型 `ui/model/SettingsModel.kt:86-169` 与 `ui/model/NoiseControlModel.kt`；UI 从 LibrePods 导入的组件在 `overlay/`、`popup/`、`ui/theme/`（见 NOTICE）。

---

## 7. 低时延「回读」在代码中的完整语义（用于判断 6i 能否照搬）

- 协议层已有读回能力：`LowLatency.read()` = `2B/6C` 请求 TLV2（`LowLatency.kt:19`）；`parse` 只看 TLV2、忽略写回显的 TLV1（`:32-36`）；`parseSupport` 取 probe TLV3（`:23-28`）。
- 连接时先 probe 再 read；无 TLV3 → `unsupported("lowLatency")`；有 → 记 dynamic 并 `read()`：`BudsController.kt:266-276`。
- 写路径：`writeAndConfirm(write, read, ack={Status==SUCCESS}, onAccepted=..., confirm={parse(it)==enabled})`；ack 成功可直接接受，无 Status 时回退到 TLV2 读回比对：`BudsController.kt:439-448`。
- **6i**：档案无 `lowLatency` → `readSettings` 的 `if (profile.supports("lowLatency"))` 不进入；`SettingsModel.lowLatency` 取 `shown("lowLatency")` 而 `shown` 要求 `profile.supports` → 永远 null；Tasker 的 `SET_LOW_LATENCY` 也被 `refusal`（`profile.supports("lowLatency")`）拒绝：`SettingsModel.kt:148`、`Automation.kt:83`。所以 **6i 目前既不探测也不显示低时延；「支持回读」在源码层面无 6i 证据**。
- 协议模块的 `CapabilityProbe`（对 battery/wear/equalizer/gestures/multipoint/lowLatency/soundQuality/language 做读探测，按 100003/静默区分不支持）存在但 **App 主代码未调用**（仅协议模块与测试引用）：`android/protocol/src/main/kotlin/io/github/librebuds/protocol/profile/CapabilityProbe.kt:47-75`；App 的实际能力集=档案键 `BudsController.kt:191-195`。若 6i 走「先探测再显示」路线，需要自行接入这一层。

---

## 8. 6i 与 Pro 3 / Pro 4 的可能差异（源码能推出的，均未真机验证）

> 以下是**档案/代码层面的差异清单**，不是 6i 能力结论；每项都要用真机抓包或探测确认。

| 维度 | 6i（档案现状） | Pro 3 / Pro 4（参考） | 证据 |
|---|---|---|---|
| 匹配键 | modelId `000153`、productId `ZAAK`、无 sku | Pro 3 `000149`/`ZAAG`/sku `BTFT0018`；Pro 4 `000157`/`ZAAM`/无 sku | `freebuds-6i.json:4-15`、`freebuds-pro-3.json:4-17`、`freebuds-pro-4.json:4-15` |
| 降噪模式 | 无 `modes` → 代码回退为 off/cancellation/awareness 三模式；无档位列表、无 awareness 子模式 | Pro 3/4 明确 `cancellationLevels [3,1,0,2]`、`awarenessModes [2,1]` | `AncProfile.kt:10-33`、`FeatureProfile.kt:34-41`、`freebuds-pro-3.json:23-40`、`freebuds-pro-4.json:21-33` |
| 手势 | 无手势表，不读任何手势命令 | 双击/三击/长按/降噪循环/滑动，含 inCall 与选项表 | `freebuds-6i.json:17-24`、`freebuds-pro-4.json:37-85`、`freebuds-pro-3.json:44-71` |
| EQ | 无 EQ 能力，不读 `2B/4A` | 预设表 + offered（Pro 3 为 `[2,3,5,9]`，Pro 4 无 offered）+ custom + extended | `freebuds-pro-3.json:72-128`、`freebuds-pro-4.json:86-136` |
| 低时延/音质优先 | 均未列 → 不 probe、不读、不显示 | 均已标 `verified:"2026-12-26"` | `BudsController.kt:266-281`、`freebuds-pro-3.json:129-144`、`freebuds-pro-4.json:137-152` |
| 双连接/多主机 | 未列 | multipoint 已标 verified；含主机枚举/首选/操作/推送 | `freebuds-pro-3.json:139-141`、`freebuds-pro-4.json:147-149`、`Multipoint.kt:41-91` |
| 查找/佩戴 | 未列 | findEarbuds/restReminder/pickupMode 等已标 verified；wear 已标 verified | `freebuds-pro-3.json:40-43`、`:190-198`、`freebuds-pro-4.json:34-36`、`:209-217` |
| 捏合/头部控制/耳套 | 未列 | Pro 3 pinch；Pro 4 pinch+headControl+earTip | `freebuds-pro-3.json:145-189`、`freebuds-pro-4.json:153-208` |
| 充电仓提示音/电池循环 | 未列 | caseTone 均 verified:null（实验）；Pro 4 batteryCycles verified:null | `freebuds-pro-3.json:206-208`、`freebuds-pro-4.json:218-230` |
| 配色/弹窗素材 | `art=generic`、无 ColourVariants 条目、无 popup 视频、无 ProductArt override → 通用矢量图/通用缩略图 | Pro 3/4 `art=stem`，有配色表条目与视频、ProductArt override | `freebuds-6i.json:16`、`ColourVariants.kt:29-31`、`:137`、`:171`、`PopupVideos.kt:13-22`、`ProductArt.kt:29-78` |
| 验证状态 | battery/anc 仅 `verified:null` → UI 全部标 Experimental（且只有这两项） | 大多数能力有 2026-09-29 / 2026-12-26 等 verified 日期 | `freebuds-6i.json:18-23`、`SettingsModel.kt:160`、`freebuds-pro-4.json:17-33` |
| 协议/向量 | 无 6i 向量；`000153` 无 beacon 样本 | 有若干 round2 向量与 beacon 样本（pro-3/pro-4 的 close-range 等） | `test-vectors/round2/*`、`test-vectors/beacon/fdee-round2.jsonl`（按 model 统计） |

可能还有但源码无从判断的：6i 的 ANC 档位字节、awareness 是否存在、`2B/6C` 是否支持、`2B/4A` 是否支持、手势能力集、BT name 是否可改、是否有 FDEE 广播——都需要真机探测。

---

## 9. 不可照搬内容（法律/工程风险清单）

1. **6i 的命令与数据**：仓库没有任何 6i 抓包/向量；Pro 3/4/6 的 verified 字段、预设码、手势选项、ANC 档位不能当 6i 数据用。6i 的 `anc.modes` 缺失只是**代码回退默认值**，并不代表真机支持 awareness（`AncProfile.kt:10-22`）。
2. **GPL-3.0 与署名**：整个仓库是 GPL-3.0（`README.md:361-362`、`NOTICE:1-3`）；直接复制代码到下游项目须保持 GPL-3.0-or-later 及版权/修改声明（源文件头如 `android/app/src/main/java/io/github/librebuds/popup/PopupWindow.kt:1-18`、`NOTICE:10-20`）。`PopupWindow.kt`、`IslandWindow.kt`、`island_window.xml`、`island_*.xml`、`ic_undo_button_bg.xml` 是从 LibrePods（GPL-3.0，commit 929a5358…）导入并修改的（`NOTICE:10-20`），不能抹掉其版权声明当原创。
3. **第三方素材**：
   - Inter 字体：SIL OFL 1.1，运行时经 Google Fonts 加载（`NOTICE:31`、`README:354-355`）；仓库声明不包含 LibrePods 的媒体/字体（`README:349-351`）。
   - Material Symbols 图标路径：Apache-2.0（Google，经 LibrePods，`NOTICE:21-25`），需保留署名与许可。
   - 产品渲染/启动图（`battery_*.webp`、`thumb_*.webp`、`res/mipmap-*/…` 等）为 LibreBuds 原创生成图，**但明确不覆盖 per-model 耳机文件 `*_freebuds_*.webp`**（`NOTICE:26-30`）。
   - 开箱动画 `res/raw/popup_*.mp4` **不在** NOTICE 前述声明的覆盖范围（`NOTICE:32`）——来源/许可见文件级声明缺失，建议不要搬运；6i 本身也没有动画。
   - 截图 `.github/assets/screenshots/*.webp`、icon 等同样未明确许可，不要直接用于产品。
4. **硬编码 vs SDP**：本仓库连接用 SPP UUID + `createRfcommSocketToServiceRecord`（`RfcommLinkFactory.kt:13-25`、`:44-46`），**没有硬编码 RFCOMM channel 号**；不要把别处「固定 channel 1/2/…」的代码套进来，也不要改成反射 `createRfcommSocket(int)` 的硬编码方式。扫描过滤的 FDEE UUID `0000fdee-…`（`FdeeBeacon.kt:74-75`）是 BLE 服务 UUID，不是 SPP 通道。
5. **6i 专属素材/配色**：ColourVariants 表仅覆盖 freebuds-3/4/5/6/pro-2/3/4/5（`ColourVariants.kt:29-31` 及后续键行），ProductArt override 同样没有 6i（`ProductArt.kt:29-78`），PopupVideos 同样（`PopupVideos.kt:13-22`）；6i 需自备合规素材，不要拿 6/Pro 的图冒充。
6. **协议常量与「照 vendor app 逐字节复刻」的帧**：`2B/49` 全写、`2B/A8` bare read、swipe 的 `TLV2 declaredLength=2`、`2B/B3` 的 20 项能力查询顺序等是照 vendor app 复刻的（`Equalizer.kt:22-29`、`:88-89`、`Gestures.kt:38-41`、`FeatureSwitch.kt:38-45`、`:63-71`）；换型号时不要默认成立，尤其 6i 无证据。
7. **App 只认档案能力键**：`CapabilityProbe` 存在于协议模块但未被 App 调用（`BudsController.kt:191-195`、`CapabilityProbe.kt:47-75`）；若要让 6i 自动探测，需要自己接入，不能指望现有 App 会「问了就知道」。
8. **资源/布局里的 LibrePods 痕迹**：`PopupWindow.kt` 头版权是 LibrePods，`popup_window.xml` 注释写明「窗口逻辑来自 LibrePods」（`popup_window.xml:1-3`）；复用布局/窗口逻辑时保留声明。

---

### 附：本次 grep 的 6i 全仓命中位置

- `README.md:95`（模型清单：6i 在「Other models with basic support」）
- `profiles/freebuds-6i.json:2,3,7,10,13`（档案）
- 其余无（`Fast Pair` 零命中；`test-vectors/` 无 `freebuds-6i`；`android/` 无 6i 特化分支）。
