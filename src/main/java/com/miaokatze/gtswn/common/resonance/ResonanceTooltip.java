// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import net.minecraft.util.StatCollector;

import gregtech.api.util.MultiblockTooltipBuilder;

final class ResonanceTooltip {

    private ResonanceTooltip() {}

    static MultiblockTooltipBuilder create() {
        String base = StatCollector.translateToLocal("gtswn.resonance.ports");
        return new MultiblockTooltipBuilder().beginStructureBlock(26, 6, 26, false)
            .addController(StatCollector.translateToLocal("gtswn.resonance.front"))
            .addCasing("277", StatCollector.translateToLocal("tile.gtswn.resonance_casing.0.name"), true)
            .addCasing("128", StatCollector.translateToLocal("tile.gtswn.resonance_casing.1.name"), false)
            .addCasing("152", StatCollector.translateToLocal("tile.gtswn.resonance_casing.2.name"), false)
            .addCasing("48", StatCollector.translateToLocal("tile.gtswn.resonance_casing.3.name"), false)
            .addInputHatch("1+", base, 1)
            .addInputBus("1+", base, 1)
            .addAir(StatCollector.translateToLocal("gtswn.resonance.center"))
            .toolTipFinisher();
    }
}
