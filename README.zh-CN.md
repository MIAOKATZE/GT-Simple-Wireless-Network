[English](./README.md) · 简体中文　|　[AGPL-3.0](LICENSE) · [CC BY-NC-ND 4.0](LICENSE-CC-BY-NC-ND.txt)

<p align="center">
  <a href="images/GTSWN.png"><img src="images/GTSWN.png" width="640" alt="GT-Simple-Wireless-Network GTSWN"></a>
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
  <a href="#wireless">无线链路</a> ·
  <a href="#grid-teams">电网组队</a> ·
  <a href="#quantum">ME 量子与矩阵</a> ·
  <a href="#factory">工厂模式</a> ·
  <a href="#dashboard">仪表盘</a>
</p>

## 基本信息

| 项目 | 说明 |
| --- | --- |
| **源码版本** | [`v2.2.40`](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/tree/v2.2.40) |
| **目标整包** | GTNH **2.9.0–2.9.3**（主测 **2.9.3**） |
| **游戏与加载器** | Minecraft **1.7.10** · Forge **10.13.4.1614** |
| **运行环境** | 客户端与服务端 |
| **必需前置** | **[MIAOKATZE Core 1.0.60+](https://github.com/MIAOKATZE/MIAOKATZE-Core)**、GregTech、Applied Energistics 2 |
| **可选联动** | Ender IO、Baubles、NEI、WAILA、BetterQuesting（内置 **33 个双语任务节点**）、MatterManipulator |

从[发布页](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest)下载 GTSWN 和 Core 两个普通包，客户端与服务端都放入 `mods` 目录。已安装符合要求的新版 Core 时，保留一份即可。

> [!IMPORTANT]
> **旧存档升级提醒 · ME 网络量子节点**<br>
> 若存档中仍有 **v2.1.59 或更早版本** 留下的独立节点，直接升级可能导致节点消失。已完成转换或没有旧节点的存档可直接升级。
>
> 1. 备份整个存档。在原来的 GTNH 2.9.0–2.9.2 环境中，客户端和服务端都换用 [GTSWN v2.1.93](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/tag/v2.1.93) 和兼容的 Core（最低 v1.0.3）。
> 2. 逐一加载各维度中有旧节点的区块。**只有加载到的节点才会转成 AE2 线缆部件。** 检查绑定、侧面部件和伪装板，通电后测试存取。
> 3. 保存退出或正常关服，用 v2.1.93 重开复查。确认转换成功后再保存退出并升级。若节点已消失，请从升级前的备份开始，切勿用旧版打开已升级的存档。

---

<a id="wireless"></a>

## 无线网络链路与电网可视化

### 链路节点覆盖板

手持**无线网络链路终端**，对空按 **Shift + 右击** 切换模式。黄色从机器主人的电网取电，紫色把发电送回电网。右击机器的空面安装覆盖板。**再用终端右击这台机器的任意一面都会拆板。**

对空按 **Alt + 右击** 打开「链路信息」。在「特效」页左击「材质」切到下一款，右击切回上一款。

#### 蜂巢

默认样式。左侧**能源仓**从电网取电，金色粒子飞向仓面。右侧**动力仓**向电网送电，紫色粒子从仓面飞出。

<p align="center">
  <a href="images/covers/honeycomb.webp"><img src="images/covers/honeycomb.webp" width="640" alt="ZPM 能源仓和动力仓正面的蜂巢覆盖板"></a>
</p>

#### 六款动态材质

同样是左侧取电、右侧送电。六款材质每 **3 刻**换一帧，没有额外的粒子或辉光。

| 星环 | 电路 | 点阵 |
| :---: | :---: | :---: |
| [![星环 · 左能源仓，右动力仓](images/covers/orbit.webp)](images/covers/orbit.webp) | [![电路 · 左能源仓，右动力仓](images/covers/circuit.webp)](images/covers/circuit.webp) | [![点阵 · 左能源仓，右动力仓](images/covers/matrix.webp)](images/covers/matrix.webp) |
| **棱晶** | **脉冲线圈** | **闪电铭牌** |
| [![棱晶 · 左能源仓，右动力仓](images/covers/prism.webp)](images/covers/prism.webp) | [![脉冲线圈 · 左能源仓，右动力仓](images/covers/coil.webp)](images/covers/coil.webp) | [![闪电铭牌 · 左能源仓，右动力仓](images/covers/bolt.webp)](images/covers/bolt.webp) |

### 电压配色与节点面板

<p align="center">
  <a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" width="760" alt="电压配色与粒子"></a><br>
  <em>两排不同电压等级的链路节点 · 蜂窝中心随 GT 电压自动变色</em>
</p>

打开「电压配色」后，蜂巢中心会随机器的 GT 电压等级变色。[能源节点与动力节点](images/Wireless_Link_Nodes_Showcase.png)可跨维度传输 EU。用物质操纵器（MM）更换能源仓或用 GT 覆盖板工具粘贴设置时，能源覆盖板按目标电压供电，保留复制过来的电流设置。

<p align="center">
  <a href="images/ui/energy-cover-zh.png"><img src="images/ui/energy-cover-zh.png" width="520" alt="能源节点界面"></a><br>
  <em>链路节点（能源）旧版面板 · 图中的输入开关现已改为四档传输按钮</em>
</p>

空手 **Shift + 右击** 覆盖板打开面板，调整电流或查看电压、缓存和下次电网交互倒计时。

左击「物品 / 流体传输」旁的按钮，或用螺丝刀右击能源或动力覆盖板，依次切换**禁止传输、仅输入、仅输出、双向传输**。物品和流体共用一个设置，机器本身也须允许从该面传输。

新装覆盖板默认双向传输。旧覆盖板保留原来的输入设置，输出关闭。升级后若要让管道继续从该面取货，请选「仅输出」或「双向传输」。

<a id="grid-teams"></a>

### 电网组队

默认按 `]` 或输入 `/gtswn team` 打开成员列表。组队后，成员共用 GTNH 原生无线网络中的电力、算力和数据。

<p align="center">
  <a href="images/ui/grid-team-members-zh.png"><img src="images/ui/grid-team-members-zh.png" width="840" alt="电网组队成员列表"></a>
</p>

<p align="center">
  <a href="images/ui/grid-team-emblem-zh.png"><img src="images/ui/grid-team-emblem-zh.png" width="840" alt="绘制队标与预设"></a>
</p>

### 电网可视化

<p align="center">
  <a href="images/Wireless_Tap_Grid_Energy.png"><img src="images/Wireless_Tap_Grid_Energy.png" height="400" alt="电网可视化：能源"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/Wireless_Tap_Grid_Power.png"><img src="images/Wireless_Tap_Grid_Power.png" height="400" alt="电网可视化：功率"></a><br>
  <em>左：电网可视化（能源）· 节点连接与储能分布 &nbsp;|&nbsp; 右：电网可视化（功率）· 实时输入与输出流向</em>
</p>

直接透视无线电网的**能源分布**与**实时功率流向**，清晰呈现各节点连接与供耗电状态。

### 无线链路动力仓与储能设备

<p align="center">
  <a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" height="120" alt="无线链路动力仓"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" height="120" alt="无线链路能量元件"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" height="120" alt="无线链路致密能量元件"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" height="120" alt="无线链路电容库"></a><br>
  <em>无线链路动力仓 · 能量元件 · 致密能量元件 · 无线电容库 / 谐振电容库</em>
</p>

- **无线链路动力仓**：独立仓室，专用于将发电 EU 上传至无线电网。
- **无线链路能量元件 / 致密能量元件**：直接为 ME 网络供电，致密版容量为普通版的 **8 倍**。
- **无线链路电容库 / 谐振电容库**：接入 Ender IO 线缆，沿线缆为周边设备供电。

### 无线驻波补偿阵列

右击控制器打开全屏终端，调配流体、搭配金属箔、为芯片布线。阵列无需供电，每批材料可为同一无线网络内的设备降低损耗，持续 600 秒。

<p align="center">
  <a href="images/resonance/array.webp"><img src="images/resonance/array.webp" width="480" alt="无线驻波补偿阵列"></a><br>
  <em>普通损耗和次级损耗的减免均达到 100% 时，64 枚晶体在阵列上方旋转，连成莫比乌斯环。</em>
</p>

| 函数拟合 · 流体 | 相位控制 · 金属箔 | 网络控制 · 芯片 |
| :---: | :---: | :---: |
| [![函数拟合 · 流体](images/resonance/fluid.png)](images/resonance/fluid.png) | [![相位控制 · 金属箔](images/resonance/phase.png)](images/resonance/phase.png) | [![网络控制 · 芯片](images/resonance/network.png)](images/resonance/network.png) |

---

<a id="quantum"></a>

## ME 量子网络与矩阵编组

### ME 网络量子节点

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" width="620" alt="ME 网络量子节点实景"></a><br>
  <em>ME 网络量子节点 · 两组接入不同配色量子网络的 AE2 设备</em>
</p>

<p align="center">
  <a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" height="96" alt="ME 网络量子节点"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" height="72" alt="量子并入锚点"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" height="72" alt="网络传送锚点"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" height="72" alt="无线链路锚点"></a><br>
  <em>ME 网络量子节点 · 量子并入锚点 · 网络传送锚点 · 无线链路锚点</em>
</p>

让远端 AE2 设备无线并入同一个 ME 控制器，提供 **16 种网络配色**、网络权限安全与整组搬迁能力，并配套量子并入、网络传送与无线链路三类锚点。

用物质操纵器（MM）剪切已并入的设备时，设备保留原网络和原拥有者，无需再花锚点。生存模式下复制时，每新增一台并入设备消耗 **1 个量子并入锚点**。缺锚点时机器仍会放置，补齐后对原位置再粘贴一次即可。目标已并入时保留原绑定，不重复扣费。

### 矩阵编组输入与镜像（LuV / ZPM）

<p align="center">
  <a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" height="180" alt="矩阵编组物品输入总线 (ME)"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" height="180" alt="矩阵编组流体输入总线 (ME)"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" height="180" alt="矩阵编组物品输入镜像 (ME)"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" height="180" alt="矩阵编组流体输入镜像 (ME)"></a><br>
  <em>矩阵编组物品输入总线 (LuV) · 矩阵编组流体输入总线 (LuV) · 矩阵编组物品输入镜像 (ZPM) · 矩阵编组流体输入镜像 (ZPM)</em>
</p>

- **矩阵编组物品输入总线 (ME)（LuV）** / **矩阵编组流体输入总线 (ME)（LuV）**：专为装配线设计的顺序发料仓室，每组最多 16 个物品仓 + 4 个流体仓，全组共享 **360 格 ME 加工样板槽** 且 **仅占用 1 个 ME 频道**，严格按样板槽位顺序收料，相邻同种材料也不会错位。
- **矩阵编组物品输入镜像 (ME)（ZPM）** / **矩阵编组流体输入镜像 (ME)（ZPM）**：同维度装配线镜像仓室，无需接入 ME 网络即可直接共享源编组的加工样板与真实库存，支持多条装配线并行共用一套编组。

<p align="center">
  <a href="images/matrix-assembly-lines-v2.1.11.png"><img src="images/matrix-assembly-lines-v2.1.11.png" width="740" alt="矩阵编组仓室装配线实景展示"></a><br>
  <em>矩阵编组输入仓与镜像仓在装配线集群中的实际部署效果</em>
</p>

用物质操纵器（MM）搬迁时，保持仓室的相对位置不变，整组平移。仓内还有余料时，请把 ME 线接回原来那只仓，以保持投料顺序。

---

## 饰品终端与轮盘

<p align="center">
  <a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" height="68" alt="便携式无线网络监测终端"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" height="68" alt="无线网络链路终端（能源）"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" height="68" alt="设备信息终端"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" height="68" alt="ME 网络量子终端"></a><br>
  <em>便携监测终端 · 无线网络链路终端 · 设备信息终端 · ME 网络量子终端</em>
</p>

<p align="center">
  <a href="images/Terminal_Baubles_Wheel_Showcase.png"><img src="images/Terminal_Baubles_Wheel_Showcase.png" width="480" alt="Baubles 饰品槽与终端轮盘"></a><br>
  <em>8 格专属 Baubles 饰品槽与快捷终端轮盘</em>
</p>

**8 格专属 Baubles 饰品槽**中，监测终端、链路终端、设备信息终端各占 1 格，余下 5 格可佩戴不同配色与命名的 ME 量子终端。默认用 **C** 键操作轮盘。屏幕顶部优先显示手中工具的按键，电网组队和工厂模式的入门提示会暂时让位。

---

## 便携监测、信息屏与设备终端

<p align="center">
  <a href="images/ui/portable-history-zh.png"><img src="images/ui/portable-history-zh.png" width="680" alt="便携监测终端五分钟 EU 曲线"></a><br>
  <em>便携式无线网络监测终端 · 5 分钟 EU 储量与充电速率曲线</em>
</p>

- **便携式无线网络监测终端**：在 HUD 实时显示电网储量与净变化速率，并可随身浏览最多 **16 块**网络信息屏。
- **无线能量监视器**可按储量（EU）或变化速率（EU/t）设置红石报警，自动启停发电。
- **网络信息屏 / 拓展屏**：可拼接展示无线 EU 储量曲线与 AE 库存走势。

<p align="center">
  <a href="images/ui/device-info-zh.png"><img src="images/ui/device-info-zh.png" width="680" alt="设备信息终端"></a><br>
  <em>设备信息终端 · 耗电、发电与待机设备状态一览</em>
</p>

- **设备信息终端**：集中汇总多台机器的耗电、发电与待机运行状态，并支持玩家监测档案保存与多人共享。

---

<a id="factory"></a>

## 工厂模式与自定义仪表盘

### 工厂模式：全景俯瞰、自由视角与能源热图

默认按 **F12** 进入或退出工厂模式，按 **X** 手动透视，按 **F10** 打开仪表盘编辑页。

点击工厂模式**右上角的齿轮**，在「操作」里可以开关「自动移开山体」。当山体或大片顶板挡住玩家和周围区域时，默认会在整个画面中按高度移开上方的方块。小屋的屋顶保持原样。开启手动透视时暂停自动避挡，关闭后恢复原来的偏好。

<p align="center">
  <a href="images/v2.0.25/factory-mode.png"><img src="images/v2.0.25/factory-mode.png" width="760" alt="工厂模式全景"></a><br>
  <em>工厂模式 · 全局俯瞰产线并即时查看每台设备的运行状态与实时功率</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-overview.png"><img src="images/v2.0.25/factory-overview.png" width="760" alt="工厂总览"></a><br>
  <em>工厂总览 · 汇总整片厂区内的在线机器、耗电排行与发电分布</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-camera.png"><img src="images/v2.0.25/factory-camera.png" width="760" alt="自由移动视角"></a><br>
  <em>自由视角 · 脱离角色位置自由巡视、定位异常设备</em>
</p>

<p align="center">
  <a href="images/world/factory.png"><img src="images/world/factory.png" width="760" alt="工厂模式世界实景"></a><br>
  <em>世界实景 · 设备状态标记直接叠加在真实厂房中</em>
</p>

<p align="center">
  <a href="images/world/thermal.png"><img src="images/world/thermal.png" width="760" alt="热图模式"></a><br>
  <em>热图模式 · 用颜色深浅一眼看出高耗电区与发电集中区</em>
</p>

**工厂模式**提供整片厂区的全景俯瞰、自由视角与实时能源热图，无需逐台靠近机器即可总览耗电、发电、停机与运行异常。

<a id="dashboard"></a>

### 自定义仪表盘与预设分享

<p align="center">
  <a href="images/v2.0.25/dashboard.png"><img src="images/v2.0.25/dashboard.png" width="760" alt="自定义仪表盘"></a><br>
  <em>自定义仪表盘 · 自由组合电网、产能、设备状态与库存组件</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-themes.png"><img src="images/v2.0.25/dashboard-themes.png" width="760" alt="四种外观主题"></a><br>
  <em>四种外观主题 · 标准、复古、工业、简约自由切换</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-expandability.png"><img src="images/v2.0.25/dashboard-expandability.png" width="720" alt="自由扩展布局"></a><br>
  <em>自由扩展 · 支持大屏多组件混排与实时读数刷新</em>
</p>

<p align="center">
  <a href="images/v2.0.25/widget-editor.png"><img src="images/v2.0.25/widget-editor.png" width="760" alt="组件编辑器"></a><br>
  <em>组件编辑器 · 自定义数据来源、样式与显示精度</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-placement.png"><img src="images/v2.0.25/preset-placement.png" width="480" alt="组件库与预设摆放"></a><br>
  <em>组件库与预设 · 拖拽式摆放，快速搭建个人监控台</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-sharing.png"><img src="images/v2.0.25/preset-sharing.png" width="680" alt="预设导入与分享"></a><br>
  <em>预设分享 · 一键导出/导入布局代码分享给队友</em>
</p>

<p align="center">
  <a href="images/ui/power-dashboard-zh.png"><img src="images/ui/power-dashboard-zh.png" width="760" alt="电力仪表盘"></a><br>
  <em>内置电力仪表盘 · 电网走势、总储能与设备功率监控</em>
</p>

<p align="center">
  <a href="images/ui/production-dashboard-zh.png"><img src="images/ui/production-dashboard-zh.png" width="760" alt="生产仪表盘"></a><br>
  <em>内置生产仪表盘 · 产线运行总览与生产目标进度</em>
</p>

**自定义仪表盘**内置四套主题、组件编辑器、自由布局画布及电力/生产开箱即用模板，并支持将整套布局导出为代码分享给队友。

### 网络仪表盘

<p align="center">
  <a href="images/renders/network-dashboard.webp"><img src="images/renders/network-dashboard.webp" width="18%" alt="网络仪表盘"></a>
</p>

网络仪表盘可拼成最大 **64 × 64 格**的墙屏、地屏或天花板屏，显示整套仪表盘或单个组件。支持离线刷新与[只读网页分享](DASHBOARD.md)。拿到完整链接的人都能看见整页内容，分享前请检查卡片中的坐标和名称。

---

## BetterQuesting 任务线

<p align="center">
  <a href="images/quests/main-zh.webp"><img src="images/quests/main-zh.webp" width="900" alt="简易无线网络 · 从无线网络链路终端展开的 33 项任务及其前置关系"></a><br>
  <em>简易无线网络 · 33 项任务，其中 31 项计入章节完成度</em>
</p>

任务线涵盖发电机并网、无线驻波补偿阵列、无线储能、ME 量子网络、矩阵编组输入、工厂模式和墙面仪表盘。

---

## 开发测试

维护者按 `MiaoTestLab/README.md` 使用独立私有套件和普通 Jar。Linux 会话中测试脚本支持热重载，重新提交无需重启客户端或服务器。按需取帧，独立复验从干净初态开始。

## 许可证与致谢

代码采用 [AGPL-3.0](LICENSE) 及[附加条款](AGPL-ADDITIONAL-TERMS.zh-CN.md)，指定独立素材采用 [CC BY-NC-ND 4.0](LICENSE-CC-BY-NC-ND.txt)。详见[素材范围](legal/asset-scope.json)、[素材许可说明](legal/asset-notice.zh-CN.md)和[署名与例外](NOTICE.zh-CN.md)。

感谢 GTNH 开发团队、Applied Energistics 2 与 Ender IO 社区，以及所有反馈和参与测试的玩家。
