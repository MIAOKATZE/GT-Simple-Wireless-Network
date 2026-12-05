// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.gui;

import java.util.Locale;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.miaoui.widget.MiaoButton;

import codegt.mui2.v7.modules.V8ControlSurfaces;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public final class WirelessLinkDynamoGui {

    private static final String PANEL = "wireless_link_dynamo";
    private static final String PREFIX = PANEL + ".";
    private static final String APPLY = "apply_current";
    private final IntSyncValue current;
    private final PanelSyncManager sync;
    private final TextFieldWidget input;
    private int lastCurrent;
    private String draft;

    public static boolean open(WirelessLinkDynamoHatch hatch, IGregTechTileEntity tile, EntityPlayer player) {
        if (player.getHeldItem() != null) return false;
        if (tile.isServerSide() && canUse(hatch, tile, player)) hatch.openGui(player);
        return true;
    }

    public static ModularPanel build(WirelessLinkDynamoHatch hatch, PosGuiData data, PanelSyncManager sync,
        UISettings settings) {
        IGregTechTileEntity tile = hatch.getBaseMetaTileEntity();
        settings.canInteractWith(player -> canUse(hatch, tile, player));
        IntSyncValue current = new IntSyncValue(hatch::getWorkingAmperage);
        sync.syncValue("working_amperage", current);
        sync.registerSyncedAction(APPLY, false, true, packet -> {
            if (packet.readableBytes() != Integer.BYTES || !canUse(hatch, tile, data.getPlayer())) return;
            int value = packet.readInt();
            if (value > 0) hatch.setWorkingAmperage(value);
        });
        return new WirelessLinkDynamoGui(sync, current).panel();
    }

    private static boolean canUse(WirelessLinkDynamoHatch hatch, IGregTechTileEntity tile, EntityPlayer player) {
        return tile != null && tile.getMetaTileEntity() == hatch
            && tile.getWorld() == player.worldObj
            && tile.isUseableByPlayer(player);
    }

    private WirelessLinkDynamoGui(PanelSyncManager sync, IntSyncValue current) {
        this.sync = sync;
        this.current = current;
        lastCurrent = current.getIntValue();
        draft = Integer.toString(lastCurrent);
        input = V8ControlSurfaces.skinInput(GtswnV9.SKIN, new TextFieldWidget());
        input.value(new StringValue.Dynamic(() -> draft, value -> draft = value));
        input.setText(draft);
        input.setMaxLength(12)
            .autoUpdateOnChange(true)
            .name(PREFIX + "input");
        current.setChangeListener(() -> {
            int applied = current.getIntValue();
            if (draft.equals(Integer.toString(lastCurrent))) showDraft(applied);
            lastCurrent = applied;
        });
    }

    private ModularPanel panel() {
        ModularPanel panel = GtswnV9.panel(PANEL, 312, 186);
        ParentWidget<?> heading = GtswnV9.band(PREFIX + "heading", 9, 8, 294, 24);
        heading.child(
            new ItemDrawable(GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1)).asWidget()
                .name(PREFIX + "icon")
                .pos(6, 3)
                .size(18));
        heading.child(GtswnV9.label(PREFIX + "title", () -> text("title"), 30, 1, 254, 22));
        panel.child(heading);

        ParentWidget<?> reading = GtswnV9.band(PREFIX + "reading", 9, 37, 294, 51);
        reading.child(GtswnV9.label(PREFIX + "current_label", () -> text("current"), 8, 6, 93, 16));
        reading.child(GtswnV9.label(PREFIX + "exact_current", this::displayCurrent, 8, 26, 99, 17));
        reading.child(
            GtswnV9
                .readout(
                    PREFIX + "current",
                    () -> Integer.toString(current.getIntValue()),
                    "A",
                    this::displayCurrent,
                    177,
                    45)
                .pos(107, 3));
        panel.child(reading);

        ParentWidget<?> edit = GtswnV9.band(PREFIX + "editor", 9, 94, 294, 52);
        edit.child(GtswnV9.label(PREFIX + "set_label", () -> text("set"), 8, 4, 93, 20));
        edit.child(
            input.pos(105, 5)
                .size(156, 19));
        edit.child(GtswnV9.label(PREFIX + "unit", () -> "A", 267, 4, 18, 20));
        edit.child(GtswnV9.label(PREFIX + "consequence", this::consequence, 8, 28, 277, 18));
        panel.child(edit);

        panel.child(
            GtswnV9.button(PREFIX + "default", () -> text("default"), () -> save(Integer.MAX_VALUE))
                .pos(9, 155)
                .size(141, 22));
        panel.child(
            GtswnV9.button(PREFIX + "save", () -> text("save"), () -> save(parseDraft(draft)))
                .variant(MiaoButton.Variant.PRIMARY)
                .pos(160, 155)
                .size(143, 22));
        return panel;
    }

    private String displayCurrent() {
        return number(current.getIntValue()) + " A";
    }

    private void showDraft(int value) {
        draft = Integer.toString(value);
        input.setText(draft);
    }

    private void save(int value) {
        if (value < 1) return;
        showDraft(value);
        sync.callSyncedAction(APPLY, packet -> packet.writeInt(value));
    }

    private String consequence() {
        int parsed = parseDraft(draft);
        if (parsed < 1) return text("invalid");
        if (parsed == current.getIntValue()) return text("range");
        return String.format(Locale.ROOT, text("after"), number(parsed));
    }

    static int parseDraft(String draft) {
        if (draft.isEmpty() || draft.length() > 10) return -1;
        long value = 0;
        for (int i = 0; i < draft.length(); i++) {
            char digit = draft.charAt(i);
            if (digit < '0' || digit > '9') return -1;
            value = value * 10 + digit - '0';
        }
        return value > 0 && value <= Integer.MAX_VALUE ? (int) value : -1;
    }

    private static String number(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private static String text(String key) {
        return StatCollector.translateToLocal("gtswn.gui.wireless_link_dynamo." + key);
    }
}
