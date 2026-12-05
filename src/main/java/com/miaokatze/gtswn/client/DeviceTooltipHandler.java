// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.GTSwnCoverDynamoWireless;
import com.miaokatze.gtswn.common.items.GTSwnCoverEnergyWireless;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.util.AuthoredTooltips;
import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.gtswn.common.util.DeviceTooltipOrder;
import com.miaokatze.gtswn.common.util.WirelessDeviceTooltip;
import com.miaokatze.gtswn.register.WirelessStorageBlocks;
import com.miaokatze.miaokatzecore.api.tooltip.MachineTooltipPages;
import com.miaokatze.miaokatzecore.api.tooltip.TooltipPages;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltips;
import com.miaokatze.miaokatzecore.api.tooltip.component.TooltipTable;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.common.blocks.ItemMachines;

/** Runs after native ItemStack and GT tooltips have appended their state and advanced details. */
@SideOnly(Side.CLIENT)
public class DeviceTooltipHandler {

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.itemStack;
        WirelessStorageKind storage = WirelessStorageBlocks.kind(stack);
        String id = storage == null ? authoredId(stack) : storage.name();
        if (id == null) return;
        if (storage != null) {
            applyWirelessPage(stack, id, event.toolTip);
            return;
        }
        if (stack.getItem() instanceof GTSwnCoverEnergyWireless || stack.getItem() instanceof GTSwnCoverDynamoWireless
            || GTSWNItemList.Wireless_Link_Dynamo_Hatch.name()
                .equals(id)) {
            applyWirelessControls(stack, id, event.toolTip);
            return;
        }
        if (stack.getItem() instanceof ItemMachines) {
            NativeTooltipPage page = AuthoredTooltips.page(stack, id, Collections.emptyList());
            // Core matches the exact owned GT description and preserves its native structure page.
            if (page != null) page.apply(stack, event.toolTip);
            return;
        }
        String state = tr("gtswn.tooltip.section.state"), description = tr("gtswn.tooltip.section.description"),
            controls = tr("gtswn.tooltip.section.controls"), footer = DeviceTooltip.addedByLine();
        if (!DeviceTooltipOrder.hasSections(event.toolTip, state, description, controls, footer)) return;
        List<String> liveState = new ArrayList<>(
            event.toolTip.subList(event.toolTip.indexOf(state) + 1, event.toolTip.indexOf(description)));
        NativeTooltipPage page = AuthoredTooltips.page(stack, id, liveState);
        if (page == null) return;
        // Remove only our complete section range. Baubles, charge and other mods' lines remain intact.
        List<String> candidate = new ArrayList<>(event.toolTip);
        candidate.subList(candidate.indexOf(state), candidate.indexOf(footer) + 1)
            .clear();
        if (page.appendTo(stack, candidate)) {
            event.toolTip.clear();
            event.toolTip.addAll(candidate);
        }
    }

    private static void applyWirelessPage(ItemStack stack, String id, List<String> lines) {
        NativeTooltipPage page = AuthoredTooltips.page(stack, id, Collections.emptyList());
        if (page == null) return;
        List<String> owned = Arrays
            .asList(WirelessDeviceTooltip.description(id, page.tier() == NativeTooltipPage.Tier.QUICK));
        int start = Collections.indexOfSubList(lines, owned);
        if (start < 0) return;
        List<String> candidate = new ArrayList<>(lines);
        candidate.subList(start, start + owned.size())
            .clear();
        // Ender IO can supply its RF amount during the Forge tooltip event, after the item's own description.
        if (page.appendTo(stack, candidate)) {
            lines.clear();
            lines.addAll(candidate);
        }
    }

    private static void applyWirelessControls(ItemStack stack, String id, List<String> lines) {
        NativeTooltipPage prose = NativeTooltipPage.forItem(stack);
        TooltipTable controls = AuthoredTooltips.wirelessControls(id, prose);
        if (controls == null) return;
        List<String> headerAndActions = new ArrayList<>(
            controls.rows()
                .size() + 1);
        headerAndActions.add(
            controls.headers()
                .get(0));
        for (List<String> row : controls.rows()) headerAndActions.add(
            controls.input(row.get(0))
                .plain());

        List<String> paragraph = new ArrayList<>();
        if (!prose.appendTo(stack, paragraph)) return;
        List<String> replacement = new ArrayList<>(paragraph);
        replacement.addAll(headerAndActions);
        if (stack.getItem() instanceof ItemMachines) {
            if (!MachineTooltipPages.replaceDescription(stack, lines, replacement)) return;
        } else {
            List<String> owned = Arrays
                .asList(WirelessDeviceTooltip.description(id, prose.tier() == NativeTooltipPage.Tier.QUICK));
            int start = Collections.indexOfSubList(lines, owned);
            if (start < 0) return;
            lines.subList(start, start + owned.size())
                .clear();
            lines.addAll(start, replacement);
        }
        // A Core table repeats its header in its own fallback. Bind the visual table to our actual three rows.
        if (Collections.indexOfSubList(lines, headerAndActions)
            == Collections.lastIndexOfSubList(lines, headerAndActions)) {
            NativeTooltips.replace(stack, lines, headerAndActions, controls);
        }
        // The two disjoint bindings use this item's bounded cache and can be converted in either order.
        NativeTooltips.replace(stack, lines, paragraph, NativeTooltipPage.document(TooltipPages.identity(stack)));
    }

    static String authoredId(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return null;
        if (stack.getItem() instanceof GTSwnCoverEnergyWireless)
            return GTSWNItemList.GTswn_Cover_Energy_Wireless.name();
        if (stack.getItem() instanceof GTSwnCoverDynamoWireless)
            return GTSWNItemList.GTswn_Cover_Dynamo_Wireless.name();
        GTSWNItemList hatch = GTSWNItemList.Wireless_Link_Dynamo_Hatch;
        if (hatch.hasBeenSet() && hatch.getItem() == stack.getItem() && hatch.getMeta() == stack.getItemDamage())
            return hatch.name();
        // Switching modes also changes the icon metadata. NBT, not the registration meta, selects the tap page.
        if (stack.getItem() instanceof WirelessEnergyTap) {
            String tap = GTSWNItemList.Wireless_Energy_Tap.name();
            return WirelessEnergyTap.getOutputModeStatic(stack) ? tap + ":output" : tap;
        }
        for (GTSWNItemList entry : GTSWNItemList.values()) {
            if (entry.hasBeenSet() && entry.getItem() == stack.getItem() && entry.getMeta() == stack.getItemDamage()) {
                return entry.name();
            }
        }
        return null;
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal(key);
    }
}
