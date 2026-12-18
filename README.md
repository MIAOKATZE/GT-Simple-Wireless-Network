简体中文 · [English](./README.en.md)

<p align="center">
  <a href="images/GTSWN.png"><img src="images/GTSWN.png" width="640" alt="GTSWN"></a>
</p>

<h1 align="center">GT-Simple-Wireless-Network</h1>
<p align="center"><strong><em>GTNH 无线电网、ME 量子网络、矩阵编组与工厂监控模组</em></strong></p>

<p align="center">
  <a href="LICENSE"><img alt="代码许可 AGPL-3.0" src="https://img.shields.io/badge/License-AGPL--3.0-blue.svg"></a>
  <img alt="Minecraft 1.7.10" src="https://img.shields.io/badge/Minecraft-1.7.10-blue.svg">
  <img alt="Forge 10.13.4.1614" src="https://img.shields.io/badge/Forge-10.13.4.1614-blue.svg">
  <a href="https://github.com/GTNewHorizons/GT-New-Horizons-Modpack"><img alt="GTNH 2.9.0–2.9.3" src="https://img.shields.io/badge/GTNH-2.9.0--2.9.3-orange.svg"></a>
  <img alt="GTSWN 最新版本" src="https://img.shields.io/github/v/release/MIAOKATZE/GT-Simple-Wireless-Network?label=GTSWN&amp;color=green">
</p>

<p align="center">
  <a href="https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest">下载发布版</a> ·
  <a href="https://miaokatze.com/guide/gtswn">中文 Wiki</a> ·
  <a href="https://miaokatze.com/entry/gtswn-doc-4338ee65807b">无线链路</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-factory">工厂模式</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-dashboard">仪表盘</a>
</p>

## 基本信息

**GT-Simple-Wireless-Network (GTSWN)** 是面向 GTNH 的无线电网与工厂监控扩展模组，提供从 LV 到后期的跨维度无线 EU 传输、ME 量子接入、矩阵编组输入、随身监测终端、工厂全景热图与自定义仪表盘。详细上手与操作说明见 [中文 Wiki](https://miaokatze.com/guide/gtswn)。

| 项目 | 说明 |
| --- | --- |
| **当前版本** | `v2.2.11`（[最新发布版](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest)） |
| **目标整包** | GTNH **2.9.0–2.9.3**（主测 **2.9.3**） |
| **游戏与加载器** | Minecraft **1.7.10** · Forge **10.13.4.1614** |
| **安装位置** | **客户端与服务端均需安装**（请使用普通运行包，切勿安装 `-dev` / `-sources`） |
| **必需前置** | [MIAOKATZE Core](https://github.com/MIAOKATZE/MIAOKATZE-Core) **1.0.9**（最低）、GregTech、Applied Energistics 2 |
| **可选联动** | Ender IO、Baubles、NEI、WAILA、BetterQuesting（内置 28 题双语任务线）、MatterManipulator |

## 无线网络链路与电网可视化

**金色能源节点**从无线电网取电供给机器，**紫色动力节点**将发电机的 EU 上传至无线电网，支持跨距离与跨维度传输。节点蜂窝中心随 GT 电压等级自动变色，兼容配置复制与 MatterManipulator。

<p align="center">
  <a href="images/Wireless_Link_Nodes_Showcase.png"><img src="images/Wireless_Link_Nodes_Showcase.png" width="760" alt="金色能源节点与紫色动力节点"></a><br>
  <em>金色能源节点与紫色动力节点，两侧为无线网络链路终端</em>
</p>

<p align="center">
  <a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" width="760" alt="电压配色与粒子"></a><br>
  <em>两排不同电压等级的链路节点 · 蜂窝中心随 GT 电压自动变色</em>
</p>

<p align="center">
  <a href="images/ui/energy-cover-zh.png"><img src="images/ui/energy-cover-zh.png" width="560" alt="能源节点界面"></a><br>
  <em>链路节点（能源）面板 · 实时显示电压、缓冲容量与当前储能</em>
</p>

### 电网可视化

直接透视无线电网的**能源分布**与**实时功率流向**，清晰呈现各节点连接与供耗电状态。

<p align="center">
  <a href="images/Wireless_Tap_Grid_Energy.png"><img src="images/Wireless_Tap_Grid_Energy.png" width="760" alt="电网可视化：能源"></a><br>
  <em>电网可视化（能源）· 节点连接与储能分布</em>
</p>

<p align="center">
  <a href="images/Wireless_Tap_Grid_Power.png"><img src="images/Wireless_Tap_Grid_Power.png" width="760" alt="电网可视化：功率"></a><br>
  <em>电网可视化（功率）· 实时输入与输出流向</em>
</p>

### 无线链路动力仓与储能设备

- **无线链路动力仓**：独立仓室，专用于将发电 EU 上传至无线电网。
- **无线链路能量元件 / 致密能量元件**：直接为 ME 网络供电，致密版容量为普通版的 **8 倍**。
- **无线链路电容库 / 谐振电容库**：接入 Ender IO 线缆，沿线缆为周边设备供电。

<p align="center">
  <a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" height="120" alt="无线链路动力仓"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" height="120" alt="无线链路能量元件"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" height="120" alt="无线链路致密能量元件"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" height="120" alt="无线链路电容库"></a><br>
  <em>无线链路动力仓 · 能量元件 · 致密能量元件 · 无线电容库 / 谐振电容库</em>
</p>

## ME 量子网络与矩阵编组

### ME 网络量子节点

让远端 AE2 设备无线并入同一个 ME 控制器，提供 **16 种网络配色**、网络权限安全与整组搬迁能力，并配套量子并入、网络传送与无线链路三类锚点。

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" width="760" alt="ME 网络量子节点实景"></a><br>
  <em>ME 网络量子节点 · 两组接入不同配色量子网络的 AE2 设备</em>
</p>

<p align="center">
  <a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" height="96" alt="ME 网络量子节点"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" height="72" alt="量子并入锚点"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" height="72" alt="网络传送锚点"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" height="72" alt="无线链路锚点"></a><br>
  <em>ME 网络量子节点 · 量子并入锚点 · 网络传送锚点 · 无线链路锚点</em>
</p>

### 矩阵编组输入与镜像（LuV / ZPM）

一组 **2–20 个仓室仅占用 1 个 ME 频道**。装配线严格按样板槽位顺序收料，即便相邻槽位为同种材料也不会错位。LuV 提供物品与流体输入总线，ZPM 提供镜像版本，支持同维度装配线共用样板与真实库存。

<p align="center">
  <a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" height="120" alt="矩阵编组物品输入总线"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" height="120" alt="矩阵编组流体输入总线"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" height="120" alt="矩阵编组物品输入镜像"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" height="120" alt="矩阵编组流体输入镜像"></a><br>
  <em>物品输入总线 (LuV) · 流体输入总线 (LuV) · 物品输入镜像 (ZPM) · 流体输入镜像 (ZPM)</em>
</p>

## 饰品终端与轮盘

新增 **8 格专属 Baubles 饰品槽**：监测终端、链路终端、设备信息终端各占 1 格，余下 5 格可同时佩戴不同配色与命名的 ME 量子终端，并配套快捷切换轮盘。

<p align="center">
  <a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" height="68" alt="便携式无线网络监测终端"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" height="68" alt="无线网络链路终端（能源）"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" height="68" alt="设备信息终端"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" height="68" alt="ME 网络量子终端"></a><br>
  <em>便携监测终端 · 无线网络链路终端 · 设备信息终端 · ME 网络量子终端</em>
</p>

<p align="center">
  <a href="images/Terminal_Baubles_Wheel_Showcase.png"><img src="images/Terminal_Baubles_Wheel_Showcase.png" width="760" alt="Baubles 饰品槽与终端轮盘"></a><br>
  <em>8 格专属 Baubles 饰品槽与快捷终端轮盘</em>
</p>

## 便携监测、信息屏与设备终端

- **便携式无线网络监测终端**：在 HUD 实时显示电网储量与净变化速率，并可随身浏览最多 **16 块**网络信息屏。
- **无线能量监视器**：按高/低水位阈值输出红石信号，用于自动启停发电。
- **网络信息屏 / 拓展屏**：可拼接展示无线 EU 储量曲线与 AE 库存走势。
- **设备信息终端**：集中汇总多台机器的耗电、发电与待机运行状态，并支持玩家监测档案保存与多人共享。

<p align="center">
  <a href="images/ui/portable-history-zh.png"><img src="images/ui/portable-history-zh.png" width="720" alt="便携监测终端五分钟 EU 曲线"></a><br>
  <em>便携式无线网络监测终端 · 5 分钟 EU 储量与充电速率曲线</em>
</p>

<p align="center">
  <a href="images/ui/device-info-zh.png"><img src="images/ui/device-info-zh.png" width="720" alt="设备信息终端"></a><br>
  <em>设备信息终端 · 耗电、发电与待机设备状态一览</em>
</p>

## 工厂模式与自定义仪表盘

**工厂模式**提供整片厂区的全景俯瞰、自由视角与实时能源热图，无需逐台靠近机器即可总览耗电、发电与运行情况。

<p align="center">
  <a href="images/v2.0.25/factory-mode.png"><img src="images/v2.0.25/factory-mode.png" width="760" alt="工厂模式：设备状态与能源热图"></a><br>
  <em>工厂模式 · 设备运行状态与能源热图集中查看</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-overview.png"><img src="images/v2.0.25/factory-overview.png" width="760" alt="工厂全景"></a><br>
  <em>工厂全景 · 从整体布局查看整片生产现场</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-camera.png"><img src="images/v2.0.25/factory-camera.png" width="760" alt="自由视角"></a><br>
  <em>自由视角 · 平移、旋转与缩放观察厂区</em>
</p>

<p align="center">
  <a href="images/world/factory.png"><img src="images/world/factory.png" width="760" alt="实景：24 台蒸汽涡轮与 24 台电炉"></a><br>
  <em>实景俯瞰 · 24 台 LV 蒸汽涡轮发电机与 24 台 LV 电炉</em>
</p>

<p align="center">
  <a href="images/world/thermal.png"><img src="images/world/thermal.png" width="760" alt="原生能源热图"></a><br>
  <em>同机位原生能源热图 · 橙色为耗电设备，绿色为发电设备</em>
</p>

**自定义仪表盘**可将设备读数、电网历史曲线、AE 库存与生产目标自由拼装在一个工作区中，提供**标准、复古、工业、简约**四种外观主题、可视化组件编辑器与预设导出/导入分享。

<p align="center">
  <a href="images/v2.0.25/dashboard.png"><img src="images/v2.0.25/dashboard.png" width="760" alt="自定义仪表盘"></a><br>
  <em>自定义仪表盘 · 将常用监控集中在一处</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-themes.png"><img src="images/v2.0.25/dashboard-themes.png" width="760" alt="四种外观主题"></a><br>
  <em>四种外观主题 · 标准 · 复古 · 工业 · 简约</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-expandability.png"><img src="images/v2.0.25/dashboard-expandability.png" width="760" alt="自由扩展组件"></a><br>
  <em>自由扩展 · 组合多种组件与实时监控内容</em>
</p>

<p align="center">
  <a href="images/v2.0.25/widget-editor.png"><img src="images/v2.0.25/widget-editor.png" width="760" alt="组件编辑器"></a><br>
  <em>组件编辑 · 自定义样式、内容与显示方式</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-placement.png"><img src="images/v2.0.25/preset-placement.png" width="600" alt="组件库与预设"></a><br>
  <em>组件库与预设 · 按需选择、自由拼接</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-sharing.png"><img src="images/v2.0.25/preset-sharing.png" width="720" alt="预设分享"></a><br>
  <em>预设分享 · 导出与导入自己的仪表盘布局</em>
</p>

<p align="center">
  <a href="images/ui/power-dashboard-zh.png"><img src="images/ui/power-dashboard-zh.png" width="760" alt="电力仪表盘"></a><br>
  <em>电力仪表盘 · 电网储量、净变化速率与设备实时功率</em>
</p>

<p align="center">
  <a href="images/ui/production-dashboard-zh.png"><img src="images/ui/production-dashboard-zh.png" width="760" alt="生产仪表盘"></a><br>
  <em>生产仪表盘 · 设备运行总览与生产目标追踪</em>
</p>

## BetterQuesting 任务线

内置中英双语 **简易无线网络** 任务线，共 **28 题**，覆盖无线供电、饰品轮盘、监测终端、信息屏、工厂模式、仪表盘预设分享、监测档案、矩阵编组输入/镜像与 ME 量子网络安全，更新版本时自动保留原有进度。

<p align="center">
  <a href="images/BetterQuest.png"><img src="images/BetterQuest.png" width="600" alt="简易无线网络 28 题任务线"></a>
</p>

## 许可证与致谢

代码采用 [AGPLv3](LICENSE) 及[合理附加条款](AGPL-ADDITIONAL-TERMS.zh-CN.md)，指定独立素材采用 [CC BY-NC-ND 4.0](ASSET-LICENSE.zh-CN.md)。两项许可自 v2.1.23 起分别适用，既有有效授权不受影响。[署名、第三方例外与合规声明](NOTICE.zh-CN.md) · [素材范围](LICENSES/asset-scope.json)

感谢 GTNH、Applied Energistics 2 和 Ender IO 的开发者，以及提供实机截图的玩家。
