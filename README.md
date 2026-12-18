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

## 模组简介

**GT-Simple-Wireless-Network (GTSWN)** 为 GTNH 2.9.0–2.9.3 提供一套从 LV 一直用到后期的无线能源传输、ME 量子接入、矩阵编组输入与工厂级可视化监控工具。无需铺设跨基地/跨维度线缆，即可统一供电、监控设备并管理 AE2 网络。

| 核心模块 | 主要功能 | 典型阶段 / 用途 |
| --- | --- | --- |
| **无线链路与储能** | 能源/动力链路节点覆盖板、无线链路动力仓、ME 能量元件（普通/致密）、Ender IO 无线电容库 | LV 起步，跨距离与跨维度传输 EU |
| **ME 量子网络** | ME 网络量子节点、16 色网络配色、量子并入/传送/无线链路锚点、权限与整组搬迁 | 远端 AE2 设备无线并入同一控制器 |
| **矩阵编组输入** | 物品/流体输入总线（LuV）与镜像（ZPM），2–20 个仓室仅占 1 个 ME 频道 | 装配线按样板槽位顺序精准收料 |
| **监测终端与信息屏** | 便携无线网络监测终端、设备信息终端、无线能量监视器（红石）、可拼墙网络信息屏 | 随身 HUD 趋势图、高/低水位红石控制 |
| **工厂模式与仪表盘** | 全景俯瞰、自由镜头、能源热图、自定义仪表盘（4 套外观 + 预设导出/导入） | 集中审计整座工厂的耗电、发电与生产状态 |
| **Baubles 轮盘与任务** | 8 格专属饰品槽（监测/链路/设备各 1 格 + 5 格量子终端），内置 28 题双语 BQ 任务线 | 按 `C` 键一键切换终端与网络 |

## 工厂模式与自定义仪表盘

GTSWN 的核心亮点是**工厂模式**与**自定义仪表盘**：无需逐台打开机器 GUI，直接从全局俯瞰整片厂区、查看能源热图，并自由组合自己的监控面板。

<table>
  <tr>
    <td align="center" width="33%"><a href="images/v2.0.25/factory-mode.png"><img src="images/v2.0.25/factory-mode.png" width="100%" alt="工厂模式：设备状态与能源热图"></a><br><sub><b>工厂模式</b><br>集中查看设备状态与实时能源热图</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/factory-overview.png"><img src="images/v2.0.25/factory-overview.png" width="100%" alt="工厂全景"></a><br><sub><b>工厂全景</b><br>从整体布局俯瞰各条产线与机器</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/factory-camera.png"><img src="images/v2.0.25/factory-camera.png" width="100%" alt="自由视角"></a><br><sub><b>自由视角</b><br>平移、旋转与缩放观察工厂现场</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%"><a href="images/world/factory.png"><img src="images/world/factory.png" width="100%" alt="实景：24 台蒸汽涡轮与 24 台电炉"></a><br><sub><b>实景俯瞰</b> · 24 台 LV 蒸汽涡轮与 24 台 LV 电炉</sub></td>
    <td align="center" width="50%"><a href="images/world/thermal.png"><img src="images/world/thermal.png" width="100%" alt="同机位原生能源热图"></a><br><sub><b>原生能源热图</b> · 橙色用电，绿色发电</sub></td>
  </tr>
</table>

**自定义仪表盘**可将设备读数、电网历史曲线、AE 库存和生产目标自由拼装，支持**标准 / 复古 / 工业 / 简约**四种外观，并支持将布局导出为预设分享给队友。

<table>
  <tr>
    <td align="center" width="33%"><a href="images/v2.0.25/dashboard.png"><img src="images/v2.0.25/dashboard.png" width="100%" alt="自定义仪表盘"></a><br><sub><b>自定义仪表盘</b><br>将常用监控集中在一个工作区</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/dashboard-themes.png"><img src="images/v2.0.25/dashboard-themes.png" width="100%" alt="四种外观主题"></a><br><sub><b>四种外观主题</b><br>标准 · 复古 · 工业 · 简约</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/dashboard-expandability.png"><img src="images/v2.0.25/dashboard-expandability.png" width="100%" alt="自由扩展组件"></a><br><sub><b>自由扩展</b><br>组合多种组件与实时监控读数</sub></td>
  </tr>
  <tr>
    <td align="center" width="33%"><a href="images/v2.0.25/widget-editor.png"><img src="images/v2.0.25/widget-editor.png" width="100%" alt="组件编辑器"></a><br><sub><b>组件编辑器</b><br>调整样式、内容与显示方式</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/preset-placement.png"><img src="images/v2.0.25/preset-placement.png" width="100%" alt="组件库与预设摆放"></a><br><sub><b>组件库与预设</b><br>按需选择、自由拼接布局</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/preset-sharing.png"><img src="images/v2.0.25/preset-sharing.png" width="100%" alt="预设分享"></a><br><sub><b>预设分享</b><br>导出与导入自定义仪表盘布局</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%"><a href="images/ui/power-dashboard-zh.png"><img src="images/ui/power-dashboard-zh.png" width="100%" alt="电力仪表盘"></a><br><sub><b>电力仪表盘</b> · 电网走势、储能与设备功率</sub></td>
    <td align="center" width="50%"><a href="images/ui/production-dashboard-zh.png"><img src="images/ui/production-dashboard-zh.png" width="100%" alt="生产仪表盘"></a><br><sub><b>生产仪表盘</b> · 设备运行总览与生产目标</sub></td>
  </tr>
</table>

## 饰品终端与 C 键轮盘

GTSWN 新增 **8 格专属 Baubles 饰品槽**：监测终端、链路终端、设备信息终端各占 1 格，余下 5 格用于佩戴不同颜色与名称的 ME 量子终端。按下 **`C` 键**即可唤出快捷轮盘切换终端。

<table>
  <tr>
    <td align="center" width="25%"><a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" width="72" alt="便携式无线网络监测终端"></a><br><sub><b>便携监测终端</b><br>HUD 储量与 16 屏速览</sub></td>
    <td align="center" width="25%"><a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" width="72" alt="无线网络链路终端（能源）"></a><br><sub><b>链路终端</b><br>安装/配置无线节点</sub></td>
    <td align="center" width="25%"><a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" width="72" alt="设备信息终端"></a><br><sub><b>设备信息终端</b><br>查看机器功耗与状态</sub></td>
    <td align="center" width="25%"><a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" width="72" alt="ME 网络量子终端"></a><br><sub><b>ME 量子终端</b><br>最多绑定 5 组网络</sub></td>
  </tr>
</table>

<p align="center">
  <a href="images/Terminal_Baubles_Wheel_Showcase.png"><img src="images/Terminal_Baubles_Wheel_Showcase.png" width="760" alt="Baubles 饰品栏与 C 键终端轮盘展示"></a><br>
  <sub><em>8 格专属 Baubles 饰品槽与 C 键快捷轮盘</em></sub>
</p>

## 无线网络链路与电网可视化

**金色能源节点**从无线电网取电供给机器，**紫色动力节点**将发电机的 EU 上传至无线电网，支持跨距离、跨维度传输。节点蜂窝中心会随 GT 电压等级自动变色，支持 **MatterManipulator** 与配置复制。

<table>
  <tr>
    <td align="center" width="50%"><a href="images/Wireless_Link_Nodes_Showcase.png"><img src="images/Wireless_Link_Nodes_Showcase.png" width="100%" alt="金色能源节点与紫色动力节点"></a><br><sub><b>能源节点与动力节点</b> · 两侧为链路终端</sub></td>
    <td align="center" width="50%"><a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" width="100%" alt="电压配色与粒子"></a><br><sub><b>电压配色</b> · 蜂窝中心随 GT 电压等级变色</sub></td>
  </tr>
</table>

### 电网可视化

使用链路终端可直接查看当前电网的**能源分布**与**功率流向**，快速定位高耗电节点与发电来源。

<table>
  <tr>
    <td align="center" width="50%"><a href="images/Wireless_Tap_Grid_Energy.png"><img src="images/Wireless_Tap_Grid_Energy.png" width="100%" alt="电网可视化：能源"></a><br><sub><b>电网可视化（能源）</b> · 节点连接与储能状态</sub></td>
    <td align="center" width="50%"><a href="images/Wireless_Tap_Grid_Power.png"><img src="images/Wireless_Tap_Grid_Power.png" width="100%" alt="电网可视化：功率"></a><br><sub><b>电网可视化（功率）</b> · 实时输入/输出流向</sub></td>
  </tr>
</table>

### 动力仓与储能设备

<table>
  <tr>
    <td align="center" width="25%"><a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" width="110" alt="无线链路动力仓"></a><br><sub><b>无线链路动力仓</b><br>仅向电网上传 EU</sub></td>
    <td align="center" width="25%"><a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" width="110" alt="无线链路能量元件"></a><br><sub><b>能量元件</b><br>直接为 ME 网络供电</sub></td>
    <td align="center" width="25%"><a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" width="110" alt="无线链路致密能量元件"></a><br><sub><b>致密能量元件</b><br>容量为普通版 8 倍</sub></td>
    <td align="center" width="25%"><a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" width="110" alt="无线链路电容库"></a><br><sub><b>电容库 / 谐振电容库</b><br>沿 Ender IO 线缆供电</sub></td>
  </tr>
</table>

<p align="center">
  <a href="images/ui/energy-cover-zh.png"><img src="images/ui/energy-cover-zh.png" width="680" alt="能源节点配置界面"></a><br>
  <sub><em>链路节点（能源）配置界面：可查看电压、缓冲容量与当前储能</em></sub>
</p>

## ME 量子网络与矩阵编组

**ME 网络量子节点**让远端 AE2 设备直接接入同一个 ME 控制器，支持 **16 种网络配色**、权限控制与整组搬迁。

<table>
  <tr>
    <td align="center" width="25%"><a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" width="110" alt="ME 网络量子节点"></a><br><sub><b>ME 网络量子节点</b><br>跨距接入 AE2 网络</sub></td>
    <td align="center" width="25%"><a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" width="72" alt="量子并入锚点"></a><br><sub><b>量子并入锚点</b><br>并入既有量子网络</sub></td>
    <td align="center" width="25%"><a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" width="72" alt="网络传送锚点"></a><br><sub><b>网络传送锚点</b><br>传送与跨网绑定</sub></td>
    <td align="center" width="25%"><a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" width="72" alt="无线链路锚点"></a><br><sub><b>无线链路锚点</b><br>链路升级与配方材料</sub></td>
  </tr>
</table>

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" width="760" alt="ME 网络量子节点实景"></a><br>
  <sub><em>两组接入不同配色量子网络的 AE2 设备</em></sub>
</p>

### 矩阵编组输入与镜像（LuV / ZPM）

一组 **2–20 个仓室仅占用 1 个 ME 频道**。装配线会严格按样板槽位顺序收料，即使两格材料完全相同。LuV 提供物品/流体输入总线，ZPM 提供镜像版本，支持同维度装配线共用样板与真实库存。

<table>
  <tr>
    <td align="center" width="25%"><a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" width="110" alt="矩阵编组物品输入总线"></a><br><sub><b>物品输入总线 (ME)</b><br>LuV · 按样板位收料</sub></td>
    <td align="center" width="25%"><a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" width="110" alt="矩阵编组流体输入总线"></a><br><sub><b>流体输入总线 (ME)</b><br>LuV · 按样板位收液</sub></td>
    <td align="center" width="25%"><a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" width="110" alt="矩阵编组物品输入镜像"></a><br><sub><b>物品输入镜像 (ME)</b><br>ZPM · 共享样板与库存</sub></td>
    <td align="center" width="25%"><a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" width="110" alt="矩阵编组流体输入镜像"></a><br><sub><b>流体输入镜像 (ME)</b><br>ZPM · 共享样板与库存</sub></td>
  </tr>
</table>

## 便携监测、信息屏与设备终端

- **便携式无线网络监测终端**：在 HUD 显示电网储量与净变化速率，可随身打开最多 **16 块**网络信息屏。支持充电电池，并在低电量时保留读数。
- **无线能量监视器**：根据电网高/低水位自动输出红石信号。
- **网络信息屏 / 拓展屏**：可拼成大型监控墙，实时展示无线 EU 与 AE 库存走势。
- **设备信息终端**：扫描并汇总周围多台机器的耗电、发电与待机状态。

<table>
  <tr>
    <td align="center" width="33%"><a href="images/ui/portable-history-zh.png"><img src="images/ui/portable-history-zh.png" width="100%" alt="便携监测终端历史曲线"></a><br><sub><b>便携监测终端</b> · 5 分钟 EU 储量与速率</sub></td>
    <td align="center" width="33%"><a href="images/world/wall-zh.png"><img src="images/world/wall-zh.png" width="100%" alt="网络信息屏墙"></a><br><sub><b>网络信息屏墙</b> · 9×5 储能柱状图与折线</sub></td>
    <td align="center" width="33%"><a href="images/ui/device-info-zh.png"><img src="images/ui/device-info-zh.png" width="100%" alt="设备信息终端"></a><br><sub><b>设备信息终端</b> · 耗电、发电与待机状态</sub></td>
  </tr>
</table>

## BetterQuesting 任务线

<p align="center">
  <img src="images/BetterQuest.png" width="560" alt="简易无线网络 28 题任务线">
</p>

内置中英双语 **简易无线网络** 任务线，共 **28 题**，覆盖无线供电、C 键轮盘、监测终端、信息屏、工厂模式、仪表盘预设分享、监测档案、矩阵编组输入/镜像与 ME 量子网络安全。任务线自动加载，更新 JAR 时保留已有进度。

## 命令速查

### 管理员命令（OP 4，`safety` 也支持控制台）

| 命令 | 说明 |
| --- | --- |
| `/gtswn global_energy_trans <fromUUID> <toUUID>` | 一次性迁移源无线网络的全部 EU（换号等 UUID 变更时使用） |
| `/gtswn global_energy_join <memberUUID> <leaderUUID>` | 将成员无线 EU 网络永久并入队长网络 |
| `/gtswn cleanup_info_data <all\|player>` | 清理过期信息屏历史，或指定在线玩家的全部历史 |
| `/gtswn safety <off\|on>` | 全局临时放开/恢复量子安全（保留单网策略） |

### 客户端命令（无需 OP，保存至 `config/gtswn/gtswn_network.cfg`）

| 命令 | 说明与默认范围 |
| --- | --- |
| `/gtswn HudXOffset [值]` / `HudYOffset [值]` | HUD 水平/垂直偏移（整数 `±500`，Y 正向上） |
| `/gtswn HudScale [值]` | HUD 缩放（`0.2–5.0`） |
| `/gtswn hud <charge\|eu\|instant\|average> <on\|off>` | 开关充电 / 电量 / 瞬时 / 平均显示行 |
| `/gtswn <tap\|quantum> <on\|off>` | 独立开关链路/量子粒子特效 |
| `/gtswn <tap\|quantum> density <0-200>` | 粒子密度百分比（默认 `100`，`0` 停发） |
| `/gtswn <tap\|quantum> size <10-400>` | 粒子大小百分比（默认 `100`） |
| `/gtswn <tap\|quantum> distance <1-256>` | 渲染/发射距离格数（默认 `64`） |
| `/gtswn tap material <old\|oldplus\|low\|medium\|high>` | 链路覆盖面材质（默认 `high` 64×64 立体蜂窝） |
| `/gtswn tap voltage <on\|off>` / `ratio <25\|50\|75\|100>` | 电压配色开关（默认开）与比例（默认 `75%`） |
| `/monitorprofile ui`（别名 `/gtswnprofile`） | 打开玩家监测档案界面（无需 OP），支持导入、恢复与共享 |

## 下载与依赖

当前源码版本：**v2.2.11** · [最新发布版](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest) · [中文 Wiki](https://miaokatze.com/guide/gtswn)

| 项目 | 要求 |
| --- | --- |
| **目标整包** | GTNH **2.9.0–2.9.3**（主测 **2.9.3**） |
| **游戏与加载器** | Minecraft **1.7.10** · Forge **10.13.4.1614** |
| **安装位置** | **客户端与服务端均需安装** |
| **必需前置** | [MIAOKATZE Core](https://github.com/MIAOKATZE/MIAOKATZE-Core) **1.0.9**（最低），以及 GregTech、Applied Energistics 2 |
| **可选联动** | Ender IO、Baubles、NEI、WAILA、BetterQuesting、MatterManipulator |

> 安装时请使用普通运行包 `gtswn-v2.2.11.jar` 与 `miaokatzecore-v1.0.9.jar`（切勿放入 `-dev.jar` 或 `-sources.jar`）。

## 许可证与致谢

代码采用 [AGPLv3](LICENSE) 及[合理附加条款](AGPL-ADDITIONAL-TERMS.zh-CN.md)，指定独立素材采用 [CC BY-NC-ND 4.0](ASSET-LICENSE.zh-CN.md)。两项许可自 v2.1.23 起分别适用，既有有效授权不受影响。[署名、第三方例外与合规声明](NOTICE.zh-CN.md) · [素材范围](LICENSES/asset-scope.json)

感谢 GTNH、Applied Energistics 2 和 Ender IO 的开发者，以及提供实机截图的玩家。
