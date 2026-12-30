// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.DoubleValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.SliderWidget;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.miaoui.widget.MiaoButton;

import codegt.mui2.v7.modules.V7ModuleSkinAssets;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public final class WirelessLinkDynamoGui {

    private static final String PANEL = "wireless_link_dynamo";
    private static final String PREFIX = PANEL + ".";
    private static final String APPLY = "apply_settings";
    private final PanelSyncManager sync;
    private final DynamoSettingsDraft draft;

    private WirelessLinkDynamoGui(PanelSyncManager sync, LongSyncValue working) {
        this.sync = sync;
        draft = new DynamoSettingsDraft(working.getLongValue());
        working.setChangeListener(() -> draft.receive(working.getLongValue()));
    }

    public static boolean open(WirelessLinkDynamoHatch hatch, IGregTechTileEntity tile, EntityPlayer player) {
        if (player.getHeldItem() != null) return false;
        if (tile.isServerSide() && canUse(hatch, tile, player)) hatch.openGui(player);
        return true;
    }

    public static ModularPanel build(WirelessLinkDynamoHatch hatch, PosGuiData data, PanelSyncManager sync,
        UISettings settings) {
        IGregTechTileEntity tile = hatch.getBaseMetaTileEntity();
        settings.canInteractWith(player -> canUse(hatch, tile, player));
        LongSyncValue working = new LongSyncValue(
            () -> DynamoSettingsDraft.pack(hatch.getWorkingVoltageTier(), hatch.getWorkingAmperage()));
        sync.syncValue("working_settings", working);
        sync.registerSyncedAction(APPLY, false, true, packet -> {
            EntityPlayer player = data.getPlayer();
            if (packet.readableBytes() != Long.BYTES || !canUse(hatch, tile, player)
                || player.openContainer != sync.getContainer()) return;
            long requested = packet.readLong();
            if (!DynamoSettingsDraft.valid(requested)) return;
            hatch.setWorkingSettings(DynamoSettingsDraft.tier(requested), DynamoSettingsDraft.amperage(requested));
            // Acknowledge even an unchanged pair, e.g. an immediate reset after two saves in a single tick.
            working.notifyUpdate();
        });
        return new WirelessLinkDynamoGui(sync, working).panel();
    }

    private static boolean canUse(WirelessLinkDynamoHatch hatch, IGregTechTileEntity tile, EntityPlayer player) {
        return player != null && tile != null
            && tile.getMetaTileEntity() == hatch
            && tile.getWorld() == player.worldObj
            && tile.isUseableByPlayer(player);
    }

    private ModularPanel panel() {
        ModularPanel panel = GtswnV9.panel(PANEL, 366, 230);
        ParentWidget<?> heading = GtswnV9.band(PREFIX + "heading", 7, 5, 352, 21);
        heading.child(
            new ItemDrawable(GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1)).asWidget()
                .name(PREFIX + "icon")
                .pos(4, 1)
                .size(18));
        heading.child(GtswnV9.label(PREFIX + "title", () -> text("title"), 28, 0, 210, 20));
        heading
            .child(GtswnV9.label(PREFIX + "state", () -> text(draft.unsaved() ? "pending" : "saved"), 270, 0, 74, 20));
        panel.child(heading);
        panel.child(
            new DynamoRatedPowerFace(draft).name(PREFIX + "crt")
                .pos(7, 29)
                .size(292, 140));

        ParentWidget<?> voltage = GtswnV9.band(PREFIX + "voltage", 303, 29, 56, 140);
        voltage.child(GtswnV9.label(PREFIX + "voltage_label", () -> text("voltage"), 5, 2, 46, 15));
        voltage.child(
            new DynamoCursors.TierCursor(GtswnV9.SKIN, draft::tier, draft::chooseTier, VoltageIndex.MAX)
                .name(PREFIX + "tier_cursor")
                .pos(3, 19)
                .size(50, 115)
                .tooltip(t -> t.addLine(IKey.dynamic(() -> text("tier_hint"))))
                .tooltipShowUpTimer(14));
        panel.child(voltage);

        ParentWidget<?> coarse = GtswnV9.band(PREFIX + "coarse", 7, 172, 258, 31);
        coarse.child(GtswnV9.label(PREFIX + "coarse_label", () -> text("coarse"), 7, 1, 240, 13));
        coarse.child(
            slider().pos(7, 13)
                .size(244, 15));
        panel.child(coarse);
        ParentWidget<?> fine = GtswnV9.band(PREFIX + "fine", 269, 172, 90, 31);
        fine.child(GtswnV9.label(PREFIX + "fine_label", () -> text("fine"), 7, 1, 76, 13));
        fine.child(
            new DynamoCursors.TrimCursor(GtswnV9.SKIN, draft::nudgeAmperage).name(PREFIX + "trim_cursor")
                .pos(4, 13)
                .size(82, 16)
                .tooltip(t -> t.addLine(IKey.dynamic(() -> text("trim_hint"))))
                .tooltipShowUpTimer(14));
        panel.child(fine);
        panel.child(
            GtswnV9.button(PREFIX + "default", () -> text("default"), () -> save(DynamoSettingsDraft.DEFAULT))
                .pos(7, 206)
                .size(166, 18));
        panel.child(
            GtswnV9.button(PREFIX + "save", () -> text("save"), () -> save(draft.value()))
                .variant(MiaoButton.Variant.PRIMARY)
                .pos(178, 206)
                .size(181, 18)
                .setEnabledIf(widget -> draft.ready()));
        return panel;
    }

    private SliderWidget slider() {
        IDrawable track = (context, x, y, w, h, theme) -> {
            V7ModuleSkinAssets.Tokens c = V7ModuleSkinAssets.tokens(GtswnV9.SKIN);
            int top = y + 6;
            GuiDraw.drawRect(x + 3, top, w - 6, 4, c.axisLine);
            GuiDraw.drawRect(x + 4, top + 1, w - 8, 2, c.chartBg);
            GuiDraw.drawRect(
                x + 4,
                top + 1,
                (int) Math.round((w - 8) * DynamoSettingsDraft.sliderPosition(draft.amperage())),
                2,
                c.accent);
            for (int i = 0; i <= 8; i++) {
                GuiDraw.drawRect(x + 4 + Math.round((w - 10) * i / 8f), top + 5, 1, i % 2 == 0 ? 3 : 2, c.axisLine);
            }
        };
        IDrawable thumb = (context, x, y, w, h, theme) -> DynamoCursors
            .thumb(x + w / 2, y + 5, V7ModuleSkinAssets.tokens(GtswnV9.SKIN));
        return new SliderWidget().bounds(0d, 1d)
            .value(
                new DoubleValue.Dynamic(
                    () -> DynamoSettingsDraft.sliderPosition(draft.amperage()),
                    position -> draft.chooseAmperage(DynamoSettingsDraft.amperageAt(position))))
            .background(track)
            .sliderSize(10, 15)
            .sliderTexture(thumb)
            .name(PREFIX + "slider");
    }

    private void save(long settings) {
        draft.request(settings);
        sync.callSyncedAction(APPLY, packet -> packet.writeLong(settings));
    }

    static String text(String key) {
        return StatCollector.translateToLocal("gtswn.gui.wireless_link_dynamo." + key);
    }
}
