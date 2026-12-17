简体中文 · [English](./README.en.md)

<p align="center">
  <a href="images/GTSWN.png"><img src="images/GTSWN.png" width="470" alt="GTSWN"></a>
</p>

<h1 align="center">GT-Simple-Wireless-Network</h1>
<p align="center"><strong><em>GTNH 无线电网模组</em></strong></p>

<p align="center">
  <a href="LICENSE"><img alt="代码许可 AGPL-3.0" src="https://img.shields.io/badge/License-AGPL--3.0-blue.svg"></a>
  <img alt="Minecraft 1.7.10" src="https://img.shields.io/badge/Minecraft-1.7.10-blue.svg">
  <img alt="Forge 10.13.4.1614" src="https://img.shields.io/badge/Forge-10.13.4.1614-blue.svg">
  <a href="https://github.com/GTNewHorizons/GT-New-Horizons-Modpack"><img alt="GTNH 2.9.0 – 2.9.3" src="https://img.shields.io/badge/GTNH-2.9.0--2.9.3-orange.svg"></a>
  <img alt="GTSWN 最新版本" src="https://img.shields.io/github/v/release/MIAOKATZE/GT-Simple-Wireless-Network?label=GTSWN&amp;color=green">
</p>

**无线 EU 传输、能源与设备监控、ME 量子接入与矩阵编组输入。** 从第一对 LV 链路节点，到整座工厂的能源热图。

<p align="center">
  <a href="images/Wireless_Link_Nodes_Showcase.png"><img src="images/Wireless_Link_Nodes_Showcase.png" alt="金色能源节点和紫色动力节点，两侧是链路终端"></a>
</p>

<p align="center">
  <a href="https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/tag/v2.2.10">下载</a> ·
  <a href="https://miaokatze.com/guide/gtswn">中文 Wiki</a> ·
  <a href="https://miaokatze.com/entry/gtswn-doc-4338ee65807b">无线链路</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-factory">工厂模式</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-dashboard">仪表盘</a>
</p>

## 饰品终端与轮盘

<p align="center">
  <a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" width="15%" alt="便携式无线网络监测终端"></a>
  <a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" width="15%" alt="无线网络链路终端，能源模式"></a>
  <a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" width="15%" alt="设备信息终端"></a>
  <a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" width="15%" alt="ME 网络量子终端"></a><br>
  <em>监测 · 链路 · 设备 · 量子</em>
</p>

八格专属 Baubles 饰品槽，四类终端共用一只轮盘。监测、链路和设备终端各占一格，余下五格留给不同颜色、不同名字的 ME 量子网络。

## 无线网络链路终端与覆盖板

<p align="center">
  <a href="images/renders/energy-node.png"><img src="images/renders/energy-node.png" width="21%" alt="链路节点（能源）"></a>
  <a href="images/items/wireless_energy_tap_output.webp"><img src="images/items/wireless_energy_tap_output.webp" width="16%" alt="无线网络链路终端，动力模式"></a>
  <a href="images/renders/dynamo-node.png"><img src="images/renders/dynamo-node.png" width="21%" alt="链路节点（动力）"></a>
</p>

金色的能源节点从无线电网取电，紫色的动力节点把发电机的 EU 送回电网。两端可以远隔千里，甚至不在同一个维度。

<p align="center">
  <a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" alt="两排不同电压的链路节点与彩色粒子"></a><br>
  <em>蜂窝中心随 GT 电压变色，外圈一金一紫。</em>
</p>

<p align="center">
  <a href="images/ui/energy-cover-zh.png"><img src="images/ui/energy-cover-zh.png" alt="能源节点的电压、缓冲容量与储能"></a><br>
  <em>链路节点（能源）· 缓冲区内有 96 EU</em>
</p>

### 无线链路动力仓与储能设备

<p align="center">
  <a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" width="22%" alt="无线链路动力仓，独立 LV 机壳"></a>
  <a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" width="22%" alt="无线链路能量元件"></a>
  <a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" width="22%" alt="无线链路致密能量元件"></a>
  <a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" width="22%" alt="无线链路电容库与谐振电容库共用的外观"></a><br>
  <em>动力仓 · 两款能量元件 · 电容库与谐振电容库</em>
</p>

无线链路动力仓只向电网上传 EU。能量元件把电送进 ME 网络，致密版的容量是普通版的八倍。两种 Ender IO 无线电容库沿线缆为设备供电。

<p align="center">
  <a href="https://miaokatze.com/entry/gtswn-doc-4338ee65807b">无线链路与储能</a>
</p>

## ME 网络量子终端与节点

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" alt="ME 网络量子节点，以及两组接入不同网络的设备"></a>
</p>

远处的 AE2 设备通过量子节点接入同一个 ME 控制器。十六种网络配色沿着节点、连接边缘和并入粒子一路延伸。

<p align="center">
  <a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" width="19%" alt="ME 网络量子节点"></a>
  <a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" width="12%" alt="量子并入锚点"></a>
  <a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" width="12%" alt="网络传送锚点"></a>
  <a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" width="12%" alt="无线链路锚点"></a><br>
  <em>量子节点 · 量子并入、网络传送与无线链路锚点</em>
</p>

<p align="center">
  <a href="https://miaokatze.com/entry/gtswn-doc-855e32ce0e04">ME 量子网络</a>
</p>

## 矩阵编组输入与镜像共享

<p align="center">
  <a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" width="22%" alt="矩阵编组物品输入总线 (ME)"></a>
  <a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" width="22%" alt="矩阵编组流体输入总线 (ME)"></a>
  <a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" width="22%" alt="矩阵编组物品输入镜像 (ME)"></a>
  <a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" width="22%" alt="矩阵编组流体输入镜像 (ME)"></a><br>
  <em>物品与流体输入总线 · 物品与流体输入镜像</em>
</p>

一组 2 至 20 个仓室只占一个 ME 频道。装配线按样板里的位置收料，哪怕两格都是同一种导线。

LuV 已有物品和流体输入总线。ZPM 的镜像让同维度的装配线共用样板和实际库存。

<p align="center">
  <a href="https://miaokatze.com/entry/gtswn-matrix-guide">矩阵编组输入</a>
</p>

## 从随身监测到整面信息屏

**便携式无线网络监测终端**把电网储量和净变化带到 HUD，还能随身查看最多 16 块网络信息屏。**无线能量监视器**则让电网的高低水位变成红石信号。

<p align="center">
  <a href="images/ui/portable-history-zh.png"><img src="images/ui/portable-history-zh.png" alt="便携监测终端的五分钟 EU 储量与变化速率"></a><br>
  <em>蓝线是储量，黄线是充电速率。即使充电慢了下来，储量还在涨。</em>
</p>

网络信息屏和拓展屏拼成一面墙，无线 EU 与 AE 库存的走势、余量一目了然。

<p align="center">
  <a href="images/world/wall-zh.png"><img src="images/world/wall-zh.png" alt="无线 EU 网络信息屏上的储能柱状图与实时速率折线"></a><br>
  <em>9 × 5 网络信息屏 · 八台蒸汽涡轮为电网充电</em>
</p>

<p align="center">
  <a href="images/ui/power-dashboard-zh.png"><img src="images/ui/power-dashboard-zh.png" alt="仪表盘中的电网走势、储能与两台设备的功率"></a><br>
  <em>电力仪表盘 · 储量 14.6M EU，近 30 秒平均净变化 −256 EU/t</em>
</p>

## 设备信息终端

<p align="center">
  <a href="images/ui/device-info-zh.png"><img src="images/ui/device-info-zh.png" alt="设备信息终端的三台设备：两台运行，一台待机"></a><br>
  <em>一台耗电，一台发电，另一台还在等活。</em>
</p>

## 工厂模式与自定义仪表盘

<p align="center">
  <a href="images/world/factory.png"><img src="images/world/factory.png" alt="俯瞰八组发电机与电炉"></a><br>
  <em>24 台 LV 蒸汽涡轮发电机与 24 台 LV 电炉</em>
</p>

工厂模式能把镜头拉到整个厂区。八组设备，哪一半吃电，哪一半发电，热图上清清楚楚。

<p align="center">
  <a href="images/world/thermal.png"><img src="images/world/thermal.png" alt="相同机位的原生能源热图"></a><br>
  <em>前排橙色的电炉在用电，后排绿色的涡轮在发电。</em>
</p>

设备读数、网络曲线与库存能拼成自己的仪表盘。标准、复古、工业、简约四种外观共用一套布局，还能分享预设。

<p align="center">
  <a href="images/ui/production-dashboard-zh.png"><img src="images/ui/production-dashboard-zh.png" alt="六台设备的运行总览和生产目标"></a><br>
  <em>生产仪表盘 · 4 台运行，1 台空闲，1 台停机</em>
</p>

<p align="center">
  <a href="https://miaokatze.com/entry/gtswn-preview-factory">工厂全景</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-dashboard">仪表盘与预设</a>
</p>

### BetterQuesting

**简易无线网络**任务线共 28 题，从 LV 无线供电延伸到工厂监测、ME 量子网络和矩阵编组。

## 下载与依赖

[GTSWN v2.2.10](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/tag/v2.2.10) · [最新发布版](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest) · [中文 Wiki](https://miaokatze.com/guide/gtswn)

| 前置 | 版本 |
| --- | --- |
| GTNH | 2.9.0–2.9.3（主测 2.9.3） |
| [MIAOKATZE Core](https://github.com/MIAOKATZE/MIAOKATZE-Core) | 1.0.9（最低） |

另需 GregTech 和 Applied Energistics 2。可选联动：Ender IO、Baubles、NEI、WAILA、BetterQuesting 和 MatterManipulator。

GTNH 非官方模组。发行版含本体和 Core 的客户端与服务端共用运行包。

## 许可证与致谢

代码采用 [AGPLv3](LICENSE) 及[合理附加条款](AGPL-ADDITIONAL-TERMS.zh-CN.md)，指定独立素材采用 [CC BY-NC-ND 4.0](ASSET-LICENSE.zh-CN.md)。两项许可自 v2.1.23 起分别适用，既有有效授权不受影响。[署名、第三方例外与合规声明](NOTICE.zh-CN.md) · [素材范围](LICENSES/asset-scope.json)

感谢 GTNH、Applied Energistics 2 和 Ender IO 的开发者，以及分享链路与量子节点实拍的玩家。
