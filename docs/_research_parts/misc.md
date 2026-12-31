# 华为 FreeBuds / 多机型 manifest 侦察（A/B/C）

> 目标项目：earpop（HUAWEI FreeBuds 6i，Kotlin + Compose，GPL-3.0）  
> 调研日期：2026-12-31。只读参考仓库，未修改任何参考文件。  
> 引用约定：每节标题给出仓库根与 commit；正文/表格中的路径均相对该仓库根。命令字节按源码、测试向量或文档原样抄录，不补算、不猜测。

## 0. 三个参考与关键结论

| 代号 | 参考仓库根 | commit | 本报告用途 |
|---|---|---|---|
| A | `D:\Dev\earpop-refs\TWS-Pods-PC\TWS-Pods-PC-main` | `3350f424c1ab69c4bc6cff92dd7b603fb0025db2` | 旧版 FreeBuds 0x5A 移植与帧基础 |
| B | `D:\Dev\earpop-refs\HuaweiPods\HuaweiPods-main` | `5d78d64596283b7cc16e3984e26c9856110d02f7` | 6i 现代协议、能力表、HyperOS 挂载 |
| C | `D:\Dev\earpop-refs\orchestra\orchestra-main` | `606a3be40cfbc305e825e92b86830e0e5af2214b` | 每机型 JSON manifest 架构 |

**先纠正一个前提**：A 这个 commit 里没有 FreeBuds Pro 3 / Pro 4 的抓包或命令实现，也没有 6i。A 的 `huawei/PROTOCOL.md` 与模型表只把 **FreeBuds 3** 标为已验证；Pro 3 / Pro 4 只出现在零售型号名称列表，实际回退到未验证的家族画像。现代 6i 的主要证据全部在 **B**，C 完全没有华为/FreeBuds 条目。

---

## A. TWS-Pods-PC：FreeBuds 3 时代的 0x5A 移植

> 仓库根：`D:\Dev\earpop-refs\TWS-Pods-PC\TWS-Pods-PC-main`；commit `3350f424c1ab69c4bc6cff92dd7b603fb0025db2`。

### A.1 定位与证据强度

- 该目录自称是对 B（HuaweiPods-main）Kotlin 实现的 Python 逐字节移植，协议来源明确写了 HuaweiPods；许可 GPL-3.0-only：`huawei/PROTOCOL.md:1-4`、`huawei/huawei_protocol.py:1-11`。
- 它自己的 README 把 Huawei 的 RFCOMM 握手列为“仍待配对后实测”，并说明 `connect()` 报 WSA 错误时可显式指定 `channel=`：`README.md:60-63`。因此 A 不能当成 6i 或 Pro 3/4 的独立实机证据。
- 文档虽写“实机确认”，但列出的实测型号只有 FreeBuds 3，并注明来自参考项目：`huawei/PROTOCOL.md:23`、`huawei/PROTOCOL.md:54-58`。
- 模型表包含 Pro 3 / Pro 4 等零售名，但没有 6i；`_VALIDATED_MODELS` 只有 `HUAWEI FreeBuds 3`，其余统一走家族通用画像：`huawei/huawei_models.py:32-55`、`huawei/huawei_models.py:70-108`。测试里的设备是内存桩 `_FakeFreeBuds`，不是真机：`huawei/test_huawei.py:34-38`。

### A.2 通道、帧与 CRC

- 控制通道是 Bluetooth Classic RFCOMM/SPP，UUID 为标准 SPP：`00001101-0000-1000-8000-00805F9B34FB`：`huawei/PROTOCOL.md:8-11`、`huawei/huawei_protocol.py:40-41`。
- 端口策略：Windows WinSock 使用 `port=0` + `serviceClassId=SPP UUID` 让系统做隐式 SDP；可显式传 `channel=` 覆盖：`huawei/transport.py:204-211`、`huawei/transport.py:235-245`。A 没有给出 6i 的固定 RFCOMM 端口。
- FreeBuds 3 控制帧是 11 字节，`5A 00 06 00` 后接 5 字节命令体，末 2 字节 CRC：`huawei/PROTOCOL.md:13-19`；构造代码在 `huawei/huawei_protocol.py:102-117`。这里 `06 00` 是长度字段，不是永久固定前缀；B 的现代命令长度会变化（见 B.2）。
- CRC 为 CRC16/XMODEM：poly `0x1021`、init `0x0000`、无反射、无最终 XOR；CRC 高字节在前：`huawei/huawei_protocol.py:86-99`、`huawei/huawei_protocol.py:113-117`。测试向量 `5A0006002B04010101 -> 0x7800`：`huawei/test_huawei.py:69-76`。

### A.3 命令与电量

- 降噪：`group=0x2B`；开关 `command=0x04, p1=0x01, p2=0x01, value=0x01/0x00`；档位 `command=0x08, value=0x00..0x08` 共 9 档：`huawei/PROTOCOL.md:25-30`、`huawei/huawei_protocol.py:44-55`。
- 双击：`group=0x01, command=0x1F`；`p1` 左 `0x01` / 右 `0x02`，`p2=0x01`，动作 `00` 语音助手、`01` 播放暂停、`03` 降噪、`04` 下一首、`FF` 无：`huawei/PROTOCOL.md:32-35`、`huawei/huawei_protocol.py:72-79`。这些数值是 FreeBuds 3 口径，不能直接套 6i。
- 电量走 HFP AT 通道 `+HUAWEIBATTERY=`，不是 0x5A 帧；A 只在 SPP 上尽力发送 `AT+HUAWEIBATTERY?\r\n`，并注明 Windows 上可能无响应：`huawei/PROTOCOL.md:37-52`、`huawei/huawei_protocol.py:82-83`。解析键：2/4/6 为左/右/盒电量，3/5/7 为对应充电状态：`huawei/huawei_protocol.py:161-174`。
- 会话把 ANC 与手势当 set-only、乐观更新，没有查询回包：`huawei/session.py:6-10`、`huawei/session.py:107-123`。

### A.4 对 6i 的直接可用性

A 可复用的只有：标准 SPP UUID、0x5A 起始字节、CRC16/XMODEM、长度字段的概念。以下内容都与 6i 不匹配或缺少证据：11 字节 `06 00` 固定长度、`2B/08` 九档 ANC、`01/1F` 旧动作值、HFP AT 电量、无状态回读、无现代 EQ / 低时延 / 通透。

---

## B. HuaweiPods：6i 现代协议与 HyperOS 集成

> 仓库根：`D:\Dev\earpop-refs\HuaweiPods\HuaweiPods-main`；commit `5d78d64596283b7cc16e3984e26c9856110d02f7`。

### B.1 6i 身份、能力与文档结论

- 路由枚举为 `HUAWEI_FREEBUDS6I`；别名归一化后匹配 `huaweifreebuds6i` / `freebuds6i`：`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:3-25`、`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:118-129`、`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:345-351`。
- 6i 的协议/产品 modelId 为 `000153`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiDeviceInfoRoutePolicy.kt:13-16`。FreeBuds 6 是 `000155`，Pro 3 是 `000149`，三者身份应分开。
- 6i 能力标记：ANC、通透、状态回读、离散档位、RFCOMM 电量、手势配置、低时延控制、充电盒：`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:118-129`。
- README 对 6i 的承诺：电量、通透/降噪/关闭与状态回读、4 档降噪、通透人声、双击/三击、4 种官方音效、10 段自定义 EQ、音质优先、双设备、当前编码、低时延设置保存与重连自动应用：`README.md:34-49`（6i 行为 45）。
- 低时延专门结论：现有协议**没有可靠的低时延状态回读**；界面显示的是最近一次成功写入、并会在重连后恢复的策略，不代表耳机实时上报，6i 在 HyperOS 4 的耳机端效果仍待实机复测：`README.md:111`、`docs/support/index.md:57`、`.github/release-notes/1.8.3.md:11-15`。
- 文档边界：6i 的通透/降噪/关闭按钮在 HyperOS 4 融合中心存在“界面编号”和“底层命令编号”不同，代码专门转换：`docs/support/index.md:50-52`。6i 低时延通用路径仍无可靠回读（`docs/support/index.md:57`）。

### B.2 通道与通用帧

- 类名虽叫 `HuaweiL2capAncController`，实际是 Bluetooth Classic RFCOMM；SPP UUID 仍是 `00001101-0000-1000-8000-00805F9B34FB`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiL2capAncController.kt:29-36`。
- Android 连接候选顺序：secure SPP、insecure SPP，然后 SDP 中的其他控制候选 UUID，最后是隐藏通道 API 的 1..8 通道兜底：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiL2capAncController.kt:549-569`。没有“6i 固定端口 6”的结论。
- 通用切帧：`5A 00 <len_lo> <len_hi>` 开头；`len` 为小端 16 位，`frameSize = 5 + len`；从偏移 4 取 service、偏移 5 取 command；CRC 占末尾 2 字节：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:8-26`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:184-199`。CRC16/XMODEM 与 A 一致，高字节在前：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:501-519`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:222-251`。
- 因此 6i 现代命令常见 `5A 00 07 00 ...`（12 字节）、`5A 00 05 00 ...`（10 字节）、`5A 00 06 00 ...`（11 字节）；A 的 `06 00` 只是其中一种长度。
- 回包是 TLV：字段 `type:u8`、`length:u8`、`value[length]`；回复可能多帧拼接：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:202-219`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:34-65`。

### B.3 噪声控制与 6i 专属编码

- 现代写帧固定为 service `0x2B`、command `0x04`，`p1=0x01, p2=0x02`；其后第一参数区分主模式：`00`=关、`01`=降噪、`02`=通透；下一字节为子模式：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:21-41`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:60-86`。
- 6i 降噪四档协议值：智慧动态 `0x03`、轻度 `0x01`、均衡 `0x00`、深度 `0x02`；注释称 6i/5i 实机抓包与官方控件共同确认，且与 Pro 3 不同：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncLevelProfile.kt:12-28`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncLevelProfile.kt:62-67`。单测强制 6i 四档帧：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:288-305`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:227-254`。
- 6i 通透子模式：`0x01`=人声、`0x02`=标准/默认；Pro 3 默认是 `0xFF` 且可选 `FF/01`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncLevelProfile.kt:94-114`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:346-357`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:384-397`。
- 从“关闭”进入降噪/通透时，6i 与 Pro 3 / Pro 5 / 7i 都先发 `FF` 过渡子模式，再发具体档位；`FF` 不是可选档位：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiHfpController.kt:2620-2630`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:227-254`。
- 状态查询：`5A 00 05 00 2B 2A 01 00 42 7E`；回包 service `0x2B`、command `0x2A`，字段 `0x01` 长度 2，两字节为 `[subMode, mode]`；mode `0x00` 关、`0x01` 降噪、`0x02` 通透，关时子模式置空：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:14-15`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:68-86`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiL2capAncController.kt:263-301`。
- 6i 每个主/子状态都有抓包测试向量，并强制“降噪协议值 → 语义档位”的映射：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:249-264`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:293-309`。
- 6i 低层 `supportsAncDirectionDial=false`，不暴露旧 `2B/08` 九档空间方向命令：`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:118-129`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:174-183`。

### B.4 电量

- 现代 6i 电量在 RFCOMM 上查询，而不是 A 的 HFP AT：`5A 00 09 00 01 08 01 00 02 00 03 00 FB B9`，service `0x01`、command `0x08`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:5-6`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:94-95`；测试确认 6i 使用该查询：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:185-200`。
- 电量回包匹配 service `0x01`、command `0x08` 或 `0x27`；字段 `0x02` 为 `[左, 右, 盒]` 百分比，字段 `0x03` 为三路充电状态；`0x05` 是可用性语义，但 **6i 明确忽略 0x05**，保留“0% 视为不可用”的旧语义：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:10-15`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:28-66`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:213-247`。
- 6i 官方 App 电量回包测试向量（左/右/盒均 100%，未充电）：`5A001B000108010164020364646403030000000402140A0502010106010A5607`：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:153-166`。
- 6i 的 `usesReportedEarbudAvailability=false`，所以不采用 Pro 5 的字段 `0x05` 出入盒语义：`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:118-129`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:40-63`。

### B.5 手势

- 6i 路由的动作表与 FreeBuds 3 不同：双击只开放 `01` 播放暂停、`02` 下一首；三击开放 `02` 下一首、`07` 上一首、`FF` 无；`07` 在其它语义中也用于上一首，不能复用 FreeBuds 3 的 `04`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:585-720`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:780-815`。
- 设置帧为 `5A 00 06 00 01 <cmd> <side> 01 <action> <crc_hi> <crc_lo>`；双击 command `0x1F`，三击 command `0x25`；side 左 `01` / 右 `02`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:95-113`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:482-499`。
- 6i 抓包矩阵给出 4 个帧例：双击左下一首 `5A000600011F01010203C1`；双击右播放暂停 `5A000600011F0201016AF2`；三击左上一首 `5A00060001250101071726`；三击右下一首 `5A00060001250201021ED3`：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiGestureControllerTest.kt:394-427`。
- 6i 支持三击但不允许三击播放暂停，构造器返回 null：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiGestureControllerTest.kt:123-137`。
- 手势状态查询：双击 `5A000700012001000200E897`、三击 `5A0007000126010002002512`、滑动 `5A0007002B1F01000200328A`；6i 实际一次发这三条：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:21-24`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:305-326`。回包按 service/command 匹配，字段 `01`/`02` 分左右：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:101-182`。
- 6i 在代码里还暴露了滑动与长按：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:174-187`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:722-752`、`app/src/main/java/moe/chenxy/huaweipods/ui/components/HuaweiGestureControls.kt:778-804`；滑动设置为 `2B/1E`，`00`=音量、`01`=曲目、`FF`=无；长按设置为 `2B/16`，`00`=语音助手、`0A`=噪声控制、`FF`=无。带 6i 的滑动构造单测见 `app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiGestureControllerTest.kt:145-152`。这三项 Readme 主能力表只概括写“双击/三击”，代码/UI 实际更宽，需单独做 P0 取舍。
- 6i 不开放 Pro 3 的“滑动音量开关”“捏合”专属控件：`app/src/test/java/moe/chenxy/huaweipods/ui/components/HuaweiGestureControlsTest.kt:17-26`。

### B.6 低时延

- 所有支持路由共用同一 setter：开启 `5A0006002B6C010101A411`，关闭 `5A0006002B6C010100B430`，service `2B`、command `6C`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyController.kt:8-15`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyController.kt:69-70`。
- 6i 被列入“有 setter 抓包证据”的能力表：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyControllerTest.kt:34-54`；但单测只硬编码了开关帧字节，没有 6i 回包解析。
- 回读：无。共享控制回调只确认蓝牙进程写出成功，注释明确“不代表耳机协议提供了状态回读”：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyController.kt:31-38`。持久化的是“期望策略”，不是实时状态：`app/src/main/java/moe/chenxy/huaweipods/config/LowLatencyPrefs.kt:8-13`。
- 6i 热重载/重连由蓝牙进程统一处理，避免 App 自建重复连接；这是 1.9.1 的架构变化：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:37-42`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlHost.kt:188-196`、`README.md:113-115`。
- 证据边界：写命令有 6i 证据，但“耳机端效果”在 HyperOS 4 上仍待实机复测；UI 显示最近成功写入值：`.github/release-notes/1.8.3.md:13-14`。

### B.7 EQ 与连接偏好

- EQ 状态查询为 `5A0005002B4A02008C46`，回复 service `2B`、command `4A`；解析字段：`01` supported、`02` selectedId、`03` 内置 ID 列表、`05` 段数、`06` 当前曲线、`08` 自定义槽位（每槽 36 字节）：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:21-54`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:162-176`。
- 6i 实机回读的 10 段自定义 EQ 测试向量：`FREEBUDS6I_EQ_STATE`，选中槽 `0x64`、名称「全频校准」、曲线 `[40,20,10,0,10,35,25,0,10,20]`，内置 ID `[1,2,3,9]`，自定义槽 `0x64..0x66`：`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodecTest.kt:11-26`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodecTest.kt:137-145`。
- 内置音效命令 `2B/49`：默认 `01`、低音 `02`、高音 `03`、清晰人声 `09`；完整帧与校验测试：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:96-134`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodecTest.kt:55-79`。6i 页面标签在 `app/src/main/java/moe/chenxy/huaweipods/ui/components/FreeBuds6iControls.kt:43-49`。
- 自定义写入命令 `2B/49`：`01 01 <presetId>` 选槽，`02 01 0A` 指定 10 段，`05 01 <operation>`，`03 0A <10 个有符号增益>`，`04 <nameLen> <UTF-8 名称>`；6i 的 operation 为 `0x01`，可选槽 `0x64..0x66`，增益范围 `-60..60`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:56-94`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:136-145`。7i 的 operation 是 `0x00`，不可复用：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:142-143`。
- 选择已保存自定义音效时只复用刚回读的槽位/名称/曲线，不臆造参数：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:56-62`。
- 写入后的验证走重新读回：共享控制写完后 250 ms 调用 `readState()`，并用 `selectedId`、增益、名称比对：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlHost.kt:235-245`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:78-99`。
- 6i 还支持“音质优先”“双设备连接”的查询与回读；底层复用 `FreeBuds7Setting` 的帧：查询 `5A0005002BA30101F794` / 设置 `5A0006002BA2010100A5CE` / `...0101B5EF`；双设备查询 `5A0005002B2F0100A98E` / 设置 `5A0006002B2E01010037C4` / `...0101B5EF`：`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiFreeBuds7Controller.kt:172-183`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiFreeBuds7Controller.kt:219-233`、`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:31-49`、`docs/guide/getting-started.md:90-104`、`README.md:45`。

### B.8 LSPosed 挂载入口

- 总入口是 libxposed 的 `HookEntry : XposedModule()`；`onPackageLoaded` 只处理首个包，再按宿主包安装：`app/src/main/java/moe/chenxy/huaweipods/hook/HookEntry.kt:16-26`、`app/src/main/java/moe/chenxy/huaweipods/hook/HookEntry.kt:52-65`。作用域：`com.android.bluetooth`（HeadsetStateDispatcher + BluetoothUpstreamHeadsetHook）、`com.android.settings`（SettingsHeadsetHook）、`com.milink.service`（MiLinkServiceHook）、`com.xiaomi.bluetooth`（MiBluetoothToastHook + BluetoothUpstreamHeadsetHook）：`app/src/main/java/moe/chenxy/huaweipods/hook/HookEntry.kt:52-64`。
- **蓝牙详情页**：`SettingsHeadsetHook` 在 `MiuiHeadsetActivity.onCreate` / `MiuiHeadsetActivityPlugin.onCreate` 前为华为设备改 `MIUI_HEADSET_SUPPORT`、`DEVICE_ID`、`COME_FROM`：`app/src/main/java/moe/chenxy/huaweipods/hook/SettingsHeadsetHook.kt:305-335`；再 hook `MiuiHeadsetFragment` 的 `onCreateView`、`onResume`、`onServiceConnected` 注入状态与周期刷新：`app/src/main/java/moe/chenxy/huaweipods/hook/SettingsHeadsetHook.kt:593-675`；截获 `updateAncMode`、`updateAncLevel` 并改为发华为命令：`app/src/main/java/moe/chenxy/huaweipods/hook/SettingsHeadsetHook.kt:666-673`、`app/src/main/java/moe/chenxy/huaweipods/hook/SettingsHeadsetHook.kt:790-817`。
- 详情页 UI：保留原生框架但裁剪/隐藏 FreeBuds 不支持的控件；动态 `addView` 注入 `HuaweiAncLevelDialView`、通透/降噪子模式 `HuaweiAncSubModeSelectorView`，分别挂到模式按钮容器之后：`app/src/main/java/moe/chenxy/huaweipods/hook/SettingsHeadsetHook.kt:2449-2534`、`app/src/main/java/moe/chenxy/huaweipods/hook/SettingsHeadsetHook.kt:772-788`。
- **电量/BT 上游**：`BluetoothUpstreamHeadsetHook` 在 `com.android.bluetooth` 和 `com.xiaomi.bluetooth` 双向拦截 `IMiuiHeadsetService` binder 与通知电量，并接管 FreeBuds 电量：`app/src/main/java/moe/chenxy/huaweipods/hook/BluetoothUpstreamHeadsetHook.kt:58-89`、`app/src/main/java/moe/chenxy/huaweipods/hook/HookEntry.kt:52-64`。
- **超级岛**：`MiBluetoothToastHook` 在 `com.xiaomi.bluetooth` 不依赖旧的 `MiuiBluetoothNotification` 构造器，挂 `Application.attach(Context)` 注册广播接收器，旧构造器仅兜底：`app/src/main/java/moe/chenxy/huaweipods/hook/MiBluetoothToastHook.kt:520-550`。
- 超级岛通知由模块自己构造：`FocusNotification.buildV3 { island { islandProperty=1; bigIslandArea{...} } }`，通过通知 extras `miui.focus.param` 挂到系统通知，固定 tag `BTHeadset<MAC>`、id `10003`，并带 ANC 循环、断开、打开模块弹窗的 action：`app/src/main/java/moe/chenxy/huaweipods/hook/MiBluetoothToastHook.kt:174-176`、`app/src/main/java/moe/chenxy/huaweipods/hook/MiBluetoothToastHook.kt:266-321`、`app/src/main/java/moe/chenxy/huaweipods/hook/MiBluetoothToastHook.kt:339-369`。AOD 标题补丁在 `app/src/main/java/moe/chenxy/huaweipods/hook/MiBluetoothToastHook.kt:322-338`。
- 常驻电量岛/独立岛走 `FocusIslandUtil.showBatteryIsland()`，同样调用 `FocusNotification.buildV3` 的 `island{}`，id `10086`：`app/src/main/java/moe/chenxy/huaweipods/utils/FocusIslandUtil.kt:36-49`、`app/src/main/java/moe/chenxy/huaweipods/utils/FocusIslandUtil.kt:92-135`；由模块广播 `ACTION_SEND_STRONG_TOAST` 触发：`app/src/main/java/moe/chenxy/huaweipods/hook/MiBluetoothToastHook.kt:448-463`。
- **融合设备中心**（另一个宿主进程）：`MiLinkServiceHook` 挂在 `com.milink.service`，6i 音效同步入口是 `syncFreeBuds6iSoundEffectControls()`，内置 ID 白名单 `1/2/3/9` + 自定义 `0x64..0x66`：`app/src/main/java/moe/chenxy/huaweipods/hook/milink/MiLinkServiceHook.kt:803`、`app/src/main/java/moe/chenxy/huaweipods/hook/milink/MiLinkServiceHook.kt:2587`、`app/src/main/java/moe/chenxy/huaweipods/hook/milink/MiLinkServiceHook.kt:2766-2843`、`app/src/main/java/moe/chenxy/huaweipods/hook/milink/MiLinkServiceHook.kt:4944-4947`。
- 6i 的系统详情页主要采用宿主原生控件 + 模块挂 View；模块自己的 Compose 详情页使用 `FreeBuds6iControls`：`app/src/main/java/moe/chenxy/huaweipods/ui/pages/PodDetailPage.kt:418`、`app/src/main/java/moe/chenxy/huaweipods/ui/components/FreeBuds6iControls.kt:54-110`。两者不要混为同一入口。

---

## C. Orchestra：每机型一个 JSON manifest

> 仓库根：`D:\Dev\earpop-refs\orchestra\orchestra-main`；commit `606a3be40cfbc305e825e92b86830e0e5af2214b`。

### C.1 架构与字段

- 定位是 LSPosed 模块，用 JSON manifest 描述每款耳机：识别、传输、协议、功能渲染；新增机型主要是数据工作：`README.md:15-18`、`README.md:53-59`。
- 实际 app parser 支持 `schema_version` 3..4（`schema` 是旧字段名，兼容读取）：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:29-30`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:329-336`。README 说当前 schema v3，但 app 已接受 v4（AirPods Pro 2 为 v4）：`README.md:97-109`、`Orchestra/app/src/main/assets/devices/airpods-pro-2.json:1-28`。
- 顶层字段：`schema_version`、`revision`、`revision_date`、`id`、`name`、`device_type`、`manufacturer`、`model_code`、`re_model`、`match`、`channels`、`default_channel`、`platforms`、`functions[]`：示例见 `Orchestra/app/src/main/assets/devices/soundcore-space-one-pro.json:1-61`；解析入口见 `Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:329-370`。
- `match`：`name_regex`、`service_uuids_any`、可选 `model_name_prefix`；索引匹配按声明顺序首个命中：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/IndexStore.java:74-95`。`DeviceStore` 先查索引，再回退内置 JSON 名匹配：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceStore.java:136-144`。
- `channels`：命名通道，字段 `transport`（`rfcomm` / `aacp` / …）、`uuid`、`secure`、`protocol`（含 `framing` 及帧常量）；`default_channel` 指定默认通道；单个 function 可用 `channel` 覆盖：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:51-80`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:342-354`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:426-429`。
- `functions[]`：每项有 `id`、`type`（`multitoggle`/`toggle`/`list`/`slider`/`level`/`text`/`info`/`battery`）、标题/i18n、图标、`set`（`command`、`payload_template`、`option_values`、`state_values`、可选 `frames`）、`read`（`command`、`response_command`、`state_byte_index`、`value_map`、多字节 `match`）、`inject`、`ui.setting_id`、`ui.surfaces`、`conflicts_with`、`requires`、`_verified`：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:191-265`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:405-505`。
- 注入门控：只有 `implemented`（当前可渲染类型且传输有引擎）、用户启用、未被冲突压制、平台 surface 支持的 function 才会注入；未验证项默认关闭，sideload manifest 例外地全部开放：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:136-158`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceStore.java:215-226`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:508-579`。

### C.2 加载与来源优先级

- manifest 由 `ManifestRepository` 统一解析，优先级：sideload（`filesDir/sideload`）> 下载缓存（`filesDir/manifests`）> 内置 seed（`assets/devices`）：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ManifestRepository.java:15-18`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ManifestRepository.java:30-46`。
- 在线目录索引是 `index.json`，按厂商分组，每机型带 `id`、`name`、`schema_version`、`revision`、`match`、`transports`、`counts`、`url`、`sha256`：`Orchestra/app/src/main/assets/index.json:1-35`；`IndexStore` 解析与匹配：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/IndexStore.java:19-28`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/IndexStore.java:44-95`。
- 应用层 `DeviceDef.loadById()` 取原文并 `parse()`；`DeviceDef.forAddress()` 通过已启用 MAC→deviceId 映射加载：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:303-322`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceStore.java:162-198`。

### C.3 驱动 / codec 选择

- `ControlEngine` 是统一接口；实现有 RFCOMM(Soundcore)、AACP、SHOKZ、SAMSUNG、BOSE、OPO、SONY：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ControlEngine.java:5-28`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ControlEngine.java:30-270`。
- 选择顺序：先看 function 的 `framing`（来自 channel 的 `protocol.framing`），命中则按 framing 选引擎；未命中再按 transport 选：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ControlEngine.java:272-286`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:426-429`。
- 关键：`forTransport("rfcomm")` 返回 Soundcore 的 `RFCOMM` 引擎；未知 framing 仍回退到 transport，因此仅写一个 `"framing":"huawei_0x5a"` 而代码里没有对应引擎，会错误落到 Soundcore 帧：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ControlEngine.java:260-286`。
- `set.frames` 确实是“逐字节回放抓包帧”的通用字段，但消费方当前是 `ShokzEngine`：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:205-213`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceDef.java:469-477`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ShokzEngine.java:24-34`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ShokzEngine.java:72-93`。其它引擎仍按自己的 framing 重新构造帧；不存在自动按 CRC 重算的通用字节引擎。
- `DeviceStore` 的 `enabledMap` 用 MAC 绑定 manifest，按用户启用；`last_state` 保存乐观回退状态：`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceStore.java:32-44`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceStore.java:162-198`、`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/DeviceStore.java:273-300`。

### C.4 华为 / FreeBuds 条目

- 全仓在 JSON / Markdown / Java / Kotlin 中检索 `Huawei|FreeBuds|huawei|freebuds|荣耀` 为 **0 命中**。内置 `assets/devices` 的机型覆盖 Apple、Soundcore、Bose、Samsung、realme、Shokz、Sony；`framework/devices` 只有 Soundcore 两款；内置 `assets/index.json` 亦无华为厂商分组：`Orchestra/app/src/main/assets/index.json:5-733`、`framework/catalog.json:1-32`、`framework/devices/soundcore-space-one-pro.json:1-30`。
- 因此 C 可直接借鉴的是 manifest 结构与加载/门控机制，**没有**可复用的华为命令、CRC、RFCOMM 端口、ANC 档位或 6i 验证结论。
- 文档漂移：`framework/SCHEMA.md:1-41` 仍写 schema v2、`transport`/`protocol` 顶层；实际 app 已是 `channels[]` 结构并接受 v3/v4（见 C.1）。实现结论应以 `DeviceDef.java` 为准，文档仅作设计说明。

---

## 命令表候选（华为 0x5A）

> 证据列约定：`6i抓包` = B 的单测字符串或注释明确写为 6i / 官方 App 抓包；`现代家族抓包` = 测试或注释称现代机型，未逐台列出 6i；`Pro3抓包` = 明确 Pro 3 测试向量；`Pro4抓包` = 明确 Pro 4；`代码路径` = 代码支持但当前仓未找到对应 6i 回包证据；`文档` = README/指南声明。  
> 表中路径均相对 **B 仓库根**，commit `5d78d64596283b7cc16e3984e26c9856110d02f7`。方向 `H→E` 为手机/主机到耳机；`E→H` 为回包。`readback` 写“有”时必须区分是回包确认还是仅写出确认。

| 功能 | command | payload / 完整帧 | 方向 | readback | source（路径:行） | verified / 证据 |
|---|---|---|---|---|---|---|
| 电量查询 | service `01` / cmd `08` | `5A0009000108010002000300FBB9` | H→E | 有：service `01`，cmd `08` 或 `27`；TLV `02` 三路电量、`03` 三路充电；6i 忽略 `05` | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:5-6,94-95`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:10-15,28-66`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:153-166,213-247` | **6i抓包**（官方 App 回包向量）；查询本身被 6i 单测覆盖 |
| 型号 / DeviceInfo 查询 | service `01` / cmd `07` | `5A00210001070100020003000400050006000700080009000A000B000C000F0018001900DFF3` | H→E | 有：DeviceInfo TLV；用于解析 modelId | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:7-13,97-101`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:257-270`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiDeviceInfoRoutePolicy.kt:13-16` | **现代家族抓包**；6i modelId `000153` 有官方配置/身份映射 |
| ANC 状态查询 | service `2B` / cmd `2A` | `5A0005002B2A0100427E` | H→E | 有：字段 `01` len=2，`[subMode, mode]`；mode `00/01/02` = 关/降噪/通透 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:14-15,103-104`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:68-86`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiL2capAncController.kt:263-301` | **6i抓包**：7 种状态回包均有测试向量（`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:249-264`） |
| 关闭 ANC / 关闭噪声控制 | service `2B` / cmd `04` | `5A0007002B0401020000D22D` | H→E | 设置后用 ANC 查询确认 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:21-24,60-86`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:77-87` | **6i抓包** |
| 开启 ANC（进入过渡） | service `2B` / cmd `04` | `5A0007002B04010201FFFFEC` | H→E | 设置后用 ANC 查询确认；`FF` 是过渡子模式 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:21-24`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiHfpController.kt:2620-2630`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:227-254` | **6i抓包**（与 Pro 3 / Pro 5 / 7i 共用过渡向量） |
| 降噪档位 | service `2B` / cmd `04` | 智慧动态 `03`: `5A0007002B0401020103D17F`；轻度 `01`: `...0101F13D`；均衡 `00`: `...0100E11C`；深度 `02`: `...0102C15E` | H→E | 有：改档后 `2B/2A` 查询的 subMode 为 `03/01/00/02` | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:25-35,73-79`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncLevelProfile.kt:12-21`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:288-305`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:293-309` | **6i抓包 + 官方控件语义**；与 Pro 3 映射不同（见下） |
| 通透标准 / 人声 / 进入过渡 | service `2B` / cmd `04` | 标准 `02`: `5A0007002B0401020202940D`；人声 `01`: `5A0007002B0401020201A46E`；过渡 `FF`: `5A0007002B04010202FFAABF` | H→E | 有：`2B/2A` 查询 mode=`02`，subMode=`02/01` | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncPackets.kt:36-41,82-84`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:346-357,384-397`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:257-258` | **6i抓包**；标准默认 `02`，Pro 3 默认 `FF` |
| 双击设置 | service `01` / cmd `1F` | `5A000600011F<side>01<action><crc_hi><crc_lo>`；6i 动作：`01` 播放暂停、`02` 下一首 | H→E | 有：查询 service `01` / cmd `20`，回包字段 `01`/`02` 左右 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:95-113,305-326,482-499,585-720,780-815`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiGestureControllerTest.kt:394-427` | **6i抓包矩阵**：`5A000600011F01010203C1`（左/下一首）、`...011F0201016AF2`（右/播放暂停） |
| 三击设置 | service `01` / cmd `25` | `5A0006000125<side>01<action><crc_hi><crc_lo>`；6i 动作：`02` 下一首、`07` 上一首、`FF` 无 | H→E | 有：查询 service `01` / cmd `26`，回包字段 `01`/`02` 左右 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:95-113,305-326,780-815`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiGestureControllerTest.kt:394-427` | **6i抓包矩阵**：`5A00060001250101071726`、`5A00060001250201021ED3`；三击播放暂停被拒绝（测试 131-137） |
| 手势状态查询（双击/三击/滑动） | `01/20`、`01/26`、`2B/1F` | `5A000700012001000200E897`；`5A0007000126010002002512`；`5A0007002B1F01000200328A` | H→E | 有：按 command 匹配、解析左右字段 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:21-24,305-326`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParser.kt:101-182` | **6i代码实际发送三查询**；回包解析路径明确，6i 单独每帧回包向量未在本报告所列测试中出现 |
| 滑动设置（6i UI 开放） | service `2B` / cmd `1E` | `5A0006002B1E<side>01<action><crc_hi><crc_lo>`；`00` 音量、`01` 曲目、`FF` 无 | H→E | 查询 `2B/1F`；`readback` 依赖手势刷新 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:115-130,722-752`；`app/src/main/java/moe/chenxy/huaweipods/ui/components/HuaweiGestureControls.kt:778-804`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiGestureControllerTest.kt:145-152` | **6i UI 开放、构造器有测试向量**；但 README 6i 主能力表只写双击/三击，属补充证据 |
| 长按设置（6i UI 开放） | service `2B` / cmd `16` | `5A0006002B16<side>01<action><crc_hi><crc_lo>`；`00` 语音助手、`0A` 噪声控制、`FF` 无 | H→E | 6i 的手势查询列表不含长按 command `17`；`buildGestureStateQuery(6i)` 只发双击/三击/滑动 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiGestureController.kt:174-187,305-326,817-873`；`app/src/main/java/moe/chenxy/huaweipods/ui/components/HuaweiGestureControls.kt:788-793` | **代码路径 / UI 开放**；没有找到 6i 长按回读向量，按 set-only 处理更稳 |
| 低时延开 | service `2B` / cmd `6C` | `5A0006002B6C010101A411` | H→E | **无可靠回读**；仅蓝牙进程写出确认，持久化 desired 值，重连重发 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyController.kt:8-15,31-38,61-63`；`app/src/main/java/moe/chenxy/huaweipods/config/LowLatencyPrefs.kt:8-13`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyControllerTest.kt:34-54` | **6i setter 能力有抓包证据**；HyperOS 4 上耳机端效果仍待复测（`.github/release-notes/1.8.3.md:13-14`） |
| 低时延关 | service `2B` / cmd `6C` | `5A0006002B6C010100B430` | H→E | 同上，无可靠回读 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyController.kt:13-14`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiLowLatencyControllerTest.kt:22-31` | 同上 |
| EQ 状态查询 | service `2B` / cmd `4A` | `5A0005002B4A02008C46` | H→E | 有：TLV `01` supported、`02` selectedId、`03` 内置列表、`05` 段数、`06` 曲线、`08` 自定义槽 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:21-54,162-176,179-196`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodecTest.kt:11-26` | **6i抓包回读**：10 段、自定义槽名称/曲线均有向量 |
| 内置音效选择 | service `2B` / cmd `49` | `5A0006002B490101<id><crc_hi><crc_lo>`；6i：默认 `01`、低音 `02`、高音 `03`、清晰人声 `09` | H→E | 有：写后重读 `2B/4A`，校验 selectedId | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:96-134`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodecTest.kt:55-79`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlHost.kt:235-245`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:86-93` | **6i抓包/回读验证**；4 个完整帧有测试 |
| 自定义 EQ 写入 | service `2B` / cmd `49` | body：`2B 49 01 01 <slot> 02 01 0A 05 01 <op> 03 0A <10 个有符号增益> 04 <nameLen> <UTF-8>`；6i `op=01`，slot `64..66`，gains `-60..60` | H→E | 有：写后 `2B/4A` 重读，校验 selectedId=`64`、gains、name | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:56-94,136-145`；`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodecTest.kt:28-53`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:86-93` | **6i 抓包 + 构造向量**；7i 的 operation 为 `00`，不可混用 |
| 音质优先 | `2B/A3` 查询、`2B/A2` 设置 | 查询 `5A0005002BA30101F794`；关 `5A0006002BA2010100A5CE`；开 `5A0006002BA2010101B5EF` | H→E | 有：按 `2B/A3` 状态回复解析 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiFreeBuds7Controller.kt:172-183,219-233`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:31-49`；`docs/guide/getting-started.md:94` | **文档列为 6i 支持、按回读显示**；底层帧与 FreeBuds 7 共用枚举，单独 6i 抓包文件未在仓内找到 |
| 双设备连接 | `2B/2F` 查询、`2B/2E` 设置 | 查询 `5A0005002B2F0100A98E`；关 `5A0006002B2E01010037C4`；开 `5A0006002B2E01010127E5` | H→E | 有：按 `2B/2F` 状态回复解析 | `app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiFreeBuds7Controller.kt:172-183,219-233`；`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiSharedControlPolicy.kt:31-49`；`docs/guide/getting-started.md:94` | 同上，**6i 文档声明支持、按回读显示** |

**证据分级提醒**：

- 6i 的 ANC 写/读、电量、EQ、双击/三击包、低时延 setter 有明确 6i 测试向量或注释；其中低时延只有写。
- Pro 3 / Pro 4 在现代 B 里有独立实证，但只能作为“同族但不同映射”的对照：Pro 3 四档为 `adaptive=01/light=00/balanced=02/deep=03`（`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncLevelProfile.kt:23-28`、`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:307-322`）；Pro 4 只做开关两态、无 ANC 状态回读（`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:123-133,272-285`、`README.md:49`）。不要把 Pro 3/4 的映射或能力泛化到 6i。

---

## 对 P0 设备 JSON 的设计建议（FreeBuds 6i）

1. **识别键优先 `modelId`，名称为辅**：`modelId: "000153"`；名称归一化后 `huaweifreebuds6i` / `freebuds6i`。不要只用蓝牙名，改名设备在 B 里通过地址绑定路由（`README.md:74`、`docs/support/index.md:61`）。
2. **传输层写清楚是 Classic RFCOMM/SPP**：UUID `00001101-0000-1000-8000-00805F9B34FB`，无固定端口证据；可声明 fallback `secure SPP / insecure SPP / 1..8`，但把“6i 实际命中哪个”留作未验证运行时观察。不要抄 A 的 Windows `port=0` 当成 6i 结论。
3. **通用帧描述参数化**：`5A 00 len_lo len_hi service ... crc_hi crc_lo`，`len` 小端、总长 `5+len`，CRC16/XMODEM 高字节在前。不要沿用 A 的固定 11 字节结构。
4. **每个能力带“读策略”字段**：至少区分 `readback_verified`（6i ANC、EQ、电量、连接偏好）、`set_then_read`（ANC 过渡、EQ 写入后回读）、`write_only_optimistic`（低时延）、`unsupported`（Pro 4 状态回读）。这会直接决定 UI 是否显示实时状态或仅显示“已保存策略”。
5. **每个能力保留该机型的值映射和默认值**：6i 四档 `ADAPTIVE=3/LIGHT=1/BALANCED=0/DEEP=2`；通透默认 `STANDARD=2`、`VOICE=1`；从关切入时先发 `FF` 过渡。映射不要做成全局枚举。
6. **把“写出确认”和“设备状态”分开**：6i 低时延只保存成功写入的 desired 值，重连后重发，UI 不得用开/关实时状态文案（`app/src/main/java/moe/chenxy/huaweipods/config/LowLatencyPrefs.kt:8-13`、`.github/release-notes/1.8.3.md:13-14`）。
7. **电量解析带机型开关**：RFCOMM `01/08` 查询，字段 `02/03` 为电量/充电；6i 不采用 `05` 的 Pro 5 出入盒语义，0% 继续视为不可用（`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiRfcommResponseParserTest.kt:213-235`）。A 的 HFP AT 只留作老 FreeBuds 3 兼容路径。
8. **EQ 用语义结构而非只存整帧**：10 段有符号增益、名称 UTF-8、槽 `0x64..0x66`、6i operation `0x01`、内置 ID `1/2/3/9`；读回结构含 supported/selectedId/builtInIds/gains/name。整帧只适合作为测试 fixture。
9. **P0 阶段先固定 6i 单一机型**：手势方面优先双击/三击、ANC、电量、EQ、低时延、连接偏好；滑动/长按/佩戴检测在 B 的 UI 已开放但文档摘要不完整，建议标 `evidence: code_only` 后逐项实测，避免一次纳入过多未验证控制。
10. **每条能力带证据元数据**：`verified` 等级（captured_6i / captured_family / code_only / doc_only）、来源路径与行、commit、是否仅有 setter、是否已验证回读、待测项。这比单一 `verified:true` 更能防止把 Pro 3/4 或 FreeBuds 3 的旧结论混进 6i。

### P0 JSON 形状建议（示意，值均来自上表）

```json
{
  "schema": 1,
  "id": "huawei-freebuds-6i",
  "model_id": "000153",
  "identity": {
    "normalized_names": ["huaweifreebuds6i", "freebuds6i"],
    "address_binding_fallback": true
  },
  "transport": {
    "kind": "rfcomm_spp",
    "uuid": "00001101-0000-1000-8000-00805F9B34FB",
    "port": null,
    "fallback": ["secure_spp", "insecure_spp", "channels_1_8"]
  },
  "framing": {
    "kind": "huawei_0x5a",
    "header": "5A00 + u16_le length",
    "total_size": "5 + length",
    "crc": { "algorithm": "crc16_xmodem", "poly": "1021", "init": "0000", "byte_order": "hi_lo" }
  },
  "features": {
    "anc": {
      "read": { "frame": "5A0005002B2A0100427E", "response": "2B/2A" },
      "levels": { "adaptive": 3, "light": 1, "balanced": 0, "deep": 2 },
      "transparency": { "standard": 2, "voice": 1, "transition": 255 },
      "evidence": "captured_6i"
    },
    "battery": {
      "query": "5A0009000108010002000300FBB9",
      "useField05Availability": false,
      "evidence": "captured_6i"
    },
    "low_latency": {
      "on": "5A0006002B6C010101A411",
      "off": "5A0006002B6C010100B430",
      "readback": "none",
      "display": "last_successful_write_and_reapply",
      "evidence": "setter_captured_6i"
    }
  }
}
```

## 对多机型 manifest 设计的建议

- **一份 JSON 一个型号，但必须共享 codec 引擎**：C 已证明“少写代码”的边界；新增 `protocol.framing` 前要先在驱动注册表有对应引擎（`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ControlEngine.java:260-286`）。华为可做一个 `huawei_0x5a` codec，负责长度、CRC、TLV、分包读取；manifest 只提供每个 command 的 service/opcode、参数编码器、读回选择器和值映射。
- **不要只存裸帧**：ANC/EQ 的参数随用户选择变化，裸帧仅用于抓包测试或固定选项；C 的 `frames` 是 Shokz 专用回放策略（`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ShokzEngine.java:24-34`），不能替代华为的 CRC 重算和 EQ 变长编码。
- **把能力当对象而不是扁平函数数组**：华为 ANC 是 `mode + submode + transition` 的组合，EQ 是 `slot + gains + name + operation`。建议 manifest 的 feature 带 `write`/`read`/`values`/`defaults`/`readback`/`evidence`，避免 C 那种 `option_values` 难以表达多字段命令。
- **读回策略与证据是 manifest 一等字段**：`readback: verified | set_then_read | write_only | none`；`evidence: captured | code_only | doc_only`；`source: "repo:path:line@commit"`。这样 6i 低时延不会误显示为实时状态，Pro 4 也不会错误继承 6i 读回。
- **按机型隔离值映射**：ANC 四档、通透子模式、EQ ID、手势动作、低时延支持都按 model 覆写；共享协议引擎、独立 capability 数据。B 的 `HuaweiAncLevelProfile` 明确警告同一协议值在不同耳机语义不同（`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiAncLevelProfile.kt:3-5`）。
- **加载优先级采纳 C 三层**：sideload（调试，最高）> 本地下载缓存 > 内置 seed；manifest 校验 `schema_version`、`id`、`revision`、`sha256`，按 MAC 绑定但用 `modelId` 确认身份，避免改名/误选串机型（`Orchestra/app/src/main/java/io/github/thelok1s/orchestra/ManifestRepository.java:15-46`、`README.md:118-130`）。
- **平台字段独立**：C 的 `platforms` 是 ROM/宿主注入绑定（`soundcore-space-one-pro.json:33-60`），不要把 HyperOS 的包名、类名和协议能力混在同一层。earpop 可让 `platforms.hyperos` 描述 scope、Hook 入口和 UI surface，`protocol` 层保持可移植。
- **P0 先做“可回放测试向量 + 单机型 profile”**：把 6i 的 7 个 ANC 回包、电量回包、EQ 状态、手势矩阵放进自动化测试，再开放写操作；对 C 的 manifest 解析器来说，先扩 schema 支持 `readback` / `evidence` / 复合 feature，再接入华为引擎。

## 6i 与 Pro 3 / Pro 4 的已知或高可信差异

1. **帧长度**：FreeBuds 3 的 A 文档为固定 `len=6` 的 11 字节；6i 现代命令多为 `len=7` 或 `len=5`，由长度字段切帧（B.2）。Pro 3 / Pro 4 在现代 B 中同样使用可变长度框架，但仍应按各自 command 帧处理。
2. **ANC 四档映射**：6i `ADAPTIVE=03, LIGHT=01, BALANCED=00, DEEP=02`；Pro 3 `ADAPTIVE=01, LIGHT=00, BALANCED=02, DEEP=03`（B.3）。同一 UI 选项不能共用协议值表。
3. **通透**：6i 支持 `STANDARD=02`、`VOICE=01`，默认 `02`；Pro 3 的可用/过渡值为 `FF/01`，默认 `FF`；Pro 4 的公开能力只有降噪/关闭（`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:154-160`）。6i 的 `02` 标准通透不能直接发给 Pro 3。
4. **状态回读**：6i 有 `2B/2A` 查询和全套抓包回包；Pro 4 没有已验证的 ANC 状态回读（`currentStateQuery(Pro4)` 返回 null，`app/src/test/java/moe/chenxy/huaweipods/pods/HuaweiAncPacketsTest.kt:272-285`；README 第 49 行）。Pro 3 有状态查询，适合作为“可回读但映射不同”的对照，而不是 6i 的替代。
5. **手势**：6i 的常用映射是双击 `01/02`、三击 `02/07/FF`，动作数值不同于 FreeBuds 3 的 `04` 下一首；Pro 3 额外有捏合、滑动音量开关、长按专属码，6i 的 UI 单测明确不开放这两类 Pro 3 开关（`app/src/test/java/moe/chenxy/huaweipods/ui/components/HuaweiGestureControlsTest.kt:17-26`）。
6. **EQ**：6i 有 4 个内置 ID `1/2/3/9`、10 段自定义、槽 `0x64..0x66`、operation `01`；Pro 3 不在 EQ 状态读/内置音效白名单里（`app/src/main/java/moe/chenxy/huaweipods/pods/HuaweiEqualizerCodec.kt:102-160`），不能把 6i EQ 能力或 operation 套到 Pro 3 / Pro 4。
7. **低时延**：6i 与 Pro 3 都有 `2B/6C` setter 证据；6i 的回读为“无可靠状态回读”，效果在 HyperOS 4 待复测。Pro 4 在能力表里没有低时延控制标记（`app/src/main/java/moe/chenxy/huaweipods/pods/DeviceCapabilities.kt:154-160`），不应继承该命令。
8. **连接偏好**：6i 支持音质优先/双设备并回读；Pro 3 / Pro 4 的 README 能力表没有这两项。P0 可以给 6i 做，但不要把这两条加入华为通用基线。
9. **仍有待 P0 真机确认的点**：6i 实际命中的 RFCOMM 通道/secure 与否、长按/滑动/佩戴检测的写入效果与回读、低时延的耳机端听感、HyperOS 不同版本 UI 的可见控件差异。上述点在本报告中按“代码/抓包/文档”分别标注，未把它们伪装成 6i 全量实测。
