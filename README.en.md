[简体中文](./README.md) · English

<p align="center">
  <a href="images/GTSWN.png"><img src="images/GTSWN.png" width="640" alt="GTSWN"></a>
</p>

<h1 align="center">GT-Simple-Wireless-Network</h1>
<p align="center"><strong><em>Wireless power, ME quantum networking, matrix grouped inputs &amp; factory monitoring for GTNH</em></strong></p>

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

## Overview

**GT-Simple-Wireless-Network (GTSWN)** adds wireless EU transmission, ME quantum networking, matrix grouped inputs, and factory-scale monitoring to GTNH 2.9.0–2.9.3. Move power, link AE2 networks across dimensions, and audit entire production floors without laying miles of cable.

| Module | What It Does | Typical Use |
| --- | --- | --- |
| **Wireless Link &amp; Storage** | Energy/dynamo link node covers, wireless link dynamo hatch, ME energy cells (normal/dense), Ender IO wireless capacitor banks | From LV onward, transfer EU across distance &amp; dimensions |
| **ME Quantum Network** | ME Network Quantum Node, 16 network colors, incorporation/teleport/link anchors, permissions &amp; migration | Wirelessly link remote AE2 setups to one controller |
| **Matrix Grouped Input** | Item/fluid input buses (LuV) and mirrors (ZPM); 2–20 hatches share 1 ME channel | Slot-ordered delivery for Assembly Lines |
| **Monitoring &amp; Info Panels** | Portable Wireless Network Monitor, Device Info Terminal, Wireless Energy Monitor (redstone), wall info panels | Live HUD trends and redstone watermarks |
| **Factory Mode &amp; Dashboard** | Aerial overview, free camera, energy heatmaps, custom dashboards (4 themes + preset sharing) | Audit power usage, generation &amp; production targets |
| **Baubles Wheel &amp; Quests** | 8 dedicated Baubles slots (3 terminals + 5 quantum terminals), built-in 28-quest bilingual BQ line | Press `C` to switch terminals &amp; networks |

## Factory Mode &amp; Custom Dashboard

**Factory Mode** and the **Custom Dashboard** are the centerpiece of GTSWN: inspect machine status and live energy heatmaps from above, then build a reusable monitoring workspace.

<table>
  <tr>
    <td align="center" width="33%"><a href="images/v2.0.25/factory-mode.png"><img src="images/v2.0.25/factory-mode.png" width="100%" alt="Factory Mode: status and energy heatmap"></a><br><sub><b>Factory Mode</b><br>Machine status &amp; live energy heatmaps</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/factory-overview.png"><img src="images/v2.0.25/factory-overview.png" width="100%" alt="Factory Overview"></a><br><sub><b>Factory Overview</b><br>Explore your entire production floor</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/factory-camera.png"><img src="images/v2.0.25/factory-camera.png" width="100%" alt="Free Camera"></a><br><sub><b>Free Camera</b><br>Pan, rotate &amp; zoom around the factory</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%"><a href="images/world/factory.png"><img src="images/world/factory.png" width="100%" alt="24 LV steam turbines and 24 LV electric furnaces"></a><br><sub><b>Aerial View</b> · 24 LV steam turbines &amp; 24 LV electric furnaces</sub></td>
    <td align="center" width="50%"><a href="images/world/thermal.png"><img src="images/world/thermal.png" width="100%" alt="Native energy heatmap"></a><br><sub><b>Energy Heatmap</b> · Orange = draw, green = generation</sub></td>
  </tr>
</table>

The **Custom Dashboard** combines device readings, network curves, AE inventory, and production goals across **Standard / Retro / Industrial / Minimal** themes, with exportable/importable layout presets.

<table>
  <tr>
    <td align="center" width="33%"><a href="images/v2.0.25/dashboard.png"><img src="images/v2.0.25/dashboard.png" width="100%" alt="Custom Dashboard"></a><br><sub><b>Custom Dashboard</b><br>All key readings in one workspace</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/dashboard-themes.png"><img src="images/v2.0.25/dashboard-themes.png" width="100%" alt="Four Themes"></a><br><sub><b>Four Themes</b><br>Standard · Retro · Industrial · Minimal</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/dashboard-expandability.png"><img src="images/v2.0.25/dashboard-expandability.png" width="100%" alt="Expandable Widgets"></a><br><sub><b>Expandable</b><br>Combine multiple widgets &amp; readings</sub></td>
  </tr>
  <tr>
    <td align="center" width="33%"><a href="images/v2.0.25/widget-editor.png"><img src="images/v2.0.25/widget-editor.png" width="100%" alt="Widget Editor"></a><br><sub><b>Widget Editor</b><br>Customize style, content &amp; display</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/preset-placement.png"><img src="images/v2.0.25/preset-placement.png" width="100%" alt="Widget Library and Presets"></a><br><sub><b>Widget Library</b><br>Pick, place &amp; combine layouts</sub></td>
    <td align="center" width="33%"><a href="images/v2.0.25/preset-sharing.png"><img src="images/v2.0.25/preset-sharing.png" width="100%" alt="Preset Sharing"></a><br><sub><b>Preset Sharing</b><br>Export &amp; import dashboard layouts</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%"><a href="images/ui/power-dashboard-zh.png"><img src="images/ui/power-dashboard-zh.png" width="100%" alt="Power Dashboard"></a><br><sub><b>Power Dashboard</b> · Grid history, storage &amp; machine load</sub></td>
    <td align="center" width="50%"><a href="images/ui/production-dashboard-zh.png"><img src="images/ui/production-dashboard-zh.png" width="100%" alt="Production Dashboard"></a><br><sub><b>Production Dashboard</b> · Machine overview &amp; targets</sub></td>
  </tr>
</table>

## Baubles Terminals &amp; Wheel

GTSWN adds **8 dedicated Baubles slots**: 1 each for the Monitor, Link, and Device Info terminals, plus 5 for color-coded ME Quantum Terminals. Press **`C`** to open the radial wheel and switch instantly.

<table>
  <tr>
    <td align="center" width="25%"><a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" width="72" alt="Portable Wireless Network Monitor"></a><br><sub><b>Monitor Terminal</b><br>HUD &amp; up to 16 panels</sub></td>
    <td align="center" width="25%"><a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" width="72" alt="Wireless Network Link Terminal"></a><br><sub><b>Link Terminal</b><br>Place &amp; configure nodes</sub></td>
    <td align="center" width="25%"><a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" width="72" alt="Device Info Terminal"></a><br><sub><b>Device Info Terminal</b><br>Inspect machine load</sub></td>
    <td align="center" width="25%"><a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" width="72" alt="ME Network Quantum Terminal"></a><br><sub><b>ME Quantum Terminal</b><br>Bind up to 5 networks</sub></td>
  </tr>
</table>

<p align="center">
  <a href="images/Terminal_Baubles_Wheel_Showcase.png"><img src="images/Terminal_Baubles_Wheel_Showcase.png" width="760" alt="Baubles terminal slots and C wheel showcase"></a><br>
  <sub><em>8 dedicated Baubles slots and the C-key terminal wheel</em></sub>
</p>

## Wireless Network Link &amp; Grid Visualization

**Gold energy nodes** pull EU from the wireless grid into machines; **purple dynamo nodes** push EU from generators back into the grid across any distance or dimension. Honeycomb cores shift color with GT voltage tier and support **MatterManipulator** and config copying.

<table>
  <tr>
    <td align="center" width="50%"><a href="images/Wireless_Link_Nodes_Showcase.png"><img src="images/Wireless_Link_Nodes_Showcase.png" width="100%" alt="Gold energy and purple dynamo nodes"></a><br><sub><b>Energy &amp; Dynamo Nodes</b> · Flanked by Link Terminals</sub></td>
    <td align="center" width="50%"><a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" width="100%" alt="Voltage tier colors"></a><br><sub><b>Voltage Colors</b> · Honeycomb cores match GT tier</sub></td>
  </tr>
</table>

### Grid Visualization

Inspect **energy distribution** and **power flow** across your wireless grid directly with the Link Terminal to pinpoint heavy loads and generators.

<table>
  <tr>
    <td align="center" width="50%"><a href="images/Wireless_Tap_Grid_Energy.png"><img src="images/Wireless_Tap_Grid_Energy.png" width="100%" alt="Grid Visualization: Energy"></a><br><sub><b>Grid Visualization (Energy)</b> · Node links &amp; storage</sub></td>
    <td align="center" width="50%"><a href="images/Wireless_Tap_Grid_Power.png"><img src="images/Wireless_Tap_Grid_Power.png" width="100%" alt="Grid Visualization: Power"></a><br><sub><b>Grid Visualization (Power)</b> · Live flow direction</sub></td>
  </tr>
</table>

### Dynamo Hatch &amp; Storage

<table>
  <tr>
    <td align="center" width="25%"><a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" width="110" alt="Wireless Link Dynamo Hatch"></a><br><sub><b>Wireless Dynamo Hatch</b><br>Uploads EU only</sub></td>
    <td align="center" width="25%"><a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" width="110" alt="Wireless Link Energy Cell"></a><br><sub><b>Energy Cell</b><br>Powers ME networks</sub></td>
    <td align="center" width="25%"><a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" width="110" alt="Dense Wireless Link Energy Cell"></a><br><sub><b>Dense Energy Cell</b><br>8× base capacity</sub></td>
    <td align="center" width="25%"><a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" width="110" alt="Wireless Capacitor Bank"></a><br><sub><b>Capacitor / Vibrant Bank</b><br>Powers Ender IO conduits</sub></td>
  </tr>
</table>

<p align="center">
  <a href="images/ui/energy-cover-zh.png"><img src="images/ui/energy-cover-zh.png" width="680" alt="Energy node UI"></a><br>
  <sub><em>Energy node cover UI showing voltage tier, buffer capacity &amp; stored EU</em></sub>
</p>

## ME Quantum Network &amp; Matrix Grouped Inputs

**ME Network Quantum Nodes** link remote AE2 devices back to a single ME Controller with **16 network colors**, security controls, and whole-network migration.

<table>
  <tr>
    <td align="center" width="25%"><a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" width="110" alt="ME Network Quantum Node"></a><br><sub><b>ME Quantum Node</b><br>Remote AE2 uplink</sub></td>
    <td align="center" width="25%"><a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" width="72" alt="Quantum Incorporation Anchor"></a><br><sub><b>Incorporation Anchor</b><br>Join existing networks</sub></td>
    <td align="center" width="25%"><a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" width="72" alt="Network Teleport Anchor"></a><br><sub><b>Teleport Anchor</b><br>Cross-network binding</sub></td>
    <td align="center" width="25%"><a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" width="72" alt="Wireless Link Anchor"></a><br><sub><b>Wireless Link Anchor</b><br>Upgrade &amp; recipe part</sub></td>
  </tr>
</table>

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" width="760" alt="ME Network Quantum Node in world"></a><br>
  <sub><em>Two groups of AE2 devices linked to separate colored quantum networks</em></sub>
</p>

### Matrix Grouped Input Buses &amp; Mirrors (LuV / ZPM)

A group of **2–20 hatches uses only 1 ME channel**. Assembly Lines receive items strictly in pattern slot order, even when two slots contain the same wire. LuV adds item/fluid input buses; ZPM adds mirrors so same-dimension lines share patterns and real inventory.

<table>
  <tr>
    <td align="center" width="25%"><a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" width="110" alt="Matrix Grouped Item Input Bus"></a><br><sub><b>Item Input Bus (ME)</b><br>LuV · Slot-ordered</sub></td>
    <td align="center" width="25%"><a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" width="110" alt="Matrix Grouped Fluid Input Bus"></a><br><sub><b>Fluid Input Bus (ME)</b><br>LuV · Slot-ordered</sub></td>
    <td align="center" width="25%"><a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" width="110" alt="Matrix Grouped Item Mirror"></a><br><sub><b>Item Mirror (ME)</b><br>ZPM · Shared inventory</sub></td>
    <td align="center" width="25%"><a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" width="110" alt="Matrix Grouped Fluid Mirror"></a><br><sub><b>Fluid Mirror (ME)</b><br>ZPM · Shared inventory</sub></td>
  </tr>
</table>

## Portable Monitor, Info Panels &amp; Device Terminal

- **Portable Wireless Network Monitor**: Shows stored EU and net rate on your HUD and opens up to **16** linked info panels remotely. Supports rechargeable batteries.
- **Wireless Energy Monitor**: Emits redstone signals based on configurable high/low energy watermarks.
- **Network Info &amp; Extender Panels**: Tile into wall displays showing wireless EU and AE stock trends.
- **Device Info Terminal**: Summarizes power draw, generation, and idle states across multiple machines.

<table>
  <tr>
    <td align="center" width="33%"><a href="images/ui/portable-history-zh.png"><img src="images/ui/portable-history-zh.png" width="100%" alt="Portable monitor history"></a><br><sub><b>Portable Monitor</b> · 5-minute EU &amp; rate chart</sub></td>
    <td align="center" width="33%"><a href="images/world/wall-zh.png"><img src="images/world/wall-zh.png" width="100%" alt="Network info panel wall"></a><br><sub><b>Info Panel Wall</b> · 9×5 storage &amp; rate view</sub></td>
    <td align="center" width="33%"><a href="images/ui/device-info-zh.png"><img src="images/ui/device-info-zh.png" width="100%" alt="Device info terminal"></a><br><sub><b>Device Info Terminal</b> · Draw, generation &amp; idle</sub></td>
  </tr>
</table>

## BetterQuesting Quests

<p align="center">
  <img src="images/BetterQuest.png" width="560" alt="GT Simple Wireless Network 28-quest line">
</p>

Ships with a built-in bilingual **28-quest** line covering wireless power, the C wheel, monitoring terminals, info panels, Factory Mode, dashboard presets, monitoring profiles, matrix grouped inputs/mirrors, and ME quantum security. Loads automatically and preserves progress across JAR updates.

## Commands

### Admin (OP 4; `safety` also works from console)

| Command | Capability |
| --- | --- |
| `/gtswn global_energy_trans <fromUUID> <toUUID>` | Transfer all EU once between UUID networks (account/UUID change) |
| `/gtswn global_energy_join <memberUUID> <leaderUUID>` | Permanently merge a member wireless EU network into a leader network |
| `/gtswn cleanup_info_data <all\|player>` | Clear expired panel history or all history for an online player |
| `/gtswn safety <off\|on>` | Globally bypass or restore quantum security while keeping per-network policy |

### Client (No OP; saved to `config/gtswn/gtswn_network.cfg`)

| Command | Function, Range &amp; Default |
| --- | --- |
| `/gtswn HudXOffset [val]` / `HudYOffset [val]` | HUD X/Y offset (`±500`, positive Y is up) |
| `/gtswn HudScale [val]` | HUD scale (`0.2–5.0`) |
| `/gtswn hud <charge\|eu\|instant\|average> <on\|off>` | Toggle individual HUD rows |
| `/gtswn <tap\|quantum> <on\|off>` | Independent particle toggles |
| `/gtswn <tap\|quantum> density <0-200>` | Particle density % (default `100`; `0` stops emission) |
| `/gtswn <tap\|quantum> size <10-400>` | Particle size % (default `100`) |
| `/gtswn <tap\|quantum> distance <1-256>` | Distance limit in blocks (default `64`) |
| `/gtswn tap material <old\|oldplus\|low\|medium\|high>` | Cover material (default `high`, 64×64 relief honeycomb) |
| `/gtswn tap voltage <on\|off>` / `ratio <25\|50\|75\|100>` | Voltage coloring toggle (on) and coverage (default `75%`) |
| `/monitorprofile ui` (alias `/gtswnprofile`) | Open player Monitoring Profile UI (no OP) |

## Download &amp; Requirements

Current source version: **v2.2.11** · [Latest Release](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest) · [Wiki (ZH)](https://miaokatze.com/guide/gtswn)

| Requirement | Version / Notes |
| --- | --- |
| **Target Pack** | GTNH **2.9.0–2.9.3** (tested on **2.9.3**) |
| **Game &amp; Loader** | Minecraft **1.7.10** · Forge **10.13.4.1614** |
| **Install On** | **Both client and server** |
| **Required Mods** | [MIAOKATZE Core](https://github.com/MIAOKATZE/MIAOKATZE-Core) **1.0.9** (min), GregTech, Applied Energistics 2 |
| **Optional** | Ender IO, Baubles, NEI, WAILA, BetterQuesting, MatterManipulator |

> Install the regular runtime JARs `gtswn-v2.2.11.jar` and `miaokatzecore-v1.0.9.jar` (never `-dev.jar` or `-sources.jar`).

## License &amp; Credits

Code is licensed under [AGPLv3](LICENSE) with [reasonable additional terms](AGPL-ADDITIONAL-TERMS.md). Designated independent assets are licensed under [CC BY-NC-ND 4.0](ASSET-LICENSE.md). Applies from v2.1.23. See [NOTICE](NOTICE.md) and [asset-scope.json](LICENSES/asset-scope.json).

Thanks to the GTNH, Applied Energistics 2, and Ender IO developers, and to players who shared in-world screenshots.
