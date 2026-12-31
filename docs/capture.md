# FreeBuds 6i 抓包方法（docs/capture.md）

目标：拿到带标注的 6i 实机日志，用来确认或推翻 `devices/huawei_freebuds_6i.json` 中 `verified:false` 的命令、值映射与未知项。

## 1. 手机侧准备

1. 设置 → 关于手机 → 连点版本号开启开发者选项。
2. 开发者选项 → 开启「启用蓝牙 HCI 信息收集日志」（Bluetooth HCI snoop log）。
3. （部分机型）开发者选项 → 选择「始终开启」或抓包后重启一次蓝牙。
4. 手机连上 FreeBuds 6i，先**只连耳机、不打开华为智慧音频/智慧生活**，用于抓取第三方 App 的基线会话。
5. 如需对照官方行为，再打开华为智慧音频，逐项点击并记录时间线（见第 3 节）。
6. 抓包期间记录时间线与操作（例如：`14:02:10 开盖`、`14:02:40 点降噪-深度`）。

## 2. 导出日志

非 Root 路径（推荐）：

```powershell
adb bugreport D:\Dev\earpop-capture\bugreport.zip
```

或直接拉取（Android 10+ 常见路径，权限不足时用 bugreport）：

```powershell
adb shell ls /data/misc/bluetooth/logs/
adb pull /data/misc/bluetooth/logs/btsnoop_hci.log D:\Dev\earpop-capture\btsnoop_hci.log
```

Root 设备可用 `adb root` 后再拉；模拟器/工程机路径可能在 `/data/misc/bluedroid/`。

## 3. 6i 抓包核对清单（对应设备档案）

按顺序每项之间间隔 ≥2 秒，便于在日志里切分：

| # | 操作 | 目的（对应 JSON id） |
|---|---|---|
| 1 | 连接耳机，静置 5s | 01/07 设备信息（配色 TLV25、固件、序列号）、01/08 电量、2B/2A 状态 |
| 2 | 智慧音频：关闭 → 降噪（智慧动态/轻度/均衡/深度各选一次） | 2B/04 四档写帧、2B/2A 回读、FF 过渡 |
| 3 | 切到通透 → 开关「透传人声」两次 | 2B/04 `02 01` / `02 02` 与回读 |
| 4 | 音效：默认/低音/高音/清晰人声/古典交响/Hi-Fi 现场 各选一次 | 2B/49 预设（确认 200/201 是否内置 ID）、2B/4A 状态 |
| 5 | 自定义 EQ：改 10 段、改名「Test 01」、保存、删除 | 2B/49 自定义布局、槽 64..66、写操作码 |
| 6 | 手势：双击左/右、三击左/右、长按左/右各换一个动作；滑动换动作 | 01/1F、01/25、2B/16、2B/1E 写帧与 2B/17、2B/1F 回读 |
| 7 | 佩戴检测开关各切一次；摘戴左/右耳 | 2B/10/11、2B/25 |
| 8 | 低时延开关各切一次 | 2B/6C 写帧，确认是否有回包 |
| 9 | 双设备开关切一次；若官方 App 能列出第二台设备，做断开/切换/恢复 | 2B/2E/2F、2B/31/32/33 |
| 10 | 查找：左耳响铃→停止，右耳响铃→停止 | 2B/5D/5E |
| 11 | 音质优先开关 | 2B/A2/A3（确认查询 TLV 是 `0100` 还是 `0101`） |
| 12 | 合盖/开盖各 5 次（不操作耳机） | BLE 扫描（0xFDEE 或其他）是否有 6i 开盖广播 |
| 13 | 手机 A 控制耳机时，用手机 B 连接并控制 | 被占用时 SPP 失败/成功的行为，为「接管」提示定判定 |

## 4. Wireshark 分析

1. 打开 `btsnoop_hci.log`（Wireshark 可直接识别 btsnoop 封装）。
2. 过滤 RFCOMM 帧：`btrfcomm`（或 `btl2cap` 后看 PSM 0x0003 的 L2CAP 通道；同时保留 ATT/HCI 看 BLE 广播）。
3. 找到包含 `5a 00 .. 00` 并且符合下方结构的流，`Follow` → `Bluetooth RFCOMM` / `Raw`：
   ```
   5A <len:u16 BE> 00 <service> <command> <TLV...> <crc:u16 BE>
   len = 1 + service(1) + command(1) + Σ(2 + value_len)；总长 = len + 5
   ```
4. 用 `Edit → Find Packet` 搜十六进制 `5a00`，或导出为 hex 后按上述规则脚本切帧。
5. 每条命令记录：方向（手机→耳机 / 耳机→手机）、完整帧、时间戳、对应操作。
6. BLE 观察：过滤 `btatt` / `btle` 或 `btcommon.eir_ad.service_data`，搜索 `FDEE` 或 FreeBuds 广播名；记录 service data 原始 hex。

## 5. 标注与入库

- 新确认的命令写入 `devices/huawei_freebuds_6i.json`：更新 `payload` / `readback`、把 `verified` 改为 `true`、`evidence` 改为 `captured_6i` 或 `setter_captured_6i`，`source` 增加 `user-capture/<文件名>:<行/帧号>`。
- 新抓包帧加入测试向量（脱敏，去掉 MAC/序列号）；不要把未确认的字节升级为 verified。
- 诊断导出必须去掉 MAC 与序列号（见任务 P5 要求）。

## 6. 占用/接管现象记录模板

| 时间 | 手机 A 状态 | 手机 B 操作 | 现象/错误 | 结论 |
|---|---|---|---|---|
| | 已连 6i，正在控制 | B 打开智慧音频连接 | | |
| | | B 点降噪 | | |
