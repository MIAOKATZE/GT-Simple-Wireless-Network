// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.nio.charset.StandardCharsets;

import net.minecraft.entity.player.EntityPlayer;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;

import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/** Scores and material amounts are derived locally on both sides. Only transmit the bounded plan. */
public final class ResonanceGui extends MTEMultiBlockBaseGui<MTEResonanceArray> {

    public static final String PANEL = "gtswn_resonance_terminal";
    static final String APPLY = "edit_mix";

    ResonanceGui(MTEResonanceArray array) {
        super(array);
    }

    private boolean canUse(EntityPlayer player) {
        return player != null && baseMetaTileEntity.getMetaTileEntity() == multiblock
            && baseMetaTileEntity.getWorld() == player.worldObj
            && baseMetaTileEntity.isUseableByPlayer(player);
    }

    @Override
    public ModularPanel build(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        settings.canInteractWith(this::canUse);
        settings.getRecipeViewerSettings()
            .disable();
        StringSyncValue plan = new StringSyncValue(multiblock::configuredPlan);
        StringSyncValue shortage = new StringSyncValue(multiblock::shortage);
        IntSyncValue status = new IntSyncValue(() -> {
            if (!multiblock.mMachine) return -2;
            if (multiblock.mMaxProgresstime > 0)
                return Math.max(1, (multiblock.mMaxProgresstime - multiblock.mProgresstime + 19) / 20);
            return baseMetaTileEntity.isAllowedToWork() ? 0 : -1;
        });
        sync.syncValue("plan", plan);
        sync.syncValue("missing", shortage);
        sync.syncValue("remaining", status);
        sync.registerSyncedAction(APPLY, false, true, packet -> {
            EntityPlayer player = data.getPlayer();
            int size = packet.readableBytes();
            if (size == 0 || size > ResonancePlan.MAX_ENCODED_LENGTH
                || !canUse(player)
                || player.openContainer != sync.getContainer()) return;
            byte[] bytes = new byte[size];
            packet.readBytes(bytes);
            multiblock.configure(new String(bytes, StandardCharsets.US_ASCII));
            plan.notifyUpdate();
        });
        if (!sync.isClient()) return new ModularPanel(PANEL);
        return new ResonanceTerminal(sync, plan, shortage, status).build();
    }
}
