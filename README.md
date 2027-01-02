English · [简体中文](./README.zh-CN.md)　|　[AGPL-3.0](LICENSE) · [CC BY-NC-ND 4.0](LICENSE-CC-BY-NC-ND.txt)

<p align="center">
  <a href="images/GTSWN.png"><img src="images/GTSWN.png" width="640" alt="GT-Simple-Wireless-Network GTSWN"></a>
</p>

<h1 align="center">GT-Simple-Wireless-Network</h1>
<p align="center"><strong><em>Wireless EU Grids, ME Quantum Networks, Matrix Grouping &amp; Factory Monitoring for GTNH</em></strong></p>

<p align="center">
  <img alt="Minecraft 1.7.10" src="https://img.shields.io/badge/Minecraft-1.7.10-blue.svg">
  <img alt="Forge 10.13.4.1614" src="https://img.shields.io/badge/Forge-10.13.4.1614-blue.svg">
  <a href="https://github.com/GTNewHorizons/GT-New-Horizons-Modpack"><img alt="GTNH 2.9.0–2.9.3" src="https://img.shields.io/badge/GTNH-2.9.0--2.9.3-orange.svg"></a>
  <img alt="GTSWN Latest Release" src="https://img.shields.io/github/v/release/MIAOKATZE/GT-Simple-Wireless-Network?label=GTSWN&amp;color=green">
</p>

<p align="center">
  <a href="https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest">Latest Release</a> ·
  <a href="https://miaokatze.com/en/guide/gtswn">Wiki</a> ·
  <a href="#wireless">Wireless Links</a> ·
  <a href="#grid-teams">Grid Teams</a> ·
  <a href="#quantum">ME Quantum &amp; Matrix</a> ·
  <a href="#factory">Factory Mode</a> ·
  <a href="#dashboard">Dashboards</a>
</p>

## Basic Information

| Item | Details |
| --- | --- |
| **Source version** | [`v2.2.40`](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/tree/v2.2.40) |
| **Target Modpack** | GTNH **2.9.0–2.9.3** (tested on **2.9.3**) |
| **Minecraft / Forge** | Minecraft **1.7.10** · Forge **10.13.4.1614** |
| **Environment** | Client and server |
| **Required Dependencies** | **[MIAOKATZE Core 1.0.60+](https://github.com/MIAOKATZE/MIAOKATZE-Core)**, GregTech, Applied Energistics 2 |
| **Optional Integrations** | Ender IO, Baubles, NEI, WAILA, BetterQuesting (**33 bilingual quest nodes**), MatterManipulator |

Download the regular GTSWN and Core JARs from the [release page](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/latest). Put both in the `mods` folder on the client and server. If you already have a newer compatible Core, keep that copy only.

> [!IMPORTANT]
> **Upgrading existing worlds · ME Network Quantum Nodes**<br>
> Upgrading directly can remove standalone nodes from **v2.1.59 or earlier**. Worlds without any remaining standalone nodes can upgrade directly.
>
> 1. Back up the entire world. In the original GTNH 2.9.0–2.9.2 installation, use [GTSWN v2.1.93](https://github.com/MIAOKATZE/GT-Simple-Wireless-Network/releases/tag/v2.1.93) and a compatible Core (v1.0.3 or newer) on both client and server.
> 2. Load every chunk containing old nodes in every dimension. **Only loaded nodes convert to AE2 cable parts.** Check bindings, side parts and facades. Power the network and test inserting and retrieving items.
> 3. Save and quit or stop the server normally. Reopen on v2.1.93 and verify the conversion, then save and close the world before upgrading. If nodes have already disappeared, start from a pre-upgrade backup. Never open an upgraded world in an older version.

---

<a id="wireless"></a>

## Wireless Network Links &amp; Grid Visualization

### Wireless Link Covers

Hold the **Wireless Network Link Terminal** and **Shift-right-click the air** to switch modes. Yellow draws power from the machine owner's grid. Purple sends generated EU back to it. Right-click a free face to install a cover. **Right-clicking any face of that machine again with the terminal removes the cover.**

**Alt-right-click the air** to open the link details. Under **Effects**, left-click **Material** for the next style or right-click for the previous one.

#### Honeycomb

The default style shows the direction of power flow. Gold particles fly into the **Energy Hatch** on the left as it draws EU from the grid. Purple particles fly out of the **Dynamo Hatch** on the right as it sends EU back.

<p align="center">
  <a href="images/covers/honeycomb.webp"><img src="images/covers/honeycomb.webp" width="640" alt="Honeycomb on the front of a ZPM Energy Hatch and a ZPM Dynamo Hatch"></a>
</p>

#### Six animated textures

Each pair shows the Energy Hatch on the left and the Dynamo Hatch on the right. These textures advance one frame every **3 ticks** without extra particles or glow.

| Orbit | Circuit | Dot Matrix |
| :---: | :---: | :---: |
| [![Orbit on energy and dynamo hatches](images/covers/orbit.webp)](images/covers/orbit.webp) | [![Circuit on energy and dynamo hatches](images/covers/circuit.webp)](images/covers/circuit.webp) | [![Dot Matrix on energy and dynamo hatches](images/covers/matrix.webp)](images/covers/matrix.webp) |
| **Prism** | **Pulse Coil** | **Lightning Plate** |
| [![Prism on energy and dynamo hatches](images/covers/prism.webp)](images/covers/prism.webp) | [![Pulse Coil on energy and dynamo hatches](images/covers/coil.webp)](images/covers/coil.webp) | [![Lightning Plate on energy and dynamo hatches](images/covers/bolt.webp)](images/covers/bolt.webp) |

### Voltage Colors and Link Details

<p align="center">
  <a href="images/Wireless_Link_Nodes_Voltage_Colors.png"><img src="images/Wireless_Link_Nodes_Voltage_Colors.png" width="760" alt="Voltage-Colored Link Nodes"></a><br>
  <em>Two rows of link nodes across GT voltage tiers · Honeycomb cores color-coded automatically</em>
</p>

Enable voltage colors to match the Honeycomb core to the machine’s GT voltage tier. [Energy and Dynamo Nodes](images/Wireless_Link_Nodes_Showcase.png) transfer EU across dimensions. When you replace an Energy Hatch with the Matter Manipulator or paste settings with the GT cover tool, the energy cover uses the destination voltage and keeps the copied amperage.

<p align="center">
  <a href="images/ui/energy-cover-zh.png"><img src="images/ui/energy-cover-zh.png" width="520" alt="Link Node Energy UI"></a><br>
  <em>Earlier Energy Link Node panel · A four-mode button now replaces the input switch shown here.</em>
</p>

**Shift-right-click** a cover with an empty hand to adjust the amperage or check the voltage, buffer and countdown to the next grid transfer.

Click the button next to **Items / Fluids** or right-click an energy or dynamo cover with a screwdriver to cycle through **Blocked**, **Input Only**, **Output Only** and **Both Ways**. Items and fluids share one setting. The machine must also allow the transfer on that face.

New covers default to Both Ways. Existing covers keep their input setting with output disabled. To keep extracting items through that face after upgrading, select **Output Only** or **Both Ways**.

### Grid Teams

Press `]` by default or run `/gtswn team` to open the member list. Team members share power, computation and data over the native GTNH wireless network.

<p align="center">
  <a href="images/ui/grid-team-members-zh.png"><img src="images/ui/grid-team-members-zh.png" width="840" alt="Grid Teams member list"></a>
</p>

<p align="center">
  <a href="images/ui/grid-team-emblem-zh.png"><img src="images/ui/grid-team-emblem-zh.png" width="840" alt="Team emblem editor and presets"></a>
</p>

### Grid Visualization

<p align="center">
  <a href="images/Wireless_Tap_Grid_Energy.png"><img src="images/Wireless_Tap_Grid_Energy.png" height="400" alt="Grid Visualization: Energy"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/Wireless_Tap_Grid_Power.png"><img src="images/Wireless_Tap_Grid_Power.png" height="400" alt="Grid Visualization: Power"></a><br>
  <em>Left: Grid Visualization (Energy) &nbsp;|&nbsp; Right: Grid Visualization (Power)</em>
</p>

Inspect wireless **energy distribution** and **live power flow direction** directly in-world across connected nodes.

### Wireless Dynamo Hatch &amp; Energy Storage

<p align="center">
  <a href="images/renders/wireless-link-dynamo-hatch.png"><img src="images/renders/wireless-link-dynamo-hatch.png" height="120" alt="Wireless Link Dynamo Hatch"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-cell.png"><img src="images/renders/wireless-cell.png" height="120" alt="Wireless Link Energy Cell"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/wireless-dense-cell.png"><img src="images/renders/wireless-dense-cell.png" height="120" alt="Wireless Link Dense Energy Cell"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/capacitor-bank.png"><img src="images/renders/capacitor-bank.png" height="120" alt="Wireless Link Capacitor Bank"></a><br>
  <em>Wireless Link Dynamo Hatch · Energy Cell · Dense Energy Cell · Capacitor / Vibrant Capacitor Bank</em>
</p>

- **Wireless Link Dynamo Hatch**: Dedicated multiblock hatch uploading generator EU directly to the wireless grid.
- **Wireless Link Energy Cell / Dense Energy Cell**: Powers ME networks directly, with the dense variant offering **8×** capacity.
- **Wireless Link Capacitor Bank / Vibrant Capacitor Bank**: Feeds Ender IO conduits directly from the wireless EU grid.

### Wireless Resonance Array

Right-click the controller to open the fullscreen terminal. Mix fluids, combine metal foils and route signals between chips. Each batch reduces losses across your wireless network for 600 seconds without drawing power.

<p align="center">
  <a href="images/resonance/array.webp"><img src="images/resonance/array.webp" width="480" alt="Wireless Resonance Array"></a><br>
  <em>At 100% reduction in both ordinary and secondary losses, 64 crystals form a rotating Möbius strip above the array.</em>
</p>

| Function Fitting · Fluids | Phase Control · Metal Foils | Network Control · Chips |
| :---: | :---: | :---: |
| [![Function Fitting · Fluids](images/resonance/fluid.png)](images/resonance/fluid.png) | [![Phase Control · Metal Foils](images/resonance/phase.png)](images/resonance/phase.png) | [![Network Control · Chips](images/resonance/network.png)](images/resonance/network.png) |

---

<a id="quantum"></a>

## ME Quantum Network &amp; Matrix Grouping

### ME Network Quantum Node

<p align="center">
  <a href="images/ME_Network_Quantum_Node.png"><img src="images/ME_Network_Quantum_Node.png" width="620" alt="ME Network Quantum Nodes"></a><br>
  <em>ME Network Quantum Nodes · Two groups of AE2 devices linked to different color-coded quantum networks</em>
</p>

<p align="center">
  <a href="images/renders/me-quantum-node.png"><img src="images/renders/me-quantum-node.png" height="96" alt="ME Network Quantum Node"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Quantum_Incorporation_Anchor.webp"><img src="images/items/Quantum_Incorporation_Anchor.webp" height="72" alt="Quantum Incorporation Anchor"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Network_Teleport_Anchor.webp"><img src="images/items/Network_Teleport_Anchor.webp" height="72" alt="Network Teleport Anchor"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Wireless_Link_Anchor.webp"><img src="images/items/Wireless_Link_Anchor.webp" height="72" alt="Wireless Link Anchor"></a><br>
  <em>ME Network Quantum Node · Quantum Incorporation Anchor · Network Teleport Anchor · Wireless Link Anchor</em>
</p>

Wirelessly link remote AE2 setups to a shared ME Controller with **16 network colors**, permission security, bulk relocation, and three specialized anchor items.

Cutting an incorporated device with the Matter Manipulator (MM) preserves its network and owner at no extra cost. In Survival, copying costs **one Quantum Incorporation Anchor per newly incorporated device**. If you run out, MM still places the machine. Restock and paste again at the same location. Devices already incorporated keep their bindings at no extra cost.

### Matrix Grouped Inputs & Mirrors (LuV / ZPM)

<p align="center">
  <a href="images/renders/matrix-item-input.png"><img src="images/renders/matrix-item-input.png" height="180" alt="Matrix Grouped Item Input Bus (ME)"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-input.png"><img src="images/renders/matrix-fluid-input.png" height="180" alt="Matrix Grouped Fluid Input Hatch (ME)"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-item-mirror.png"><img src="images/renders/matrix-item-mirror.png" height="180" alt="Matrix Grouped Item Input Mirror (ME)"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/renders/matrix-fluid-mirror.png"><img src="images/renders/matrix-fluid-mirror.png" height="180" alt="Matrix Grouped Fluid Input Mirror (ME)"></a><br>
  <em>Matrix Grouped Item Input Bus (LuV) · Matrix Grouped Fluid Input Hatch (LuV) · Matrix Grouped Item Input Mirror (ZPM) · Matrix Grouped Fluid Input Mirror (ZPM)</em>
</p>

- **Matrix Grouped Item Input Bus (ME) (LuV)** / **Matrix Grouped Fluid Input Hatch (ME) (LuV)**: Ordered Assembly Line input hatches supporting up to 16 item buses + 4 fluid hatches per group, sharing **360 ME processing pattern slots** on **just 1 ME channel** while feeding ingredients strictly in slot order even with adjacent duplicate materials.
- **Matrix Grouped Item Input Mirror (ME) (ZPM)** / **Matrix Grouped Fluid Input Mirror (ME) (ZPM)**: Same-dimension mirror hatches that share the source group's patterns and live inventory without needing their own ME connection, letting multiple Assembly Lines run in parallel from one source group.

<p align="center">
  <a href="images/matrix-assembly-lines-v2.1.11.png"><img src="images/matrix-assembly-lines-v2.1.11.png" width="740" alt="Matrix Grouped Hatches on Assembly Lines"></a><br>
  <em>Matrix grouped input hatches and mirror hatches deployed across an Assembly Line cluster</em>
</p>

When moving a group with the Matter Manipulator, move all its inputs together and preserve their relative positions. If materials remain, reconnect the ME cable to the original input to keep the same feed order.

---

## Baubles Terminals &amp; Quick Wheel

<p align="center">
  <a href="images/items/Portable_Wireless_Network_Monitor.webp"><img src="images/items/Portable_Wireless_Network_Monitor.webp" height="68" alt="Portable Wireless Network Monitor"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/wireless_energy_tap_input.webp"><img src="images/items/wireless_energy_tap_input.webp" height="68" alt="Wireless Network Link Terminal"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/Device_Info_Terminal.webp"><img src="images/items/Device_Info_Terminal.webp" height="68" alt="Device Info Terminal"></a>&nbsp;&nbsp;&nbsp;&nbsp;
  <a href="images/items/ME_Network_Quantum_Terminal.webp"><img src="images/items/ME_Network_Quantum_Terminal.webp" height="68" alt="ME Network Quantum Terminal"></a><br>
  <em>Portable Monitor · Wireless Link Terminal · Device Info Terminal · ME Quantum Terminal</em>
</p>

<p align="center">
  <a href="images/Terminal_Baubles_Wheel_Showcase.png"><img src="images/Terminal_Baubles_Wheel_Showcase.png" width="480" alt="Baubles Slots and Terminal Wheel"></a><br>
  <em>8 Dedicated Baubles Slots &amp; Quick Terminal Radial Wheel</em>
</p>

The **8 dedicated Baubles slots** hold one Monitor, one Link Terminal, one Device Info Terminal and up to five ME Quantum Terminals with individual names and colors. The wheel uses **C** by default. At the top of the screen, controls for the tool in your hand take priority over tips for Grid Teams and Factory Mode.

---

## Portable Monitoring, Info Screens &amp; Device Terminal

<p align="center">
  <a href="images/ui/portable-history-zh.png"><img src="images/ui/portable-history-zh.png" width="680" alt="Portable Monitor 5-Minute EU History"></a><br>
  <em>Portable Wireless Network Monitor · 5-Minute EU Storage &amp; Charge Rate Graph</em>
</p>

- **Portable Wireless Network Monitor**: Live HUD grid storage and net EU/t readout, plus remote browsing for up to **16** network info screens.
- **Wireless Energy Monitor** triggers redstone alarms based on stored energy (EU) or its rate of change (EU/t) to start or stop generators automatically.
- **Network Info Screen &amp; Extensions**: Tiled wall displays for wireless EU trends and AE inventory curves.

<p align="center">
  <a href="images/ui/device-info-zh.png"><img src="images/ui/device-info-zh.png" width="680" alt="Device Info Terminal"></a><br>
  <em>Device Info Terminal · Consolidated Consumption, Generation &amp; Idle Status</em>
</p>

- **Device Info Terminal**: Aggregates machine draw, generation, and idle states with saveable and shareable monitoring profiles.

---

<a id="factory"></a>

## Factory Mode &amp; Custom Dashboards

### Factory Mode: Overview, Free Camera &amp; Thermal Overlay

By default, **F12** toggles Factory Mode, **X** toggles manual X-ray and **F10** opens the dashboard editor.

Open the **gear in the upper right** and choose **Controls** to change automatic terrain clearing. When terrain or a broad ceiling blocks the player and the surrounding area, the camera cuts across the entire view at one height. Small roofs stay visible. Manual X-ray takes priority until you switch it off.

<p align="center">
  <a href="images/v2.0.25/factory-mode.png"><img src="images/v2.0.25/factory-mode.png" width="760" alt="Factory Mode"></a><br>
  <em>Factory Mode · Bird's-eye overview of live machine status and power draw</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-overview.png"><img src="images/v2.0.25/factory-overview.png" width="760" alt="Factory Overview"></a><br>
  <em>Factory Overview · Online machine counts, top consumers, and generation breakdown</em>
</p>

<p align="center">
  <a href="images/v2.0.25/factory-camera.png"><img src="images/v2.0.25/factory-camera.png" width="760" alt="Free Camera"></a><br>
  <em>Free Camera · Inspect any corner of your base and pinpoint stalled machines</em>
</p>

<p align="center">
  <a href="images/world/factory.png"><img src="images/world/factory.png" width="760" alt="In-World Factory Overlay"></a><br>
  <em>In-World Overlay · Live machine status markers directly over your factory</em>
</p>

<p align="center">
  <a href="images/world/thermal.png"><img src="images/world/thermal.png" width="760" alt="Thermal Heatmap Mode"></a><br>
  <em>Thermal Mode · Spot power hotspots and generation clusters at a glance</em>
</p>

**Factory Mode** lets you inspect power use, generation and idle or malfunctioning machines across the factory with a free camera and live energy heatmaps.

<a id="dashboard"></a>

### Custom Dashboards &amp; Preset Sharing

<p align="center">
  <a href="images/v2.0.25/dashboard.png"><img src="images/v2.0.25/dashboard.png" width="760" alt="Custom Dashboard"></a><br>
  <em>Custom Dashboard · Combine power, production, machine, and inventory widgets</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-themes.png"><img src="images/v2.0.25/dashboard-themes.png" width="760" alt="Four Dashboard Themes"></a><br>
  <em>Four Themes · Standard, Retro, Industrial, and Minimal</em>
</p>

<p align="center">
  <a href="images/v2.0.25/dashboard-expandability.png"><img src="images/v2.0.25/dashboard-expandability.png" width="720" alt="Expandable Dashboard Layout"></a><br>
  <em>Expandable Canvas · Multi-widget layouts with live telemetry</em>
</p>

<p align="center">
  <a href="images/v2.0.25/widget-editor.png"><img src="images/v2.0.25/widget-editor.png" width="760" alt="Widget Editor"></a><br>
  <em>Widget Editor · Customize data sources, formatting, and styling</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-placement.png"><img src="images/v2.0.25/preset-placement.png" width="480" alt="Widget Library and Presets"></a><br>
  <em>Widget Library &amp; Presets · Drag-and-drop custom layouts</em>
</p>

<p align="center">
  <a href="images/v2.0.25/preset-sharing.png"><img src="images/v2.0.25/preset-sharing.png" width="680" alt="Preset Sharing"></a><br>
  <em>Preset Sharing · Export and import dashboard layouts with teammates</em>
</p>

<p align="center">
  <a href="images/ui/power-dashboard-zh.png"><img src="images/ui/power-dashboard-zh.png" width="760" alt="Power Dashboard"></a><br>
  <em>Built-In Power Dashboard · Grid trends, total storage, and machine power</em>
</p>

<p align="center">
  <a href="images/ui/production-dashboard-zh.png"><img src="images/ui/production-dashboard-zh.png" width="760" alt="Production Dashboard"></a><br>
  <em>Built-In Production Dashboard · Factory overview and production targets</em>
</p>

**Custom Dashboards** include four visual themes, a full widget editor, ready-to-use Power and Production templates, and one-click preset code sharing.

### Network Dashboard

<p align="center">
  <a href="images/renders/network-dashboard.webp"><img src="images/renders/network-dashboard.webp" width="18%" alt="Network Dashboard"></a>
</p>

Wall, floor and ceiling displays support rectangular layouts up to **64 × 64 blocks**. Each display can show a complete dashboard or one widget. Offline refresh and [read-only web sharing](DASHBOARD.md) (guide in Chinese) keep factory data available outside the game. Anyone with the full link can see the entire page. Check names and coordinates on your cards before sharing.

---

## BetterQuesting Questline

<p align="center">
  <a href="images/quests/main-en.webp"><img src="images/quests/main-en.webp" width="900" alt="Wireless Network · 33 quests branching out from the Wireless Network Link Terminal"></a><br>
  <em>Wireless Network · 33 quests · 31 count toward chapter completion</em>
</p>

The quest line covers generator connections, the Wireless Resonance Array, wireless energy storage, quantum ME networks, grouped matrix inputs, Factory Mode and wall dashboards.

---

## Developer testing

Maintainers use regular JARs with the private suite in `MiaoTestLab/README.md`. Linux sessions support script hot reload. Resubmit edits without restarting the client or server. Capture frames on demand and verify changes independently from a clean starting state.

## License &amp; Credits

Code uses [AGPL-3.0](LICENSE) with [additional terms](AGPL-ADDITIONAL-TERMS.md). Designated independent assets use [CC BY-NC-ND 4.0](LICENSE-CC-BY-NC-ND.txt). See the [asset rules](legal/asset-scope.json), [asset notice](legal/asset-notice.md) and [credits and exceptions](NOTICE.md).

Thanks to the GTNH team, Applied Energistics 2 &amp; Ender IO communities, and all playtesters.
