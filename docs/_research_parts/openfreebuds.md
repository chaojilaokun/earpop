# OpenFreebuds 参考实现侦察：HUAWEI FreeBuds 6i / 华为 SPP

- 参考仓库：`melianmiko/OpenFreebuds`，基线 commit `d362277b14e5be3cebcf654e2d97cd1855717f55`（任务给定）。本机参考目录是解压快照，未包含 `.git`，且本机没有 `git` 命令，因此无法在快照内独立复核 HEAD；以下路径均相对该参考仓库根。
- 快照版本：`pyproject.toml:3` 为 `0.19.0`。6i 支持在 `0.15.0` 引入（`docs/CHANGELOG.md:60-61`）。
- 全程只读参考仓库，只写入本文件。源码是 Python/asyncio 桌面实现，以下只记录源码事实；没有把源码里的候选命令当作 6i 实机成功结论。

## 证据等级（只用于本文和命令表）

- **A：6i profile 装配** —— `openfreebuds/driver/huawei/driver/per_model/buds_6i.py:5-33` 确实把该 handler 放进 6i；只是装配级证据，不等于该命令在 6i 实机验证通过。
- **B：6i 专项单测** —— `openfreebuds/driver/huawei/test/test_buds6i.py:17-39` 明确用 6i driver/handler；其中 ANC 帧是硬编码十六进制并用 fixture 回放，测试文件没有标注「真实设备抓包」。
- **C：源码标注真实 6i 抓包** —— `openfreebuds/driver/huawei/test/test_gestures.py:137` 明写 `Real device dumps (FreeBuds 6i)`。
- **D：无 6i 证据** —— 仓库内没有该命令的 6i 装配或专项数据。

## 1. 设备 profile：支持方式、能力与来源

6i 没有自己实现协议字节；它只做「端口 = 1 + 选择一组通用 handler + 打开若干能力开关」。见 `openfreebuds/driver/huawei/driver/per_model/buds_6i.py:5-33`。

- 选择方式：按设备显示名精确硬编码映射 `"HUAWEI FreeBuds 6i" -> OfbDriverHuawei6I`（`openfreebuds/driver/constants.py:4-24`、`openfreebuds/driver/constants.py:17`），没有 VID/PID、型号码或 BLE 广播匹配。
- SPP 端口：6i profile 设 `_spp_service_port = 1`（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:11`；文档 `docs/devices/HUAWEI_FreeBuds_6i.md:3`）。
- 能力清单（仓库文档自己的勾选）：设备信息/电量、佩戴、音质偏好、低时延、降噪（含档位、动态降噪、通透人声增强）、双击/三击/滑动/长按、自动暂停配置、语音语言（英/中）、双连接、查找耳机（任一侧响铃/停止）、EQ（4 内置 + 2 应用伪造内置 + 数量未知的自定义），固件更新明确列为 Not planned（`docs/devices/HUAWEI_FreeBuds_6i.md:5-34`）。
- 6i 的 handler 装配（全部是共享实现）：
  - Info、StateInEar、Battery：`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:13-15`
  - ANC：`w_cancel_lvl=True, w_cancel_dynamic=True, w_voice_boost=True`，`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:16`
  - 双击 `w_in_call=True`、三击、长按分离式 `w_right=True, w_in_call=True, w_reject_call=True`、滑动：`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:17-20`
  - 自动暂停、音质偏好、低时延：`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:21-23`
  - EQ：内置 ID `{1: default, 2: hardbass, 3: treble, 9: voices}`，`w_fake_built_in=True, w_custom=True`：`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:24-29`
  - 语音语言、双连接 `w_auto_connect=False`、查找：`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:30-32`
- 注意共享 handler 的能力开关直接改变协议映射：例如 `w_cancel_dynamic=True` 才加入动态降噪码 3，`w_voice_boost=True` 才把人声增强加入通透档位（`openfreebuds/driver/huawei/handler/anc.py:35-59`）。

## 2. 华为 0x5A 帧、CRC、分帧和读写序列

### 2.1 帧布局

发送构造（`openfreebuds/driver/huawei/package.py:99-115`）：

```text
5A | LEN(2B, big-endian) | 00 | CMD(2B) | TLV... | CRC16(2B, big-endian)
```

- `LEN = 1 + len(CMD + TLVs) = 3 + len(TLVs)`，即包含 `00` 标志字节和命令，不包含 `5A`、`LEN` 自身、CRC（`openfreebuds/driver/huawei/package.py:104-114`）。整帧长度为 `LEN + 5`。
- 固定 TLV：1 字节 tag、1 字节 length、length 字节 value（`openfreebuds/driver/huawei/package.py:106-110`、`openfreebuds/driver/huawei/package.py:144-150`）。6i 没有覆盖 `variable_tlv_commands`，因此不走 HONOR 的 7-bit 变长长度解析（`openfreebuds/driver/huawei/driver/generic.py:28-29`；变长实现仅见 `openfreebuds/driver/huawei/package.py:5-22`）。
- 命令固定 2 字节（`openfreebuds/driver/huawei/package.py:44`）。整数参数按 **1 字节有符号补码**大端编码，例如 `-1 -> FF`（`openfreebuds/driver/huawei/package.py:50-53`）。
- 接收：先读 1 字节，必须是 `5A`；再读 2 字节大端 `LEN`，再补读 `LEN + 2` 字节（`00 + CMD + TLVs + CRC`），`LEN >= 3` 才交给解析（`openfreebuds/driver/huawei/driver/generic.py:128-136`）。短读循环补齐（`openfreebuds/driver/huawei/driver/generic.py:11-19`）。
- 解析要求 `data[0] == 0x5A` 且 `data[3] == 0x00`（`openfreebuds/driver/huawei/package.py:127-128`）；TLV 从偏移 6 开始，边界是 `length + 3`，即不把 CRC 当 TLV（`openfreebuds/driver/huawei/package.py:144-150`）。
- 分帧回归：任意拆包、连续多帧、半帧都要缓存；真实 7i 连发帧与前置垃圾字节各有测试（`openfreebuds/driver/huawei/test/test_framing.py:10-27`、`openfreebuds/driver/huawei/test/test_spp_recv.py:9-32`）。注意垃圾字节测试是 7i，不是 6i。
- 源码原样示例（6i 专项单测，`openfreebuds/driver/huawei/test/test_buds6i.py:20-23`）：
  - 响应 `5a0007002b2a010202025311`：`LEN=0007`，`CMD=2b2a`，TLV `01 02 02 02`，CRC `5311`。
  - 写请求 `5a0007002b0401020201a46e`：`CMD=2b04`，TLV `01 02 02 01`，CRC `a46e`。
  - 写确认 `5a0006002b040201003171`：`CMD=2b04`，TLV `02 01 00`，CRC `3171`。
  - 真实 6i 抓包（`openfreebuds/driver/huawei/test/test_gestures.py:137-144`）：`5a0007002b170100020030a7`、`5a0006002b160401ff6bee`、`5a0006002b16040100751e`、`5a0006002b160601001b7e`。

### 2.2 CRC16/XMODEM

- 查表实现，初值 `s = 0`，每字节 `s = table[((s >> 8) ^ byte) & 0xff] ^ (s << 8)`，最后 `& 0xffff`，输出 2 字节大端（`openfreebuds/driver/huawei/utils.py:7-34`）。
- 发送对 `5A + LEN + 00 + CMD + TLVs` 整段计算 CRC 并追加（`openfreebuds/driver/huawei/package.py:112-115`）。
- **接收侧实际上没有校验 CRC**：`from_bytes` 的 `validate_checksum` 默认 `False`（`openfreebuds/driver/huawei/package.py:122-134`），而接收调用没有传 `True`（`openfreebuds/driver/huawei/driver/generic.py:101-104`）。所以源码能证明「发送会写 CRC」，不能证明「接收已验证 CRC」。Kotlin 侧不要把这个行为当作 CRC 已校验的参考。

### 2.3 请求/响应语义与序列

- `read_rq(cmd, [tags])`：请求参数的值全为空字节；并把期望响应命令设为同一个 `cmd`（`openfreebuds/driver/huawei/package.py:34-38`）。
- `change_rq(cmd, params)`：写请求同样期望同 `cmd` 的响应（`openfreebuds/driver/huawei/package.py:26-28`）；`change_rq_nowait` 不设响应期望（`openfreebuds/driver/huawei/package.py:30-32`）。
- `send_package` 用 `response_id` 作为 pending key，串行化同命令的等待，默认 5 秒超时；收到同命令响应后交给等待者，否则路由给 handler（`openfreebuds/driver/huawei/driver/generic.py:72-91`、`openfreebuds/driver/huawei/driver/generic.py:101-115`）。
- handler 初始化默认尝试 5 次、每次 3 秒超时，失败则跳过该模块，不阻断其他模块（`openfreebuds/driver/huawei/driver/generic.py:145-180`）。
- 典型的「读 → 改 → 写 → 回读」：多数 handler `on_init()` 发读请求；写请求后用同命令响应结束等待，再决定是否重发读请求。各命令是否真的回读见命令表 readback 列。
- 6i 专项单测的读写序列：初始化读 `2B2A` → 写 `2B04 [02 01]` → 再读 `2B2A` 并断言档位变为 `voice_boost`（`openfreebuds/driver/huawei/test/test_buds6i.py:18-38`）。

### 2.4 SPP UUID / RFCOMM 端口选择，是否 SDP

- Huawei SPP 基类默认 RFCOMM 端口 16（`openfreebuds/driver/generic/spp.py:18`），6i 覆盖为 1（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:11`）。
- 通用桌面 socket 直接把模型端口当 RFCOMM channel 连接：`sock.connect((address, channel))`（`openfreebuds_backend/universal.py:7-16`）；`OfbDriverSppGeneric.start()` 把 `_spp_service_port` 直接交给 transport（`openfreebuds/driver/generic/spp.py:28-34`）。Linux/Windows 主流路径没有 SDP 查询。变更日志也明确说明 0.14.0 去掉了 pybluez，改用预定义端口而非 SDP（`docs/CHANGELOG.md:71-75`）。
- `_spp_service_uuid = "00001101-..."` 是注释掉、未使用的旧字段（`openfreebuds/driver/huawei/driver/generic.py:36`）。
- 只有 macOS 分支主动 SDP：先 `performSDPQuery`，再按优先级找 channel：ServiceClass 含 SPP UUID `0x1101` → 匹配模型 fallback channel（6i 为 1）→ 服务名含 `serial`；都没有则回退到模型 channel 1（`openfreebuds_backend/darwin/rfcomm_transport.py:230-240`、`openfreebuds_backend/darwin/_sdp.py:125-160`）。这是 macOS 特例，不是全平台协议要求。
- Windows 的设备前置连接另外用 `btcom` 打开 `111e`、`110b` 两个服务（`openfreebuds_backend/windows/bt_win32.py:82-97`），它们不是 SPP 的 `1101`；这是桌面连接层行为，不是 6i 帧层证据。

## 3. 噪声控制：回读 `[level, mode]`、写入 `[mode, level]`、6i 命名映射

### 3.1 读回与写入布局

实现集中在 `openfreebuds/driver/huawei/handler/anc.py`。

- 读请求：命令 `2B2A`，`read_rq(b"\x2b\x2a", [1, 2])`，即 TLV 1、2 都为空（`openfreebuds/driver/huawei/handler/anc.py:61-63`）。
- 读响应：只取 TLV **1**，长度必须为 2，且实现固定解释为 **`[level, mode]`**：`active_mode = data[1]`，`level = data[0]`（`openfreebuds/driver/huawei/handler/anc.py:65-82`）。
- 写命令：`2B04`，只有一个 TLV **1**（`openfreebuds/driver/huawei/handler/anc.py:97-108`）。
  - 写模式：参数 = `[mode_byte, (00 if mode==0 else FF)]`（`openfreebuds/driver/huawei/handler/anc.py:97-99`）。
  - 写档位：参数 = `[active_mode_byte, level_byte]`（`openfreebuds/driver/huawei/handler/anc.py:100-103`）。
  - 因此先读到的 2 字节顺序是 `[level, mode]`，写档位时反过来是 `[mode, level]`；两个方向不可直接复用同一 buffer。
- 写后行为：`change_rq` 等 `2B04` 响应，然后立即 `on_init()` 再读 `2B2A`（`openfreebuds/driver/huawei/handler/anc.py:105-111`）。不解析 ACK 内状态字段，也不显式比较回读是否等于目标值；属性更新依赖读响应。
- 6i 证据：测试明确断言读 `02 02` → `level=normal, mode=awareness`，写 `[02 01]` 后回读 `02 01` → `level=voice_boost`（`openfreebuds/driver/huawei/test/test_buds6i.py:19-38`）。模式写入的 `[mode, 00/FF]` 只有共享实现和 6i profile 装配证据，测试文件没有逐模式帧断言。

### 3.2 6i 档位命名映射（源码原样）

模式映射（`openfreebuds/driver/huawei/handler/anc.py:41-45`）：`0 normal`、`1 cancellation`、`2 awareness`。

| 场景 | 码值 → 名称 | 6i 是否启用 | 源码 |
|---|---|---|---|
| 降噪档位 | `1 comfort`、`0 normal`、`2 ultra` | 启用（`w_cancel_lvl=True`） | `openfreebuds/driver/huawei/handler/anc.py:46-50` |
| 降噪动态档 | `3 dynamic` | 启用（`w_cancel_dynamic=True`，由 6i profile 传入） | `openfreebuds/driver/huawei/handler/anc.py:56-57`、`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:16` |
| 通透档位 | `1 voice_boost`、`2 normal` | 启用（`w_voice_boost=True`） | `openfreebuds/driver/huawei/handler/anc.py:51-54`、`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:16` |
| 通透自适应档 | `4 adaptive` | **6i 未启用**（profile 未传 `w_awareness_adaptive`） | `openfreebuds/driver/huawei/handler/anc.py:58-59`、`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:16` |

- 6i 实际暴露的 `level_options`：降噪 `comfort,normal,ultra,dynamic`；通透 `voice_boost,normal`（顺序由字典插入顺序决定，`openfreebuds/driver/huawei/handler/anc.py:46-59`、`openfreebuds/driver/huawei/handler/anc.py:72-82`）。
- 写档位时选哪张表：`prop == "mode"` 用模式表；否则 `active_mode != 2` 用降噪档位表，`active_mode == 2` 用通透档位表（`openfreebuds/driver/huawei/handler/anc.py:86-94`）。所以档位写请求里的首字节是当前激活模式，而不是这次要改的档位所属模式。
- 逐字节展开（由 `openfreebuds/driver/huawei/handler/anc.py:97-103` 的表达式直接展开，非实机抓包）：模式写的 TLV 1 value 为 `normal -> 00 00`、`cancellation -> 01 FF`、`awareness -> 02 FF`。档位写 value：降噪 `active_mode=01` + 档位码，通透 `active_mode=02` + `01/02`。其中 6i 的 `[02 01]` 有专项单测帧 `5a0007002b0401020201a46e`（`openfreebuds/driver/huawei/test/test_buds6i.py:22`）。

## 4. 6i 已知限制与仓库未覆盖项

- **低时延**：6i 文档标 ✅、profile 装配低时延 handler（`docs/devices/HUAWEI_FreeBuds_6i.md:10`、`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:23`）。实现是读 `2B6C` 的 TLV 2，写 `2B6C` 的 TLV 1，等待 ACK 后 `sleep(1)` 再读（`openfreebuds/driver/huawei/handler/low_latency.py:20-35`）。测试文件 `test_low_latency.py` 是通用 handler 测试，**没有 6i 专项低时延测试**，也没有 6i 失败/限制说明。源码帧例：读请求 `5a0005002b6c0200b820`，false 读响应 `5a0006002b6c020100ed60`（`openfreebuds/driver/huawei/test/test_low_latency.py:9-10`）；true 读响应 `5a0006002b6c020101fd41`（`openfreebuds/driver/huawei/test/test_buds_se4.py:236`）；写请求 `5a0006002b6c010101a411`，写响应 TLV 127=`000186a0`（`openfreebuds/driver/huawei/test/test_low_latency.py:12-13`）。
- **回读**：6i 没有文档化的「回读失败」条目。源码的回读行为并不统一：ANC、音质偏好、低时延会在写后重读；手势、双连接控制、查找另行处理；自动暂停只看写响应且存在判断 bug（见下）。因此不能把「所有设置都有可靠回读」当 6i 事实。
- **源码级回读隐患（不是 6i 专属结论）**：`find_param()` 找不到参数返回 `b""`（`openfreebuds/driver/huawei/package.py:89-97`），而自动暂停写后判断 `resp.find_param(127) is not None`，永远为真，随后直接写本地属性（`openfreebuds/driver/huawei/handler/config_auto_pause.py:28-32`）。这行不能作为「确认设备已应用」的参考实现。
- **ACK 状态**：低时延测试的写响应带 TLV `127` 和值 `000186a0`（`openfreebuds/driver/huawei/test/test_low_latency.py:13`），但低时延、ANC 等 handler 未解释/校验该状态。只能确认源码等待同命令响应，不能确认所有失败状态都会被处理。
- **EQ 数量限制自相矛盾**：6i 文档写 `Up to ??? custom presets in-device memory`（`docs/devices/HUAWEI_FreeBuds_6i.md:30`），共享 handler 默认上限是 3（`openfreebuds/driver/huawei/handler/config_equalizer.py:50`），6i profile 未覆盖这个参数（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:24-29`）。3 只能视为应用的默认保护值，不能当作已确认的 6i 设备上限。
- **Fast Pair**：全仓库检索未发现 Fast Pair 的实现、文档或 6i 证据；参考项目只做已配对经典蓝牙耳机 SPP 设置。**无 6i 证据**，不能据此推断 6i 硬件是否支持 Fast Pair。
- **BLE 广播/弹窗**：全仓库检索未发现 BLE GATT、BLE 广播解析或靠近弹窗实现；设备发现/连接走 Windows `BluetoothDevice`、BlueZ 或 macOS RFCOMM（`openfreebuds_backend/__init__.py:1-18`、`openfreebuds_backend/windows/bt_win32.py:52-140`）。**无 6i 证据**，也不能据此得出 6i 没有 BLE 广播的结论。
- **固件更新**：6i 文档明确不计划（`docs/devices/HUAWEI_FreeBuds_6i.md:32-34`），仓库没有 OTA 协议实现。
- 6i 测试覆盖偏窄：只有 ANC 人声增强的 6i 专项测试（`openfreebuds/driver/huawei/test/test_buds6i.py:1-39`），以及长按通话拒接的真实抓包标注（`openfreebuds/driver/huawei/test/test_gestures.py:135-171`）；其余 6i 能力主要证据是「handler 被装配 + 设备文档打勾」。

## 5. 命令表候选

说明：`pN` 指 TLV tag N；`∅` 是长度 0。读请求的 value 按源码为 `b""`。`H→D` 为主机到设备，`D→H` 为设备到主机。方向为「读」时，响应通常由同一个 command 返回。`source` 给出实现行；`verified` 使用第 0 节 A/B/C/D，并说明是否只是共享实现。

| 功能 | command | payload | 方向 | readback | source（相对仓库根:行） | verified |
|---|---|---|---|---|---|---|
| 设备信息 | `01 07` | 读：p0…p31 全空；响应按 tag 3 硬件版本、7 软件版本、9 序列号、10 子型号、15 型号、24 双耳 SN（`L-...,...`）解释 | 读 | 初始化重读，更新属性 | `openfreebuds/driver/huawei/handler/info.py:13-57` | A；无 6i 专项测试 |
| 电量 | `01 08`；通知 `01 27` | 读：p1,p2,p3 全空；响应 p1 单字节总电量，p2 3 字节 `[左,右,仓]`，p3 非空时含 `01` 即 charging=true | 读/通知 | 初始化读；通知直接更新 | `openfreebuds/driver/huawei/handler/battery.py:19-33`；`openfreebuds/driver/huawei/constants/spp_commands.py:1-2` | A；无 6i 专项测试 |
| 佩戴通知 | `2B 03` | 设备通知；p8 或 p9 取到单字节，`==01` 为 in_ear；非读命令时不带 in-case 判断 | 通知 | 仅通知更新 | `openfreebuds/driver/huawei/handler/state_in_ear.py:6-16`、`openfreebuds/driver/huawei/handler/state_in_ear.py:33-51` | A（6i 默认 `w_read=False`）；无 6i 专项测试 |
| 佩戴读取（候选，6i 未启用） | `2B 25` | 读：p1,p2 全空；响应 p1 左、p2 右；若 p3/p4 也各 1 字节则按「已戴或已入盒」推导 in_ear（`w_in_case` 才额外读 3/4） | 读 | 6i `w_read=False`，初始化不发此命令 | `openfreebuds/driver/huawei/handler/state_in_ear.py:18-47`；`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:14` | A（仅注册到 handler 命令表，6i 未发读请求）；6i 读请求无实机证据 |
| ANC 读状态 | `2B 2A` | 读：p1=∅, p2=∅；响应 p1 两字节 `[level, mode]` | 读 | 初始化读；写后重读 | `openfreebuds/driver/huawei/handler/anc.py:32`、`openfreebuds/driver/huawei/handler/anc.py:61-84` | A+B；6i 测 `[02,02]` 与 `[02,01]` |
| ANC 写模式 | `2B 04` | p1 两字节 `[mode, (00 if mode==0 else FF)]`；模式 0/1/2 | 写 | 等 `2B04` 响应后重读 `2B2A` | `openfreebuds/driver/huawei/handler/anc.py:86-111` | A；无逐模式 6i 帧测试 |
| ANC 写档位 | `2B 04` | p1 两字节 `[active_mode, level]`；6i 可用档位见 §3.2 | 写 | 等 `2B04` 响应后重读 `2B2A` | `openfreebuds/driver/huawei/handler/anc.py:86-111`；`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:16` | A+B（通透 voice_boost 有 6i 专项写帧/回读断言） |
| 低时延读 | `2B 6C` | 读：p2=∅；响应 p2 单字节，`==01` 为 true，否则 false | 读 | 初始化读；写后 1 秒重读 | `openfreebuds/driver/huawei/handler/low_latency.py:20-29`；`openfreebuds/driver/huawei/constants/spp_commands.py:15` | A；测试是共享 handler，无 6i 专项 |
| 低时延写 | `2B 6C` | p1 单字节 `01`（true）或 `00`（false） | 写 | 等同命令响应 → `sleep(1)` → 重读 p2 | `openfreebuds/driver/huawei/handler/low_latency.py:31-35` | A；无 6i 专项 |
| 自动暂停读 | `2B 11` | 读：p1=∅；响应 p1 单字节，`==01` 为 true | 读 | 初始化读 | `openfreebuds/driver/huawei/handler/config_auto_pause.py:19-26`；`openfreebuds/driver/huawei/constants/spp_commands.py:3` | A；无 6i 专项 |
| 自动暂停写 | `2B 10` | p1 单字节 `01`（true）或 `00`（false） | 写 | 等同命令响应；故障判断有 bug（§4），之后直接写本地状态 | `openfreebuds/driver/huawei/handler/config_auto_pause.py:28-32` | A；无 6i 专项 |
| 音质偏好读 | `2B A3` | 读：p1=∅；响应 p2 有符号单字节：0=`sqp_connectivity`，1=`sqp_quality` | 读 | 初始化读；写后重读 | `openfreebuds/driver/huawei/handler/sound_quality_preference.py:11-12`、`openfreebuds/driver/huawei/handler/sound_quality_preference.py:24-45` | A；无 6i 专项 |
| 音质偏好写 | `2B A2` | p1 单字节 0 或 1；写后 `on_init()` 重读 | 写 | 重读 `2BA3` 并更新 | `openfreebuds/driver/huawei/handler/sound_quality_preference.py:28-35` | A；无 6i 专项 |
| 双击读 | `01 20` | 读：p1,p2=∅；响应 p1 左、p2 右（有符号单字节）；p3 为可用码数组；p4 为通话动作（6i `w_in_call=True`） | 读 | 初始化读 | `openfreebuds/driver/huawei/handler/action_dual_tap.py:10-23`；`openfreebuds/driver/huawei/handler/abstract/multi_tap.py:33-73` | A；无 6i 专项 |
| 双击写 | `01 1F` | p1/p2/p4 按功能写单字节动作码：左 tag1、右 tag2、通话 tag4；默认动作码 -1 off、0 assistant、1 pause、2 next、7 prev；通话 -1 off、0 answer | 写 | 等同命令响应；更新本地属性，不重读 | `openfreebuds/driver/huawei/handler/abstract/multi_tap.py:21-31`、`openfreebuds/driver/huawei/handler/abstract/multi_tap.py:96-123`；`openfreebuds/driver/huawei/constants/spp_commands.py:5-6` | A；无 6i 专项 |
| 三击读 | `01 26` | 读：p1,p2=∅；响应解析同双击；6i 通话动作未开启 | 读 | 初始化读 | `openfreebuds/driver/huawei/handler/action_triple_tap.py:10-23`；`openfreebuds/driver/huawei/handler/abstract/multi_tap.py:33-73` | A；无 6i 专项 |
| 三击写 | `01 25` | 左 tag1、右 tag2 单字节动作码；6i 不写通话动作 | 写 | 等同命令响应；更新本地属性 | `openfreebuds/driver/huawei/handler/action_triple_tap.py:22`；`openfreebuds/driver/huawei/handler/abstract/multi_tap.py:96-123` | A；无 6i 专项 |
| 长按基础动作读 | `2B 17` | 读：p1,p2=∅；响应 p1 左、p2 右、p4 通话（有符号单字节） | 读 | 初始化读 | `openfreebuds/driver/huawei/handler/action_long_tap_split.py:63-75`、`openfreebuds/driver/huawei/handler/action_long_tap_split.py:104-123`；`openfreebuds/driver/huawei/constants/spp_commands.py:9` | A+C；6i 抓包 `5a0007002b170100020030a7` 及响应 `openfreebuds/driver/huawei/test/test_gestures.py:137-144` |
| 长按基础动作写 | `2B 16` | 左 tag1、右 tag2 单字节：-1 off、10 switch_anc；通话 tag4：-1 off、0 reject（6i `w_reject_call=True`） | 写 | 等同命令响应；更新本地属性，不重读 | `openfreebuds/driver/huawei/handler/action_long_tap_split.py:40-55`、`openfreebuds/driver/huawei/handler/action_long_tap_split.py:77-102`；`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:19` | A+C；6i 抓包拒接 `5a0006002b16040100751e`、off `5a0006002b160401ff6bee`、ACK `5a0006002b160601001b7e` |
| 长按降噪循环读 | `2B 19` | 读：p1,p2=∅；响应 p1 左、p2 右单字节：1 off_on、2 off_on_aw、3 on_aw、4 off_aw | 读 | 初始化读（`w_anc=True`） | `openfreebuds/driver/huawei/handler/action_long_tap_split.py:50-55`、`openfreebuds/driver/huawei/handler/action_long_tap_split.py:70-75`、`openfreebuds/driver/huawei/handler/action_long_tap_split.py:124-132` | A；无 6i 专项 |
| 长按降噪循环写 | `2B 18` | 左 tag1、右 tag2 单字节码 1…4 | 写 | 等同命令响应；更新本地属性，不重读 | `openfreebuds/driver/huawei/handler/action_long_tap_split.py:95-102` | A；无 6i 专项 |
| 滑动读 | `2B 1F` | 读：p1,p2=∅；仅响应 p1：-1 off、0 change_volume | 读 | 初始化读 | `openfreebuds/driver/huawei/handler/action_swipe_gesture.py:26-39`；`openfreebuds/driver/huawei/constants/spp_commands.py:13-14` | A；无 6i 专项 |
| 滑动写 | `2B 1E` | p1 和 p2 都写同一个动作码（-1 或 0） | 写 | 等同命令响应；更新本地属性，不重读 | `openfreebuds/driver/huawei/handler/action_swipe_gesture.py:41-46` | A；无 6i 专项 |
| EQ 读 | `2B 4A` | 读：p1…p8=∅；响应 p2 当前模式（有符号单字节）、p8 为 36 字节/条的自定义记录（byte0 id、byte1 曲线点数、随后数据、余下 UTF-8 标签到 NUL） | 读 | 初始化读；部分写后重读 | `openfreebuds/driver/huawei/handler/config_equalizer.py:102-113`、`openfreebuds/driver/huawei/handler/config_equalizer.py:258-307`、`openfreebuds/driver/huawei/handler/config_equalizer.py:316-320` | A；无 6i 专项 |
| EQ 写内置/预置 | `2B 49` | p1 单字节模式 ID；6i 内置：1 default、2 hardbass、3 treble、9 voices；另有应用伪造 ID -56/-55（字节 200/201）走自定义载荷 | 写 | 等同命令响应，随后 `on_init()` 重读 | `openfreebuds/driver/huawei/handler/config_equalizer.py:15-24`、`openfreebuds/driver/huawei/handler/config_equalizer.py:191-256`；`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:24-29` | A；无 6i 专项 |
| EQ 写自定义 | `2B 49` | p1=ID 单字节，p2=len(data)，p3=曲线字节，p4=≤24 字节 UTF-8 标签，p5=动作（1 保存/更新、2 删除） | 写 | 等同命令响应；改变当前曲线时只更新本地并置 saved=false，切换模式/删除后重读 | `openfreebuds/driver/huawei/handler/config_equalizer.py:127-182`、`openfreebuds/driver/huawei/handler/config_equalizer.py:323-346`；`openfreebuds/driver/huawei/handler/config_equalizer.py:49-54` | A；无 6i 专项、无 6i 曲线抓包 |
| 语音语言读 | `0C 02` | 读：p1,p2=∅；仅当响应 p3 长度 >1 时读出 UTF-8 语言列表；不解析当前语言 | 读 | 初始化读；当前语言被置空字符串 | `openfreebuds/driver/huawei/handler/service_language.py:17-25` | A；无 6i 专项 |
| 语音语言写 | `0C 01` | p1=UTF-8 语言字符串，p2=单字节 01 | 写 | 等同命令响应；无重读 | `openfreebuds/driver/huawei/handler/service_language.py:27-32` | A；无 6i 专项；文档仅称英/中 |
| 查找耳机读状态（v2） | `2B 5E` | p1=单字节侧索引（0 左、1 右）；响应 p2 两字节 `[side, state]`，`state==0` 为响铃 true，否则 false | 读 | 初始化左右各读一次；每次写后 1 秒超时读回 | `openfreebuds/driver/huawei/handler/find_earbuds_v2.py:8-19`、`openfreebuds/driver/huawei/handler/find_earbuds_v2.py:26-55` | A；无 6i 专项 |
| 查找响铃/停止（v2） | `2B 5D` | p1 两字节 `[side_index, (0 开始 / 1 停止)]`；`change_rq_nowait` | 写 | 不等 ACK；随后发 `2B5E` 读回确认，未确认抛 `OfbDriverError` | `openfreebuds/driver/huawei/handler/find_earbuds_v2.py:57-74` | A；无 6i 专项 |
| 双连接开关读 | `2B 2F` | 读：p1=∅；响应 p1 单字节，`==01` 为 true | 读 | 初始化读 | `openfreebuds/driver/huawei/handler/dual_connect/handler.py:69-85`；`openfreebuds/driver/huawei/constants/spp_commands.py:16` | A；无 6i 专项 |
| 双连接开关写 | `2B 2E` | p1 单字节 01/00 | 写 | 等同命令响应；随后重读 enabled | `openfreebuds/driver/huawei/handler/dual_connect/handler.py:160-165` | A；无 6i 专项 |
| 双连接设备枚举 | `2B 31` | 发 p1=∅；设备返回若干条：p2 数量、p3 索引、p4 6 字节 MAC、p5 连接状态、p7 首选、p8 自动连接（6i 不读取）、p9 名称 | 枚举/通知 | 初始化枚举；`2B36` 变更事件后重新枚举 | `openfreebuds/driver/huawei/handler/dual_connect/handler.py:45-99`；`openfreebuds/driver/huawei/handler/dual_connect/models.py:4-22` | A；无 6i 专项；6i `w_auto_connect=False` |
| 双连接设首选 | `2B 32` | p1=6 字节 MAC；nowait | 写 | 不等 ACK；后续重新枚举 | `openfreebuds/driver/huawei/handler/dual_connect/handler.py:145-150` | A；无 6i 专项 |
| 双连接操作 | `2B 33` | 动态 tag = 命令号，value = 6 字节 MAC；命令号 1 CONNECT、2 DISCONNECT、3 UNPAIR、4 ENABLE_AUTO、5 DISABLE_AUTO；nowait | 写 | 不等 ACK；后续重新枚举 | `openfreebuds/driver/huawei/handler/dual_connect/handler.py:152-158`；`openfreebuds/driver/huawei/handler/dual_connect/constants.py:1-6` | A；6i 隐藏 auto_connect；无 6i 专项 |
| 双连接变更事件 | `2B 36` | 无请求参数；收到后触发重新初始化枚举 | 通知 | 事件驱动重新枚举 | `openfreebuds/driver/huawei/handler/dual_connect/handler.py:75-78`；`openfreebuds/driver/huawei/constants/spp_commands.py:20-21` | A；无 6i 专项 |

## 6. 6i 与 Pro 3 / Pro 4 的可能差异（只列 driver 配置差异）

Pro 3 和 Pro 4 共用同一个 Python driver：`HUAWEI FreeBuds Pro 4 -> OfbDriverHuaweiPro3`（`openfreebuds/driver/constants.py:22-23`、`docs/devices/HUAWEI_FreeBuds_Pro_4.md:5-7`）。因此对比对象是 `openfreebuds/driver/huawei/driver/per_model/buds_pro_3.py:12-34`。

1. **6i 独有/额外开启的入口**：三击 handler（6i `openfreebuds/driver/huawei/driver/per_model/buds_6i.py:18`；Pro 3 profile 未装配三击）、v2 查找耳机（6i `openfreebuds/driver/huawei/driver/per_model/buds_6i.py:32`；Pro 3 未装配查找）、双击通话动作（6i `w_in_call=True`；Pro 3 默认 `w_in_call=False`）、长按通话动作与拒接（6i `w_in_call=True, w_reject_call=True`；Pro 3 只有 `w_right=True`）。
2. **双连接自动连接标志**：6i 传 `w_auto_connect=False`，因此枚举结果里 `auto_connect` 为 `None`（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:31`、`openfreebuds/driver/huawei/handler/dual_connect/models.py:7`）；Pro 3 不传，默认 `True`（`openfreebuds/driver/huawei/handler/dual_connect/handler.py:35-38`）。候选 UI 不应在 6i 上照搬「自动连接」开关。
3. **EQ 内置 ID 不同**：6i `{1 default, 2 hardbass, 3 treble, 9 voices}`；Pro 3 `{5 default, 1 hardbass, 2 treble, 9 voice}`（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:24-29`、`openfreebuds/driver/huawei/driver/per_model/buds_pro_3.py:18-23`）。同一个数字在不同型号含义不同，不能共用固定 ID 表。
4. **EQ 伪造内置包**：6i 传 `w_fake_built_in=True`，会把应用内的 Symphony / Hi-Fi Live 曲线以负 ID 暴露并作为自定义载荷写回（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:24-29`、`openfreebuds/driver/huawei/handler/config_equalizer.py:15-24`、`openfreebuds/driver/huawei/handler/config_equalizer.py:94-98`）。Pro 3 的 profile 装配未传该标志，不能假设同样存在这套伪内置 ID。
5. **相同部分**：端口 1、ANC 动态档 + 通透 voice_boost、低时延、音质偏好、自动暂停、语音语言、滑动、长按右侧分离、信息/电量/佩戴基础 handler 两者都装配（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:13-32`、`openfreebuds/driver/huawei/driver/per_model/buds_pro_3.py:14-33`）。这只说明代码走同一套候选命令，不代表硬件行为完全一致。
6. **文档验证状态不同**：6i 设备文档每项标 ✅；Pro 3 文档每项 ❓（untested）；Pro 4 文档标部分可用，且注明 Windows 下 LDAC 会掉音频连接、佩戴只播音不自动暂停（`docs/devices/HUAWEI_FreeBuds_Pro_3.md:5-25`、`docs/devices/HUAWEI_FreeBuds_Pro_4.md:9-27`）。这些是参考项目声明，不可直接外推为 6i 的限制。
7. 以上都是 **driver 配置差异**，不能仅凭代码断言 6i 硬件一定缺少/具备某功能；需要 6i 实机验证。

## 7. 不可照搬内容与原因

1. **不能直接照搬 Python handler 架构**：`OfbDriverHandlerHuawei`、asyncio Event/future、动态属性事件总线是桌面端形态；目标 Kotlin/Compose 需要重写为状态机/协程，但可保留「一次只挂一个同命令响应、5 秒级超时、init 失败不阻断其他模块」的语义（`openfreebuds/driver/huawei/driver/generic.py:28-99`、`openfreebuds/driver/huawei/driver/generic.py:145-180`）。
2. **不能照搬 Windows/Linux 的直接 RFCOMM channel 连接**：通用后端直接 `sock.connect((address, channel))`（`openfreebuds_backend/universal.py:10-16`），而 Android 公共 SDK 不提供向已配对设备直接传任意 RFCOMM channel 的同等接口；`createRfcommSocketToServiceRecord(SPP UUID)` 依赖 SDP 记录，能否命中厂商私有通道必须在 6i 目标机验证。`00001101` UUID 在此仓库甚至被注释掉（`openfreebuds/driver/huawei/driver/generic.py:36`），不能当作已验证的 6i 连接方式。
3. **不能照搬精确显示名匹配**：参考实现按 `"HUAWEI FreeBuds 6i"` 查表（`openfreebuds/driver/constants.py:17`），没有型号码校验；Android 上设备名可被系统改写/本地化，易把其他 FreeBuds 误配到 6i 字节映射。需要设备证据支持的稳定识别方式，而非只依赖名字。
4. **不能把接收 CRC 当作已校验**：`_handle_raw_pkg` 调 `from_bytes` 未启用 `validate_checksum`（`openfreebuds/driver/huawei/driver/generic.py:103`、`openfreebuds/driver/huawei/package.py:122`）。Kotlin 实现应把 CRC 校验做成显式、可测试的行为；参考代码只能作为发送端 CRC 算法的依据。
5. **不能照搬所有写后「成功」判定**：ANC/低时延忽略 ACK 状态，自动暂停存在恒真判断（`openfreebuds/driver/huawei/handler/config_auto_pause.py:32`、`openfreebuds/driver/huawei/package.py:89-97`）。需要以实际回读或明确状态码作为成功条件，不能复制「发出写命令就更新 UI」的做法。
6. **不能把 6i 文档的勾选全部当作回归已验证**：6i 专项测试只有 ANC voice_boost；只有长按通话路径明确标了真实 6i 抓包（`openfreebuds/driver/huawei/test/test_buds6i.py:17-39`、`openfreebuds/driver/huawei/test/test_gestures.py:135-171`）。其余只能标为候选，需要真机抓包/回读。
7. **不能把共享 handler 的所有能力都加到 6i UI**：例如佩戴读取虽然 handler 支持 `2B25`，6i 用默认 `w_read=False` 不发读请求；通透 adaptive 档 `4` 未启用；双连接 auto_connect 未启用（`openfreebuds/driver/huawei/driver/per_model/buds_6i.py:14,16,31`、`openfreebuds/driver/huawei/handler/state_in_ear.py:18-31`、`openfreebuds/driver/huawei/handler/anc.py:56-59`）。必须按 6i profile 的开关裁剪。
8. **不能照搬 EQ 的默认上限、行数和伪内置语义**：文档自定义数量是 `???`，代码默认 3；行数默认 10、标签上限 24 字节、伪内置 ID 和曲线是应用生成而非设备已确认（`openfreebuds/driver/huawei/handler/config_equalizer.py:15-25`、`openfreebuds/driver/huawei/handler/config_equalizer.py:49-50`、`openfreebuds/driver/huawei/handler/config_equalizer.py:323-346`；`docs/devices/HUAWEI_FreeBuds_6i.md:27-30`）。
9. **不能把 HONOR 变长 TLV 混入 6i**：6i 是固定 1 字节 tag + 1 字节 length；7-bit 变长 TLV 属于 HONOR 的 `variable_tlv_commands` 路径，6i 类未启用（`openfreebuds/driver/huawei/package.py:5-22`、`openfreebuds/driver/huawei/driver/generic.py:28-29`、`openfreebuds/driver/huawei/driver/generic.py:101-104`）。
10. **Fast Pair / BLE 广播不是该参考能提供的内容**：仓库没有对应实现或 6i 数据（§4）。Android 弹窗的 BLE 广播识别、Fast Pair 数据包解析需要另找参考并用目标机验证，不能从 OpenFreebuds 的 SPP 实现推导。
