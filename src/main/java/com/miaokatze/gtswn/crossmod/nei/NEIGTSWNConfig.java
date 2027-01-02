// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.nei;

import net.minecraft.client.gui.inventory.GuiContainer;

import com.cleanroommc.modularui.screen.ModularScreen;
import com.miaokatze.gtswn.Tags;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.resonance.ResonanceGui;

import codechicken.nei.VisiblityData;
import codechicken.nei.api.API;
import codechicken.nei.api.IConfigureNEI;
import codechicken.nei.api.INEIGuiAdapter;
import codechicken.nei.event.NEIRegisterHandlerInfosEvent;
import codechicken.nei.recipe.HandlerInfo;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** NEI discovers this client-only configuration after all mods have registered their items. */
public final class NEIGTSWNConfig implements IConfigureNEI {

    @Override
    public void loadConfig() {
        MonitorBatteryRecipeHandler handler = new MonitorBatteryRecipeHandler();
        API.registerRecipeHandler(handler);
        API.registerUsageHandler(handler);
        API.registerNEIGuiHandler(new INEIGuiAdapter() {

            @Override
            public VisiblityData modifyVisiblity(GuiContainer gui, VisiblityData data) {
                ModularScreen current = ModularScreen.getCurrent();
                if (current != null && ResonanceGui.PANEL.equals(current.getName())) {
                    data.showNEI = false;
                }
                return data;
            }
        });
    }

    @SubscribeEvent
    public void onHandlerInfo(NEIRegisterHandlerInfosEvent event) {
        event.registerHandlerInfo(
            new HandlerInfo.Builder(MonitorBatteryRecipeHandler.class, getName(), "gtswn")
                .setDisplayStack(GTSWNItemList.Portable_Wireless_Network_Monitor.get(1))
                .setHeight(86)
                .setMaxRecipesPerPage(2)
                .setShowOverlayButton(false)
                .build());
    }

    @Override
    public String getName() {
        return "GT Simple Wireless Network";
    }

    @Override
    public String getVersion() {
        return Tags.VERSION;
    }
}
