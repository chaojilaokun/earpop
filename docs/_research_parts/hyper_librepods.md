# HyperEars 与 LibrePods P0 只读侦察

> 范围：仅分析本机两份参考快照，未修改参考仓库，未联网读取 issue 正文。
>
> - **H** = `D:\Dev\earpop-refs\HyperEars\HyperEars-main`，任务给定 commit `3bf2eb240d56b574a594288d548f5ab9d6c2871c`。
> - **L** = `D:\Dev\earpop-refs\librepods\librepods-main`，任务给定 commit `89356c08cea3db0b6b54792d9329d09a87cc85fa`。
> - 两份快照均不含 `.git` 目录，本机也没有可用的 `git` 命令，故 commit 采用任务给定值，未能用本地 git 元数据复核。
> - 下文路径均相对于各自仓库根；`H@3bf2eb2` / `L@89356c0` 为对应 commit 的短标识。检索结论只覆盖这两份快照。

---

## A. HyperEars

### A.1 定位与结论

- HyperEars 是面向小米澎湃 OS 融合设备中心的 LSPosed 模块，不是独立 Android 弹窗 App（`H@3bf2eb2`，`README.md:11`）。
- 项目按 **GPL-3.0-only** 发布（`H@3bf2eb2`，`README.md:9`、`README.md:68-80`）。
- 华为适配明确列出 FreeBuds 5i、FreeBuds Pro 3、FreeBuds 4、FreeClip、FreeClip 2，以及“其他 FreeBuds / FreeClip / FreeLace”家族探测；**没有 FreeBuds 6i，也没有 FreeBuds Pro 4 专属条目**（`H@3bf2eb2`，`docs/models.md:138-147`、`integration/src/main/java/dev/hyperears/integration/EarbudAdapterRegistry.kt:137-142`）。
- 这里的“4”是 **HUAWEI FreeBuds 4**（非 Pro 4），资料依据为“公开实现”（`H@3bf2eb2`，`docs/models.md:144`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:83-87`）。

### A.2 SDP / RFCOMM 传输

- `protocol` 的华为文件是纯 SPP 线缆编解码器，只定义 RFCOMM SPP 上的帧、CRC、TLV 和流式分帧，不含 SDP PDU 解析（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:3-27`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:203-257`）。
- 机型可声明两类 RFCOMM 端点：`ServiceUuid(uuid, id)` 或固定 `Channel(number, secure)`（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/EarbudModel.kt:377-389`）。
- UUID 端点走 Android 公共 API `createRfcommSocketToServiceRecord(UUID.fromString(...))`，由系统完成 UUID→SDP→RFCOMM 通道解析；固定通道端点通过反射调用隐藏的 `createRfcommSocket` / `createInsecureRfcommSocket`（`H@3bf2eb2`，`system-module/src/main/java/dev/hyperears/runtime/EarbudChannel.kt:153-169`）。
- 快照内未发现自写 SDP PDU 解析器，也未发现调用 `fetchUuidsWithSdp` / `getUuids`；华为机型全部声明固定通道，而非 `ServiceUuid` 端点（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:45-50`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:166-169`）。
- 已用通道：Pro 3 为 **1**（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:5-9`）；5i 为 **16**（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebuds5iAdapter.kt:3-7`）；FreeBuds 4、两代 FreeClip 为 **1**；家族候选按 **1、16** 依次试探（`H@3bf2eb2`，`docs/compatibility.md:74-77`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:83-87`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:117-120`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:142-145`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:166-169`）。
- FreeClip 2 的资料记录其 RFCOMM 1 对应标准 SPP UUID `00001101-0000-1000-8000-00805f9b34fb`（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:182-185`）。

### A.3 `0x5A` 帧、TLV 与 CRC

文档与源码共同给出的帧布局（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:14-26`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:6-19`）：

```text
5A <len:2BE> 00 <cmd:2> <param TLVs...> <crc:2>
```

- `5A` 是帧魔数；长度字段为大端 16 位（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:111-118`）。
- `len` 从固定 `00` 计到最后参数末字节，**不含 CRC**；总帧长 = `len + 5`；构造时 `len = bodySize + 1`，其中 `bodySize = cmd(2) + Σ(type 1 + length 1 + value)`（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:109-129`）。
- 参数字节为 `<type:1> <length:1> <value:length>`，空参数为 `<type> 00`，顺序保留（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:23`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:119-125`）。
- CRC 为 **CRC-16/XMODEM**：poly `0x1021`、init `0x0000`、无反射、无最终异或，覆盖 CRC 之前全部字节；CRC 按大端追加到末尾两字节（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:126-145`）。标准测试向量 `"123456789"` 的 CRC 为 `0x31C3`（`H@3bf2eb2`，`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:253-257`）。
- `parseFrame` 检查最小长度、`5A`、`len + 5` 是否等于实际长度、固定 `00`、CRC、TLV 边界及重复 type；全部通过才返回帧（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:147-168`）。
- `Decoder` 支持流式半帧、粘包、前导噪声重同步；`len < 4` 的小帧整帧丢弃；长度 > 4096 或固定位不是 `00` 时后移一字节重试（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:203-245`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:263-269`）。
- CRC 校验在 `parseFrame` 中完成；适配器的 `offer` 先调用 `parseFrame`，失败即跳过，合法帧才产生状态事件（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:249-251`）。

源码测试中的完整帧（均为源码原样十六进制，`H@3bf2eb2`，`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:13-42`、`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:72-94`）：

```text
电量查询          5A 00 09 00 01 08 01 00 02 00 03 00 FB B9
噪声状态查询      5A 00 07 00 2B 2A 01 00 02 00 1D 33
主动电量推送示例  5A 00 14 00 01 27 01 01 40 02 03 10 20 30 03 03 00 01 00 04 02 14 0A E0 04
关闭模式写入      5A 00 07 00 2B 04 01 02 00 00 D2 2D
```

### A.4 命令表候选

说明：`payload` 列只写命令 `cmd` 后的参数 TLV，不重复外层帧头和 CRC；十六进制中的 `<...>` 是来源文档的字段占位，不是可发送字面量。`2B 2A` 回传是 **`[level, mode]`**，`2B 04` 写入是 **`[mode, level]`**（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:54-62`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:86-97`、`docs/huawei-freebuds-protocol.md:69-79`、`docs/huawei-freebuds-protocol.md:126-138`）。

| 功能 | command | payload | 方向 | readback | source（路径:行） | verified / 证据（含 Pro 3、FreeBuds 4、5i 与 6i 区分） |
|---|---|---|---|---|---|---|
| 电量查询 | `01 08` | `01 00 02 00 03 00`（依次查询 TLV 1/2/3） | 主机→耳机 | 读 `01 08` 响应或接收 `01 27` 推送 | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:29`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:76-79`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:13-17` | Pro 3、5i 文档列为实机验证电量；FreeBuds 4 为公开实现；查询帧有源码测试向量。**6i：无专属条目、无证据。** |
| 电量响应 | `01 08` | 文档格式 `01 01 <global> 02 03 <left> <right> <case> 03 03 <...>`；参数 3 任一字节为 `01` 即整机充电 | 耳机→主机 | 无需再读；可主动 `01 08` 刷新 | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:170-186`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:72-82`、`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:96-116`；`docs/huawei-freebuds-protocol.md:54-67` | 源码测试覆盖 Pro 3 组件/充电向量、旧式仅整机、0% 未连接；另有 5i 实机证据（`docs/huawei-freebuds-protocol.md:9`）。Pro 3/5i 实机验证“电量”；**6i：无证据。** |
| 电量主动推送 | `01 27` | 与电量响应同形；测试帧 `01 01 40 02 03 10 20 30 03 03 00 01 00 04 02 14 0A` | 耳机→主机 | 无 | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:30`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:170-186`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:84-94`；`docs/huawei-freebuds-protocol.md:32-33` | 文档称连接后主动推送；测试覆盖解码。Pro 3/5i 电量实机证据为整体口径，**未给出 6i 证据，也无独立 6i 推送捕获。** |
| 噪声状态查询 | `2B 2A` | `01 00 02 00` | 主机→耳机 | 本身就是读请求 | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:31`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:81-84`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:20-25` | 完整查询帧有测试向量；Pro 3、5i 实机验证三态读写。FreeBuds 4 profile 仅开放 ANC/OFF。**6i：无证据。** |
| 噪声状态回传 | `2B 2A` | `01 02 <level> <mode>`；mode `00` 关闭、`01` 降噪、`02` 通透 | 耳机→主机 | 写入后重发 `2B 2A` | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:35-39`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:188-201`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:127-161` | 测试覆盖 mode/level 组合向量；Pro 3 档位映射见适配器。5i 三态实机，型号档位失败（`docs/huawei-freebuds-protocol.md:100-124`）。**6i：无证据。** |
| 噪声模式写入（关闭/降噪/通透） | `2B 04` | 关闭 `01 02 00 00`；降噪保持档位 `01 02 01 FF`；通透保持档位 `01 02 02 FF` | 主机→耳机 | `2B 2A` | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:86-93`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:28-42`；`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:234-240` | Pro 3 有参考帧测试、5i 三态为抓包确认并实机复核（`docs/huawei-freebuds-protocol.md:100-109`）。FreeBuds 4 profile 仅 ANC/OFF，不开放通透（`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:330-332`）。**6i：无证据。** |
| Pro 3 降噪档位写入 | `2B 04` | 参数 1 的 value 为 `[01, level]`：`01 00` 均衡、`01 01` 舒适、`01 02` 超强、`01 03` 动态 | 主机→耳机 | `2B 2A` | H@3bf2eb2 `integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:47-53`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:70-92`；`integration/src/main/java/dev/hyperears/integration/HuaweiAncLevel.kt:37-45`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:44-61` | **仅 Pro 3 开放**；5i 档位只是抓包候选，设备测试失败（`docs/huawei-freebuds-protocol.md:111-124`、`docs/compatibility.md:76-77`）。**6i：无证据，不应复用此能力声明。** |
| Pro 3 通透档位写入 | `2B 04` | value `[02, 01]` 人声增强；`[02, 02]` 通透均衡 | 主机→耳机 | `2B 2A` | H@3bf2eb2 `integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:47-53`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:77-92`；`integration/src/main/java/dev/hyperears/integration/HuaweiAncLevel.kt:37-45`；`protocol/src/test/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodecTest.kt:62-69` | **仅 Pro 3 开放**。**6i：无证据。** |
| 设备侧模式变更通知 | `2B 03` | 源码只比较 command，不解析参数；具体 payload 形态未在本地资料固定 | 耳机→主机 | 置 `pendingNoiseRefresh`，由 `drainImmediateCommands()` 重发 `2B 2A` | H@3bf2eb2 `protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:33`；`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:243-255`；`docs/huawei-freebuds-protocol.md:152-154` | 文档记录 Pro 3 双设备连接时两端收到通知并重读；5i 主动通知机制仍待更多样本（`docs/huawei-freebuds-protocol.md:193-194`）。**6i：无证据。** |
| 设备信息帧（观察但未建模） | `01 07` | 本地文档未固定；参考客户端读取参数 0..31 | 未建模 | 无 | H@3bf2eb2 `docs/huawei-freebuds-protocol.md:189-192` | 仅记为已观察但当前不消费；**Pro 3/4 与 6i 均无本仓库可复用解析器，6i 无证据。** |

Pro 3 档位枚举和类型定义另见 `H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiAncLevel.kt:7-14`、`integration/src/main/java/dev/hyperears/integration/HuaweiAncLevel.kt:60-83`。FreeBuds 5i 的三态写入证据是 `[00,00]` 关闭、`[02,FF]` 透传、`[01,FF]` 降噪；其四档候选 `[01,00]`～`[01,03]` 未稳定通过设备测试（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:100-124`）。

### A.5 机型注册、能力配置与验证边界

- 机型不是独立 manifest JSON，而是编译进 Kotlin 注册表 + `AdapterDefinition` + profile；注册顺序中华为为 5i、Pro 3、FreeBuds 4、FreeClip、FreeClip 2、家族候选（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/EarbudAdapterRegistry.kt:99-156`、`integration/src/main/java/dev/hyperears/integration/EarbudAdapterRegistry.kt:137-142`）。
- 精确匹配使用规范化名称：Pro 3 为 `huaweifreebudspro3` / `freebudspro3`，FreeBuds 4 为 `huaweifreebuds4` / `freebuds4`，5i 为 `huaweifreebuds5i` / `freebuds5i`（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:17-26`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:95-104`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebuds5iAdapter.kt:17-26`）。
- 家族候选按名称前缀 `huaweifreebuds`、`freebuds`、`huaweifreeclip`、`freeclip`、`huaweifreelace`、`freelace` 匹配，依次尝试通道 1、16，profile 为 ANC/OFF/TRANSPARENCY 三态且无 Pro 3 扩展（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:166-195`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:334-340`）。
- 因此按名称看，`HUAWEI FreeBuds 6i` **可能落入家族候选**（以规范化名称前缀为前提），但这只是候选匹配规则，不是 6i 兼容性或固定通道的证据。
- FreeBuds 4 profile 仅 `ANC, OFF`；5i 为 `ANC, OFF, TRANSPARENCY` 且无扩展；Pro 3 为三态并叠加 Pro 3 档位扩展（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:330-340`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebuds5iAdapter.kt:4-9`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:95-98`）。
- 证据分级记录：5i 为“识别、电量与三态读写、卡片回读”实机记录；Pro 3 为“电量、三态与降噪档位”贡献者实测，设备 T0018 / T0018C（`H@3bf2eb2`，`docs/verification.tsv:24-25`）。
- 对 FreeClip，文档明确警告：固件即使对 `2B 04` 回显 `2B 2A`，也不代表有降噪/通透硬件；其电量-only profile 不查询、不发布噪声能力（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:158-168`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:108-121`）。
- 握手以有效响应确认能力：收到 CRC、结构、字段合法的电量帧才开放电量/协议；模式能力只在对应 profile 且合法模式回报后开放；Pro 3 档位只经 `huawei.freebuds_pro3.anc_level` 类型化扩展开放（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:144-156`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:257-293`）。

### A.6 issue #38 与抓包材料

- 本地 docs 中 issue #38 只出现一次：作为 **HUAWEI FreeBuds Pro 3 / FreeBuds 4 的“设备资料与协议校对”** 贡献记录，链接为 `issues/38`（`H@3bf2eb2`，`docs/models.md:274`）。
- 该仓库快照没有 issue #38 正文或附件；未记录与该 issue 对应的 `adb` / `btsnoop` / HCI 抓包命令，本地材料未提供可供提取的命令清单。
- 华为抓包记录提到 FreeBuds 5i 的 Android `btsnoop_hci` 文件及同步人工时间线，但明确“原始抓包未提交”；docs 只给出协议结论与帧布局，没有采集步骤（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:38-52`）。
- 本次未联网读取 GitHub issue #38；上述结论仅为本地快照可核实内容。

### A.7 许可与参考来源

- HyperEars 原创部分为 GPL-3.0-only；其第三方声明明确把 OpenFreebuds 标为 GPL-3.0、复核 revision `035bf2a87cdda9e9c8e8e90c662b7fa61270c6ee`，称协议事实用于核对，自身在 WireCodec/ProtocolSession/Adapter 边界重新组织实现，不分发上游代码、应用或界面（`H@3bf2eb2`，`README.md:68-80`、`THIRD_PARTY_NOTICES.md:252-263`）。
- FreeBuds 5i 的证据材料被描述为用户提供的 `btsnoop_hci` 与人工时间线，HyperEars 不分发原始抓包或厂商资源（`H@3bf2eb2`，`THIRD_PARTY_NOTICES.md:265-269`）。
- 因此可直接借鉴的是协议事实、帧校验/分帧思路和适配器分层；整段照搬 GPL 代码时需保留许可证与版权声明，照搬 OpenFreebuds 则需回到其上游 GPL-3.0 原文处理。

---

## B. LibrePods

### B.1 定位、协议与华为支持结论

- LibrePods 的主体是让 Android/Linux 使用 Apple AirPods 私有功能的项目，README 的功能表围绕 AirPods 的聆听模式、佩戴检测、电量、头部手势、听力辅助等（`L@89356c0`，`README.md:30-54`）。
- Android 私有蓝牙实现为 Apple Accessory Communication Protocol（AACP）；类注释明确写 AirPods、L2CAP socket 与 AACP，opcode 包括电池 `0x04`、控制命令 `0x09`、佩戴检测 `0x06`、信息 `0x1D` 等（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/bluetooth/AACPManager.kt:30-61`）。
- BLE 设备表只列 AirPods 型号（AirPods 1/2/3/4、AirPods 4 ANC、AirPods Max、AirPods Pro 系列等），并非华为型号表（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/bluetooth/BLEManager.kt:85-98`、`android/app/src/main/java/me/kavishdevar/librepods/data/AirPods.kt:50-229`）。
- 全库对 `huawei` / `freebuds` / `harmony` / `6i` 的源码与文档检索没有发现华为协议或 FreeBuds 6i 适配；唯一偶发命中是证书字符串中的 base64 片段，不构成协议实现。**LibrePods 没有 Android 版华为 FreeBuds 协议实现，也不支持 6i 专属功能。**

### B.2 Android UI 技术栈：Compose 与 View 混用

- 工程同时启用 Compose 与 ViewBinding：`compose = true`、`viewBinding = true`，并有 Kotlin Compose 插件和 Material 3 / Compose 依赖（`L@89356c0`，`android/app/build.gradle.kts:6-12`、`android/app/build.gradle.kts:101-105`、`android/app/build.gradle.kts:126-161`）。
- 设置页和 `presentation/components/` 大量组件是 Jetpack Compose + Material 3 Expressive（`L@89356c0`，`android/app/build.gradle.kts:28-33`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledButton.kt:85-97`）。
- App 的 FOSS debug/release 最低 SDK 为 33；Play flavor 最低 SDK 为 36（`L@89356c0`，`android/app/build.gradle.kts:48-54`、`android/app/build.gradle.kts:71-73`、`android/app/build.gradle.kts:90-95`）。

**连接弹窗（底部卡片）是传统 View/XML，不是 Compose：**

- `PopupWindow` 使用 `LayoutInflater.inflate(R.layout.popup_window, null)` 构造 View；`WindowManager.LayoutParams` 类型为 `TYPE_APPLICATION_OVERLAY`、`Gravity.BOTTOM or CENTER_HORIZONTAL`、半透明、背景变暗，平板宽度固定 400dp、其他宽度 `MATCH_PARENT`（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:65-93`）。
- 打开时设置设备名、电量、循环播放 `R.raw.connected`，加入 WindowManager，从屏幕底部用 500ms `DecelerateInterpolator` 动画上滑，随后注册电量广播并设 12 秒自动关闭（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:132-173`）。
- 关闭用 500ms 向下位移动画并移除 View；电量更新通过 `AirPodsNotifications.BATTERY_DATA` 广播接收器处理（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:180-245`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:253-289`）。
- 布局由圆角 56dp 的 `popup_shape` 背景、设备名、关闭按钮、`VideoView`、左右耳/充电盒三个电量 TextView 组成（`L@89356c0`，`android/app/src/main/res/layout/popup_window.xml:2-108`、`android/app/src/main/res/drawable/popup_shape.xml:2-17`）。
- 该卡片由 AirPods 的充电盒开盖回调 `onLidStateChanged(lidOpen=true)` 触发；触发层与 AirPods BLE 状态直接耦合（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt:284-293`）。

**“小岛”同样是传统 View/XML 悬浮窗，不是 Compose，也不是系统 Dynamic Island API：**

- `IslandWindow` 用 `LayoutInflater.from(context).inflate(R.layout.island_window, null)`；以 95% 屏宽、`Gravity.TOP or CENTER_HORIZONTAL`、`TYPE_APPLICATION_OVERLAY` 添加到 WindowManager（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:77-80`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:168-255`）。
- 展示内容为 80dp 的 `VideoView`、连接状态文字、设备名、圆形电量进度与电量文字；背景为 56dp 圆角的黑色 layer-list（`L@89356c0`，`android/app/src/main/res/layout/island_window.xml:2-123`、`android/app/src/main/res/drawable/island_background.xml:1-9`）。
- 入场为 700ms 缩放 `0.5→1`、上移 `-200→0` 的 `AnticipateOvershootInterpolator` 动画；首屏自动关闭定时器为 4500ms（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:402-411`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:472-477`）。
- 手势包括向下阻尼拉伸、向上惯性收起、松手 spring 回弹、向下惯性展开并进入主界面；实现为 `OnTouchListener` + `VelocityTracker` + `SpringAnimation` + `ValueAnimator`（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:260-351`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:430-563`）。
- 状态模型含 `CONNECTED`、`TAKING_OVER`、`MOVED_TO_REMOTE`、`MOVED_TO_OTHER_DEVICE`，用于连接/接管/被其他设备接管的 AACP 场景（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:70-75`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:354-373`）。
- `showPopup` / `showIsland` 都先检查 `SYSTEM_ALERT_WINDOW`、偏好开关和重复显示状态；Island 通过 `ServiceManager` 读 AirPods 状态并复用服务广播（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt:1658-1704`、`android/app/src/main/AndroidManifest.xml:16`）。
- 因此，底部卡片和顶部小岛的**视觉、动画、WindowManager 生命周期**可借鉴，但其数据输入、广播 action、资源命名空间和 AirPods 触发条件都需替换。

### B.3 许可证与复用注意点

- 根 `LICENSE` 为 GNU GPL Version 3 文本（`L@89356c0`，`LICENSE:1-5`）。
- README 的许可段落明确为 **GPL v3 or later**；多数 Kotlin 源文件头也逐文件声明 “version 3 … or any later version”（`L@89356c0`，`README.md:250-258`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:1-17`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledButton.kt:1-17`）。
- README 同时声明：部分 UI 组件借用自 Kyant0 的 AndroidLiquidGlass catalog demo，上游为 Apache License 2.0；工程依赖 `io.github.kyant0:backdrop`，Styled 组件直接 import 其 `drawBackdrop` / lens / vibrancy 等 API（`L@89356c0`，`README.md:129-140`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledButton.kt:62-67`、`android/gradle/libs.versions.toml:52`）。
- 复用 Styled / Glass 组件时，不应只看文件头 GPL 声明；需逐组件核对是否源自该 Apache-2.0 示例、保留适用版权与许可证声明，并处理与 GPL 项目的许可兼容与来源说明。README 只笼统写“some parts”，没有逐文件清单（`L@89356c0`，`README.md:140`）。
- README 的品牌声明写明 GPL 不授予 LibrePods 名称/logo 使用权；SF Pro 字体是 Apple Inc. 财产，计划移除；AirPods/AirPods Pro/AirPods Max/logo 为 Apple 商标（`L@89356c0`，`README.md:268-276`）。
- 工程还包含 root/Xposed/特权权限路径与计费 flavor；这些属于其 AirPods 运行方案，非通用弹窗 UI 的必要依赖（`L@89356c0`，`android/README.md:1-10`、`android/app/src/main/AndroidManifest.xml:9-43`）。

---

## 6i 与 Pro 3/4 可能差异

> 本节是待验证差异清单，不是从 6i 抓包得到的协议结论。两个仓库都没有 6i 字节证据；上文命令表只记录 Pro 3、FreeBuds 4、5i 的材料。

1. **专属能力与证据缺口。** HyperEars 对 Pro 3 有专属 `huawei-freebuds-pro3` profile、通道 1 和档位扩展；对 FreeBuds 4 只有 ANC/OFF；6i 无精确 profile。6i 最可能先命中“FreeBuds 家族”名称前缀探测（通道 1、16，三态、无 Pro 3 扩展），但这是匹配规则，不是兼容性验证（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:166-195`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:330-340`）。6i 实测时应先做通道/SDP 验证，不宜直接指定 1 或 16。
2. **通道不宜由同品牌或相近型号外推。** Pro 3、FreeBuds 4 用 1，5i 用 16；6i 没有本地记录。先把系统 SDP 结果或可控的通道探测作为第一步，再决定端点（`H@3bf2eb2`，`docs/compatibility.md:74-77`、`docs/huawei-freebuds-protocol.md:44-52`）。
3. **噪声档位最可能是“厂商差异”而非共享能力。** Pro 3 明确支持 ANC `0..3` 与通透 `1..2`；5i 的四档候选在设备测试失败，HyperEars 仅开放三态（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:100-124`、`docs/verification.tsv:25`）。6i 应先把三态作为候选上限，用合法的 `2B 2A` 回读决定是否开放任何档位；不应继承 `huawei.freebuds_pro3.anc_level` 的声明。
4. **读写字节序需要在 6i 上重新确认。** 现有代码按读回参数 1 = `[level, mode]`、写入 value = `[mode, level]`；这是 Pro 3/4/5i 及 OpenFreebuds 资料的共同实现，不是 6i 抓包事实（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:54-62`、`docs/huawei-freebuds-protocol.md:77-79`、`docs/huawei-freebuds-protocol.md:130-138`）。
5. **电量/充电字段可能有新版扩展。** 当前解析器兼容仅整机电量、`0..100` 组件电量和参数 3 任一字节 `01` 判整机充电；未区分部件级充电，也忽略未识别 TLV（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:171-185`、`docs/huawei-freebuds-protocol.md:60-67`）。6i 若返回其他字段组合，应先保留原帧做差异核对，不应沿用 5i 结论。
6. **能力确认必须基于合法响应。** 当前逻辑只有在 CRC/结构/字段合法且符合 profile 的模式回报后才开放噪声，且 FreeClip 的“固件回显”被明确视为非声学能力证据（`H@3bf2eb2`，`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsProtocolAdapter.kt:257-293`、`docs/huawei-freebuds-protocol.md:158-168`）。6i 的手测应以同样门槛执行，而不是把写入被回显当成支持。
7. **长帧/主动通知仍不完整。** 文档将 FreeBuds 5i 的长遥测帧字段、分片边界与主动通知机制标为待更多样本确认；`01 07` 设备信息帧也未建模（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:189-195`）。6i 若返回更长 TLV 或额外通知，按当前 `MAX_FRAME_SIZE=4096` 与 TLV 重复检查可能丢弃，需要原始流与 CRC 证据再扩展（`H@3bf2eb2`，`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:147-168`、`protocol/src/main/java/dev/hyperears/protocol/huawei/HuaweiFreebudsSppCodec.kt:263-269`）。

---

## 可复用的 UI 组件清单

> LibrePods 的 UI 来源与许可证见 B.2/B.3。下列“可复用”指工程结构或交互思路可参考，实际搬代码需保留适用声明、替换主题/数据/资源。

| 组件 | 技术 | 可复用点 | 证据（路径:行） |
|---|---|---|---|
| `PopupWindow` + `popup_window.xml` + `popup_shape.xml` | Android View / XML，非 Compose | 底部卡片悬浮窗、上滑入场/下滑退场、半透明遮罩、三路电量实时更新、12s 自动关闭、关闭按钮与点击外部关闭 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:65-173`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:180-289`；`android/app/src/main/res/layout/popup_window.xml:2-108`；`android/app/src/main/res/drawable/popup_shape.xml:2-17` |
| `IslandWindow` + `island_window.xml` + `island_background.xml` | Android View / XML，非 Compose | 顶部胶囊式悬浮层、圆形电量、拖拽阻尼/惯性收起/spring 回弹、展开动画、4.5s 自动关闭 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:70-80`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:168-255`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:260-351`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:402-477`；`android/app/src/main/res/layout/island_window.xml:2-123` |
| `StyledButton`、`StyledIconButton` | Compose + Material 3 + Backdrop 玻璃/高光/触觉 | 大圆角玻璃按钮、按压与拖动位移、haptic；可替换设计系统分支 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledButton.kt:78-97`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledButton.kt:134-300`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledIconButton.kt:97-98` |
| `StyledToggle`、`StyledSwitch`、`StyledSlider`、`StyledInputField` | Compose | 设置开关、滑动条、输入框；`StyledToggle` 支持 Material/Apple 双设计分支，动效与触觉较完整 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledToggle.kt:71-110`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledSwitch.kt:80-81`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledSlider.kt:217-218`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledInputField.kt:47-48` |
| `StyledScaffold`、`StyledList` / `StyledListItem` | Compose | 设置页骨架、分组列表与通用列表项样式 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledScaffold.kt:85-86`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledList.kt:28-29`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledList.kt:87-100`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledListItem.kt:74-75` |
| `StyledBottomSheet`、`ConfirmationDialog` | Compose + Backdrop | ModalBottomSheet 玻璃背景、确认对话框；适合需要 Compose 原生弹层的场景，但需替换 AirPods 主题与回调 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledBottomSheet.kt:28-79`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/ConfirmationDialog.kt:72-73` |
| `BatteryView`、`BatteryIndicator` | Compose Canvas + 图片资源 | 左右耳/充电盒分项电量；左右耳差距 ≤3 时合并为单读数；环形充电动画、低电量配色；替换 buds/case 图与字体后可适配 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/components/BatteryView.kt:55-119`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/BatteryIndicator.kt:63-99`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/BatteryIndicator.kt:177-180` |
| `NoiseControlButton`、`ControlCenterNoiseControlSegmentedButton` | Compose | 图标按钮；带 spring 指示条的分段模式选择器。注意其 `NoiseControlMode` 含 AirPods 的 `ADAPTIVE` 第四态，不宜原样作为华为三态模型 | L@89356c0 `android/app/src/main/java/me/kavishdevar/librepods/presentation/components/NoiseControlButton.kt:40-67`；`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/ControlCenterNoiseControlSegmentedButton.kt:61-128`；`android/app/src/main/java/me/kavishdevar/librepods/data/Packets.kt:70-72` |

**接入时的工程约束：** Popup 与 Island 都是 `TYPE_APPLICATION_OVERLAY`，调用前需 `SYSTEM_ALERT_WINDOW` 用户授权并处理重复显示（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt:1658-1704`）。两者使用 `me.kavishdevar.librepods` 包名拼资源 URI（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:142`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:377`）；搬代码必须改成本应用资源 ID。

---

## 不可照搬内容

1. **LibrePods 的 AACP/AirPods 协议、BLE 状态机、Xposed/root 蓝牙修复、计费与权限模型。** 这些围绕 Apple 生态和特定 Android 蓝牙栈，不是华为 SPP 的实现（`L@89356c0`，`README.md:30-32`、`android/app/src/main/java/me/kavishdevar/librepods/bluetooth/AACPManager.kt:30-61`、`android/README.md:1-10`）。
2. **LibrePods 弹窗/小岛的触发条件、数据模型与广播。** 弹窗由 `onLidStateChanged` 触发；Island 的 `CONNECTED/TAKING_OVER/MOVED_TO_REMOTE` 与 `AirPodsNotifications`、`ServiceManager` 绑定；布局中的电量和 View ID 也按 AirPods 卡片设计（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt:284-293`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:70-75`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:180-245`）。这些业务层应重写，只借布局/动效。
3. **Apple 品牌资源与媒体。** `R.raw.connected`、`R.raw.island`、AirPods 产品图片/logo、SF Pro 字体不宜随新项目复制；README 明确 SF Pro 归 Apple、AirPods 标志为商标，且不授予名称/logo 使用权（`L@89356c0`，`README.md:268-276`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:140-147`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:376-383`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/BatteryIndicator.kt:177-180`）。
4. **硬编码包名、资源 ID 与资源 URI。** `android.resource://me.kavishdevar.librepods/...` 不应在本项目直接使用（`L@89356c0`，`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/PopupWindow.kt:142`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/overlays/IslandWindow.kt:377`）。需要重命名资源、解耦主题 `LocalDesignSystem`/`LibrePodsTheme`，以及去掉对 AirPods 数据类型的直接依赖。
5. **把 Kyant0/AndroidLiquidGlass 派生 UI 当作纯 GPL 代码。** README 声明部分 UI 借用 Apache-2.0 示例且未列逐文件来源；照搬前需核对上游、保留适用 Apache 版权/许可声明，并确认与 GPL 项目的组合方式（`L@89356c0`，`README.md:140`、`android/app/src/main/java/me/kavishdevar/librepods/presentation/components/StyledButton.kt:62-67`）。
6. **把 HyperEars 的 Pro 3 档位、固定通道、5i 档位候选外推到 6i。** Pro 3 能力只在 Pro 3 profile；5i 专属档位测试失败；6i 没有精确 profile 或抓包证据（`H@3bf2eb2`，`docs/huawei-freebuds-protocol.md:100-124`、`integration/src/main/java/dev/hyperears/integration/HuaweiFreebudsPro3Adapter.kt:30-98`、`docs/models.md:138-147`）。6i 只能先走合法响应确认。
7. **把 HyperEars 的固定通道连接方式当作可移植公共 API。** `createRfcommSocket` / `createInsecureRfcommSocket` 通过反射调用隐藏方法，`system-module` 本身也依赖 LSPosed/系统权限；这与应用内普通 `BluetoothSocket` 的权限/兼容性边界不同（`H@3bf2eb2`，`system-module/src/main/java/dev/hyperears/runtime/EarbudChannel.kt:153-169`、`README.md:26-38`）。
8. **HyperEars 的 GPL-3.0-only 代码直接闭源进入产品，或复制其厂商资源/抓包/界面。** 该项目为 GPL-3.0-only，并明确不分发厂商 App、抓包原件、图片或品牌资源（`H@3bf2eb2`，`README.md:68-80`、`THIRD_PARTY_NOTICES.md:271-277`）。复用其代码须按 GPL-3.0 处理；具体协议字节可作为互操作事实参考，但不要复制其未获授权的素材。
