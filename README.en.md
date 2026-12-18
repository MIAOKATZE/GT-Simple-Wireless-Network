[简体中文](./README.md) · English

<p align="center">
  <a href="images/GTSWN.png"><img src="images/GTSWN.png" width="640" alt="GTSWN"></a>
</p>

<h1 align="center">GT-Simple-Wireless-Network</h1>
<p align="center"><strong><em>Wireless EU grids, ME quantum networking, matrix grouped inputs &amp; factory monitoring for GTNH</em></strong></p>

<p align="center">
  <a href="LICENSE"><img alt="Code license AGPL-3.0" src="https://img.shields.io/badge/License-AGPL--3.0-blue.svg"></a>
  <img alt="Minecraft 1.7.10" src="https://img.shields.io/badge/Minecraft-1.7.10-blue.svg">
  <img alt="Forge 10.13.4.1614" src="https://img.shields.io/badge/Forge-10.13.4.1614-blue.svg">
  <a href="https://github.com/GTNewHorizons/GT-New-Horizons-Modpack"><img alt="GTNH 2.9.0–2.9.3" src="https://img.shields.io/badge/GTNH-2.9.0--2.9.3-orange.svg"></a>
  <img alt="GTSWN latest release" src="https://img.shields.io/github/v/release/MIAOKATZE/GT-Simple-Wireless-Network?label=GTSWN&amp;color=green">
</p>

<p align="center">
  <a href="https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest">Download Latest</a> ·
  <a href="https://miaokatze.com/guide/gtswn">Wiki (ZH)</a> ·
  <a href="https://miaokatze.com/entry/gtswn-doc-4338ee65807b">Wireless Link</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-factory">Factory Mode</a> ·
  <a href="https://miaokatze.com/entry/gtswn-preview-dashboard">Dashboard</a>
</p>

## Basic Information

**GT-Simple-Wireless-Network (GTSWN)** adds cross-dimension wireless EU grids, ME quantum networking, matrix grouped inputs, portable monitoring terminals, aerial Factory Mode heatmaps, and custom dashboards to GTNH. For guides and commands, see the [Wiki](https://miaokatze.com/guide/gtswn).

| Item | Details |
| --- | --- |
| **Current Version** | `v2.2.11` ([Latest Release](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest)) |
| **Target Modpack** | GTNH **2.9.0–2.9.3** (tested on **2.9.3**) |
| **Game &amp; Loader** | Minecraft **1.7.10** · Forge **10.13.4.1614** |
| **Installation** | **Both client and server** (use standard runtime JARs; never `-dev` / `-sources`) |
| **Required Mods** | [MIAOKATZE Core](https://github.com/MIAOKATZE/MIAOKATZE-Core) **1.0.9** (min), GregTech, Applied Energistics 2 |
| **Optional** | Ender IO, Baubles, NEI, WAILA, BetterQuesting (built-in 28-quest bilingual line), MatterManipulator |

## Wireless Network Link &amp; Grid Visualization

**Gold energy nodes** pull EU from the wireless grid into machines; **purple dynamo nodes** upload EU from generators back into the grid across any distance or dimension. Honeycomb cores shift color with GT voltage tier and support config copying and MatterManipulator.

<p align="center">
  <a href="images/Wireless_Link_Nodes_Showcase.png"><img src="images/Wireless_Link_Nodes_Showcase.png" width="760" alt="Gold energy and purple dynamo nodes"></a><br>
  <em>Gold energy nodes and purple dynamo nodes flanked by Wireless Network Link Terminals</em>
</p>

<p align="center">
  <a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" width="760" alt="Voltage tier colors"></a><br>
  <em>Two rows of tiered link nodes · honeycomb cores match GT voltage colors</em>
</p>

<p align="center">
  <a href="images/ui/energy-cover-en.png"><img src="images/ui/energy-cover-en.png" width="560" alt="Energy node cover UI"></a><br>
  <em>Energy link node panel · live voltage, buffer capacity &amp; stored EU</em>
</p>

### Grid Visualization

Visualize **energy distribution** and **live power flow** across your wireless grid to inspect node connections, heavy draws, and generation sources.

<p align="center">
  <a href="images/Wireless_Tap_Grid_Energy.png"><img src="images/Wireless_Tap_Grid_Energy.png" width="760" alt="Grid visualization: Energy"></a><br>
  <em>Grid Visualization (Energy) · node connections &amp; storage</em>
</p>

<p align="center">
  <a href="images/Wireless_Tap_Grid_Power.png"><img src="images/Wireless_Tap_Grid_Power.png" width="760" alt="Grid visualization: Power"></a><br>
  <em>Grid Visualization (Power) · live input &amp; output flow</em>
</p>

### Wireless Dynamo Hatch &amp; Storage

- **Wireless Link Dynamo Hatch**: Dedicated hatch that uploads generator EU into the wireless grid.
- **Wireless Link Energy Cell / Dense Energy Cell**: Powers ME networks directly; the dense variant holds **8×** capacity.
- **Wireless Capacitor Bank / Vibrant Capacitor Bank**: Feeds Ender IO conduits directly from the wireless grid.

<p align="center">
  <a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" height="120" alt="Wireless Link Dynamo Hatch"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" height="120" alt="Wireless Link Energy Cell"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" height="120" alt="Dense Wireless Link Energy Cell"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" height="120" alt="Wireless Capacitor Bank"></a><br>
  <em>Wireless Dynamo Hatch · Energy Cell · Dense Energy Cell · Capacitor / Vibrant Bank</em>
</p>

## ME Quantum Network &amp; Matrix Grouped Inputs

### ME Network Quantum Node

Connect remote AE2 setups wirelessly to a single ME Controller with **16 network colors**, security controls, whole-network migration, and dedicated incorporation, teleport, and wireless link anchors.

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" width="760" alt="ME Network Quantum Node in world"></a><br>
  <em>ME Network Quantum Node · two groups of AE2 devices linked to separate colored networks</em>
</p>

<p align="center">
  <a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" height="96" alt="ME Network Quantum Node"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" height="72" alt="Quantum Incorporation Anchor"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" height="72" alt="Network Teleport Anchor"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" height="72" alt="Wireless Link Anchor"></a><br>
  <em>ME Quantum Node · Incorporation Anchor · Teleport Anchor · Wireless Link Anchor</em>
</p>

### Matrix Grouped Input Buses &amp; Mirrors (LuV / ZPM)

A group of **2–20 hatches consumes only 1 ME channel**. Assembly Lines receive inputs in exact pattern slot order even when identical materials occupy multiple slots. LuV adds item/fluid input buses; ZPM adds mirrors so same-dimension lines share patterns and live inventory.

<p align="center">
  <a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" height="120" alt="Matrix Grouped Item Input Bus"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" height="120" alt="Matrix Grouped Fluid Input Bus"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" height="120" alt="Matrix Grouped Item Mirror"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" height="120" alt="Matrix Grouped Fluid Mirror"></a><br>
  <em>Item Input Bus (LuV) · Fluid Input Bus (LuV) · Item Mirror (ZPM) · Fluid Mirror (ZPM)</em>
</p>

## Baubles Terminals &amp; Wheel

Adds **8 dedicated Baubles slots**: 1 each for the Monitor, Link, and Device Info terminals, plus 5 for individually colored and named ME Quantum Terminals, all accessible through a quick radial wheel.

<p align="center">
  <a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" height="68" alt="Portable Wireless Network Monitor"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" height="68" alt="Wireless Network Link Terminal"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" height="68" alt="Device Info Terminal"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" height="68" alt="ME Network Quantum Terminal"></a><br>
  <em>Monitor Terminal · Link Terminal · Device Info Terminal · ME Quantum Terminal</em>
</p>

<p align="center">
  <a href="images/Terminal_Baubles_Wheel_Showcase.png"><img src="images/Terminal_Baubles_Wheel_Showcase.png" width="760" alt="Baubles terminal slots and wheel"></a><br>
  <em>8 dedicated Baubles slots and the radial terminal wheel</em>
</p>

## Portable Monitor, Info Panels &amp; Device Terminal

- **Portable Wireless Network Monitor**: Live HUD readout of grid storage and net rate, plus remote viewing of up to **16** info panels.
- **Wireless Energy Monitor**: Emits redstone signals at configurable high/low energy thresholds.
- **Network Info &amp; Extender Panels**: Tileable display panels for wireless EU and AE stock trends.
- **Device Info Terminal**: Aggregates draw, generation, and idle status across multiple machines, with shareable player monitoring profiles.

<p align="center">
  <a href="images/ui/portable-history-en.png"><img src="images/ui/portable-history-en.png" width="720" alt="Portable monitor 5-minute history"></a><br>
  <em>Portable Wireless Network Monitor · 5-minute EU storage &amp; rate history</em>
</p>

<p align="center">
  <a href="images/ui/device-info-en.png"><img src="images/ui/device-info-en.png" width="720" alt="Device Info Terminal"></a><br>
  <em>Device Info Terminal · live draw, generation &amp; idle machine overview</em>
</p>

## Factory Mode &amp; Custom Dashboard

**Factory Mode** provides an aerial overview, free camera, and native energy heatmap across your entire factory floor without visiting machines one by one.

<p align="center">
  <a href="images/v2.0.25/factory-mode.png"><img src="images/v2.0.25/factory-mode.png" width="760" alt="Factory Mode"></a><br>
  <em>Factory Mode · machine status &amp; live energy heatmaps</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-overview.png"><img src="images/v2.0.25/factory-overview.png" width="760" alt="Factory Overview"></a><br>
  <em>Factory Overview · explore the full production layout</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-camera.png"><img src="images/v2.0.25/factory-camera.png" width="760" alt="Free Camera"></a><br>
  <em>Free Camera · pan, rotate &amp; zoom freely</em>
</p>

<p align="center">
  <a href="images/world/factory.png"><img src="images/world/factory.png" width="760" alt="24 LV steam turbines and 24 LV electric furnaces"></a><br>
  <em>In-world view · 24 LV steam turbines &amp; 24 LV electric furnaces</em>
</p>

<p align="center">
  <a href="images/world/thermal.png"><img src="images/world/thermal.png" width="760" alt="Native energy heatmap"></a><br>
  <em>Native Energy Heatmap · orange = power draw, green = generation</em>
</p>

The **Custom Dashboard** brings device metrics, grid curves, AE stock, and production targets into one customizable workspace with **Standard, Retro, Industrial, and Minimal** themes, a visual widget editor, and exportable/importable layout presets.

<p align="center">
  <a href="images/v2.0.25/dashboard.png"><img src="images/v2.0.25/dashboard.png" width="760" alt="Custom Dashboard"></a><br>
  <em>Custom Dashboard · unified monitoring workspace</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-themes.png"><img src="images/v2.0.25/dashboard-themes.png" width="760" alt="Four Themes"></a><br>
  <em>Four Themes · Standard · Retro · Industrial · Minimal</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-expandability.png"><img src="images/v2.0.25/dashboard-expandability.png" width="760" alt="Expandable Widgets"></a><br>
  <em>Expandable · combine multiple widgets &amp; live readings</em>
</p>

<p align="center">
  <a href="images/v2.0.25/widget-editor.png"><img src="images/v2.0.25/widget-editor.png" width="760" alt="Widget Editor"></a><br>
  <em>Widget Editor · customize style, content &amp; display</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-placement.png"><img src="images/v2.0.25/preset-placement.png" width="600" alt="Widget Library and Presets"></a><br>
  <em>Widget Library &amp; Presets · pick, place &amp; combine</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-sharing.png"><img src="images/v2.0.25/preset-sharing.png" width="720" alt="Preset Sharing"></a><br>
  <em>Preset Sharing · export &amp; import layouts</em>
</p>

<p align="center">
  <a href="images/ui/power-dashboard-en.png"><img src="images/ui/power-dashboard-en.png" width="760" alt="Power Dashboard"></a><br>
  <em>Power Dashboard · grid storage, net rate &amp; live machine load</em>
</p>

<p align="center">
  <a href="images/ui/production-dashboard-en.png"><img src="images/ui/production-dashboard-en.png" width="760" alt="Production Dashboard"></a><br>
  <em>Production Dashboard · machine status &amp; production targets</em>
</p>

## BetterQuesting Quests

Ships with a built-in bilingual **28-quest** line covering wireless power, the terminal wheel, monitoring, info panels, Factory Mode, dashboard presets, monitoring profiles, matrix grouped inputs/mirrors, and ME quantum security, preserving progress across updates.

<p align="center">
  <a href="images/BetterQuest.png"><img src="images/BetterQuest.png" width="600" alt="28-quest line"></a>
</p>

## License &amp; Credits

Code is licensed under [AGPLv3](LICENSE) with [reasonable additional terms](AGPL-ADDITIONAL-TERMS.md). Designated independent assets are licensed under [CC BY-NC-ND 4.0](ASSET-LICENSE.md). Applies from v2.1.23. See [NOTICE](NOTICE.md) and [asset-scope.json](LICENSES/asset-scope.json).

Thanks to the GTNH, Applied Energistics 2, and Ender IO developers, and to players who shared in-world screenshots.
