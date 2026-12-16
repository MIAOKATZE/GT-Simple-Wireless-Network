// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.assembly;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.scroll.VerticalScrollData;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.layout.Grid;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;
import com.miaokatze.gtswn.common.assembly.pattern.PatternValidationException;
import com.miaokatze.gtswn.common.gui.GtswnMuiTheme;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.miaokatzecore.api.tooltip.IntroductoryControlTooltip;

import codegt.mui2.v7.modules.V8ControlSurfaces;
import codegt.mui2.v7.modules.V8ControlSurfaces.Surface;
import gregtech.api.enums.GTValues;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.modularui2.GTGuis;
import gregtech.common.gui.modularui.hatch.base.MTEHatchBaseGui;
import gregtech.common.gui.modularui.util.PatternSlot;

/** Uses the clicked tile as the native GUI anchor and the group's master as the pattern bank owner. */
public final class MatrixAssemblyUi extends MTEHatchBaseGui<MTEHatch> {

    private final MatrixAssemblyMember anchor;
    private final MatrixAssemblyMember member;
    private BooleanSyncValue editable;
    private BooleanSyncValue mirrorRole;
    private StringSyncValue status;
    private StringSyncValue statusDetail;
    private StringSyncValue network;
    private int previewSlot;

    public MatrixAssemblyUi(MatrixAssemblyMember member) {
        super((MTEHatch) member);
        anchor = member;
        OrderedAssemblyGroup group = member.matrixPort()
            .group();
        this.member = group == null ? member : group.master();
    }

    private OrderedAssemblyGroup currentGroup() {
        OrderedAssemblyGroup group = member.matrixPort()
            .group();
        return group != null && group.master() == member
            && anchor.matrixPort()
                .group() == group ? group : null;
    }

    static String[] description(boolean fluid) {
        return description(fluid, false);
    }

    static String[] description(boolean fluid, boolean mirror) {
        String type = fluid ? "fluid" : "item";
        String tier = StatCollector.translateToLocalFormatted(
            "gtswn.matrix.description.tier",
            GTValues.TIER_COLORS[6] + GTValues.VN[6] + EnumChatFormatting.RESET);
        String machineType = StatCollector.translateToLocalFormatted(
            "gtswn.matrix.description.machine_type",
            tr("gtswn.matrix." + type + (mirror ? ".mirror" : "") + ".name"));
        if (mirror) return new String[] { machineType, tr("gtswn.matrix.description.mirror"),
            tr("gtswn.matrix.description.storage.mirror"), tier, tr("gtswn.matrix.description.assembly_line"), "",
            tr("gtswn.matrix.description.mirror_storage"), "", tr("gtswn.matrix.description.mirror_layout"),
            tr("gtswn.matrix.description.mirror_binding"), tr("gtswn.matrix.description.mirror_requirements"), "",
            DeviceTooltip.addedByLine() };
        return new String[] { machineType, tr("gtswn.matrix.description." + type),
            tr("gtswn.matrix.description.storage." + type), tier, tr("gtswn.matrix.description.assembly_line"), "",
            tr("gtswn.matrix.description.general"), "", tr("gtswn.matrix.description.column"),
            tr("gtswn.matrix.description.me"), tr("gtswn.matrix.description.fluids"),
            tr("gtswn.matrix.description.gui"), "", DeviceTooltip.addedByLine() };
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal(key);
    }

    @Override
    public ModularPanel build(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        settings.useTheme(GtswnV9.THEME_ID);
        // GregTech places the title outside the hatch panel. Keep it within short viewports with the slot transform.
        return GtswnMuiTheme.fit(GtswnV9.style(super.build(data, sync, settings)), 0, 26);
    }

    @Override
    protected int getBasePanelHeight() {
        return super.getBasePanelHeight() + SLOT_SIZE + 44;
    }

    @Override
    protected void registerSyncValues(PanelSyncManager sync) {
        super.registerSyncValues(sync);
        editable = new BooleanSyncValue(() -> {
            OrderedAssemblyGroup group = currentGroup();
            return !anchor.matrixPort()
                .quarantined()
                && !member.matrixPort()
                    .quarantined()
                && group != null
                && group.editable();
        });
        status = new StringSyncValue(() -> {
            OrderedAssemblyGroup group = currentGroup();
            if (group == null && anchor.matrixPort()
                .group() != null) return "group_changed";
            if (anchor.matrixPort()
                .quarantined())
                return anchor.matrixPort()
                    .fault();
            if (member.matrixPort()
                .quarantined())
                return member.matrixPort()
                    .fault();
            if (group == null) return "minimum_two";
            if (!group.reason()
                .isEmpty()) return group.reason();
            return group.stage()
                .name()
                .toLowerCase(java.util.Locale.ROOT);
        });
        statusDetail = new StringSyncValue(() -> {
            if (anchor.matrixPort()
                .quarantined())
                return anchor.matrixPort()
                    .faultDetail();
            if (member.matrixPort()
                .quarantined())
                return member.matrixPort()
                    .faultDetail();
            OrderedAssemblyGroup group = currentGroup();
            return group == null ? "" : group.faultDetail();
        });
        sync.syncValue("matrix_editable", editable);
        sync.syncValue("matrix_status", status);
        sync.syncValue("matrix_status_detail", statusDetail);
        mirrorRole = new BooleanSyncValue(() -> {
            OrderedAssemblyGroup group = currentGroup();
            return group != null && group.isMirror();
        });
        sync.syncValue("matrix_mirror_role", mirrorRole);
        network = new StringSyncValue(() -> {
            OrderedAssemblyGroup group = currentGroup();
            if (group != null && group.isMirror()) {
                int[] position = group.mirrorSourcePosition();
                return label("mirror_source") + " "
                    + (position == null ? label("unbound")
                        : position[0] + " @ " + position[1] + ", " + position[2] + ", " + position[3]);
            }
            return label("network_connections") + " " + (group == null ? 0 : group.externalConnectionCount()) + " / 1";
        });
        sync.syncValue("matrix_network", network);
    }

    @Override
    protected ParentWidget<?> createContentSection(ModularPanel panel, PanelSyncManager sync) {
        sync.registerSlotGroup("matrix_patterns", MatrixPatternInventory.COLUMNS);
        // Keep four visible rows and the existing window size; the bar uses the right-hand margin.
        Grid slots = new Grid().size(MatrixPatternInventory.COLUMNS * SLOT_SIZE + 4, 4 * SLOT_SIZE)
            .scrollable(new VerticalScrollData(false, 4))
            .gridOfWidthHeight(
                MatrixPatternInventory.COLUMNS,
                MatrixPatternInventory.ROWS,
                (x, y, index) -> createPatternSlot(index));
        return super.createContentSection(panel, sync).child(
            Flow.column()
                .coverChildren()
                .child(slots)
                .child(
                    IKey.dynamic(
                        () -> EnumChatFormatting
                            .getTextWithoutFormattingCodes(tr("gtswn.matrix.reason." + status.getStringValue())))
                        .asWidget()
                        .width(160)
                        .height(28)
                        .scale(.7f))
                .child(
                    IKey.dynamic(() -> translateTokens(network.getStringValue()))
                        .asWidget()
                        .width(160)
                        .height(16)
                        .scale(.7f)
                        .addTooltipLine(tr("gtswn.matrix.network_rule"))));
    }

    private PatternSlot createPatternSlot(int index) {
        PatternSlot widget = new PatternSlot();
        OrderedAssemblyGroup group = currentGroup();
        MatrixAssemblyMember owner = group == null ? member : group.patternOwner();
        widget.slot(
            new ModularSlot(
                owner.matrixPort()
                    .patterns(),
                index) {

                @Override
                public boolean isItemValid(ItemStack stack) {
                    return editable.getBoolValue() && super.isItemValid(stack);
                }

                @Override
                public boolean canTakeStack(EntityPlayer player) {
                    return editable.getBoolValue() && super.canTakeStack(player);
                }

                @Override
                public boolean canDragIntoSlot() {
                    return editable.getBoolValue() && super.canDragIntoSlot();
                }
            }.slotGroup("matrix_patterns"));
        widget.background(V8ControlSurfaces.texture(GtswnV9.SKIN, Surface.SLOT_PATTERN));
        return widget;
    }

    @Override
    protected Flow createBottomLeftCornerFlow(ModularPanel panel, PanelSyncManager sync) {
        InteractionSyncHandler refund = new InteractionSyncHandler().setOnMousePressed(data -> {
            OrderedAssemblyGroup group = currentGroup();
            if (!data.isClient() && data.mouseButton == 0 && group != null) group.refund();
        });
        InteractionSyncHandler unbind = new InteractionSyncHandler().setOnMousePressed(
            data -> {
                if (!data.isClient() && data.mouseButton == 0 && currentGroup() != null) member.matrixPort()
                    .clearMirror();
            });
        IPanelHandler overview = sync.syncedPanel("matrix_overview", true, (manager, handler) -> overview(manager));
        return super.createBottomLeftCornerFlow(panel, sync).child(
            new ButtonWidget<>().size(18)
                .overlay(GTGuiTextures.OVERLAY_BUTTON_EXPORT)
                .syncHandler(refund)
                .tooltip(
                    new IntroductoryControlTooltip(
                        "gtswn.matrix.refund",
                        () -> tr("gtswn.matrix.refund.scope"),
                        () -> tr("gtswn.matrix.refund"))))
            .child(
                new ButtonWidget<>().size(18)
                    .overlay(GTGuiTextures.OVERLAY_BUTTON_PLUS_LARGE)
                    .onMousePressed(button -> {
                        overview.openPanel();
                        return true;
                    })
                    .addTooltipLine(tr("gtswn.matrix.overview")))
            .child(
                new ButtonWidget<>().size(18)
                    .overlay(GTGuiTextures.OVERLAY_BUTTON_X2)
                    .setEnabledIf(widget -> mirrorRole.getBoolValue())
                    .syncHandler(unbind)
                    .addTooltipLine(
                        IKey.dynamic(
                            () -> tr(
                                mirrorRole.getBoolValue() ? "gtswn.matrix.mirror_unbind"
                                    : "gtswn.matrix.fixed_blocking"))));
    }

    private ModularPanel overview(PanelSyncManager sync) {
        StringSyncValue text = new StringSyncValue(this::overviewText);
        StringSyncValue selected = new StringSyncValue(() -> {
            OrderedAssemblyGroup group = currentGroup();
            return label("preview_slot") + " "
                + (selectedSlot(group) + 1)
                + "/"
                + MatrixPatternInventory.SIZE
                + " - "
                + label(activePattern(group) ? "active_pattern" : "pattern_preview");
        });
        BooleanSyncValue browsing = new BooleanSyncValue(() -> {
            OrderedAssemblyGroup group = currentGroup();
            return group == null || group.stage() == OrderedAssemblyGroup.Stage.IDLE;
        });
        sync.syncValue("matrix_overview_text", text);
        sync.syncValue("matrix_preview_slot", selected);
        sync.syncValue("matrix_preview_browsing", browsing);
        ModularPanel panel = GtswnV9.style(
            GTGuis.createPopUpPanel("matrix_overview")
                .size(360, 300));
        GtswnMuiTheme.fit(panel);
        panel.child(GtswnV9.label("matrix.overview.title", () -> tr("gtswn.matrix.overview"), 8, 5, 326, 18));
        panel.child(previewButton(-1, 8, browsing));
        panel.child(
            GtswnV9
                .label("matrix.overview.selection", () -> translateTokens(selected.getStringValue()), 31, 27, 299, 18));
        panel.child(previewButton(1, 334, browsing));
        panel.child(
            new ListWidget<>().name("matrix.overview.details")
                .pos(8, 52)
                .size(344, 240)
                .background(GtswnV9.LIST_PANEL)
                .child(
                    IKey.dynamic(() -> translateTokens(text.getStringValue()))
                        .asWidget()
                        .width(330)
                        .scale(.75f)));
        return panel;
    }

    private ButtonWidget<?> previewButton(int direction, int x, BooleanSyncValue browsing) {
        InteractionSyncHandler action = new InteractionSyncHandler().setOnMousePressed(mouse -> {
            if (mouse.isClient() || mouse.mouseButton != 0) return;
            OrderedAssemblyGroup group = currentGroup();
            if (group == null || group.stage() == OrderedAssemblyGroup.Stage.IDLE)
                previewSlot = Math.floorMod(previewSlot + direction, MatrixPatternInventory.SIZE);
        });
        return new ButtonWidget<>().size(18)
            .pos(x, 27)
            .overlay(IKey.str(direction < 0 ? "<" : ">"))
            .syncHandler(action)
            .setEnabledIf(widget -> browsing.getBoolValue())
            .addTooltipLine(tr("gtswn.matrix." + (direction < 0 ? "previous_pattern" : "next_pattern")));
    }

    private static boolean activePattern(OrderedAssemblyGroup group) {
        return group != null && group.stage() != OrderedAssemblyGroup.Stage.IDLE && group.patternSlot() >= 0;
    }

    private int selectedSlot(OrderedAssemblyGroup group) {
        return activePattern(group) ? group.patternSlot() : previewSlot;
    }

    private String overviewText() {
        OrderedAssemblyGroup group = currentGroup();
        if (group == null && anchor.matrixPort()
            .group() != null) return reason("group_changed");
        MatrixAssemblyMember owner = group == null ? member : group.patternOwner();
        boolean active = activePattern(group);
        StringBuilder text = new StringBuilder();
        if (group != null) {
            if (group.isMirror()) {
                int[] source = group.mirrorSourcePosition();
                text.append(label("mirror_source"))
                    .append(' ');
                if (source == null) text.append(label("unbound"));
                else text.append(source[0])
                    .append(" @ ")
                    .append(source[1])
                    .append(", ")
                    .append(source[2])
                    .append(", ")
                    .append(source[3]);
                text.append('\n')
                    .append(label("mirror_binding_hint"))
                    .append('\n');
            }
            text.append(label("network_connections"))
                .append(' ')
                .append(group.externalConnectionCount())
                .append(" / 1\n")
                .append(label("network_entry"))
                .append(' ');
            int[] entry = group.networkEntryPosition();
            if (entry == null) text.append(label("unbound"));
            else text.append(label("dimension"))
                .append(' ')
                .append(entry[0])
                .append(" @ ")
                .append(entry[1])
                .append(", ")
                .append(entry[2])
                .append(", ")
                .append(entry[3]);
            text.append('\n')
                .append(label("buffer_rule"))
                .append('\n')
                .append(label("order_rule"))
                .append('\n');
            int[] position = group.diagnosticControllerPosition();
            text.append(label("controller"))
                .append(' ');
            if (position == null) text.append(label("unbound"));
            else text.append(label("dimension"))
                .append(' ')
                .append(position[0])
                .append(" @ ")
                .append(position[1])
                .append(", ")
                .append(position[2])
                .append(", ")
                .append(position[3]);
            text.append('\n')
                .append(
                    reason(
                        group.stage()
                            .name()
                            .toLowerCase(java.util.Locale.ROOT)))
                .append(" / ")
                .append(label("epoch"))
                .append(' ')
                .append(group.epoch())
                .append('\n');
            if (active) {
                String key = group.recipeKey();
                text.append(label("recipe_key"))
                    .append(' ')
                    .append(key.length() > 19 ? key.substring(0, 19) : key)
                    .append('\n');
            }
        }
        text.append(label("positions_one_based"))
            .append('\n');
        text.append(label(active ? "table_actual" : "table_projected"))
            .append('\n');
        OrderedPatternLayout layout = null;
        int selected = selectedSlot(group);
        if (selected < 0 || selected >= MatrixPatternInventory.SIZE) {
            text.append(reason("invalid_saved_data"))
                .append('\n');
        } else {
            ItemStack pattern = owner.matrixPort()
                .patterns()
                .getStackInSlot(selected);
            try {
                if (pattern == null) text.append(label("empty_pattern_slot"))
                    .append('\n');
                else {
                    layout = OrderedPatternLayout.decode(
                        pattern,
                        owner.getBaseMetaTileEntity()
                            .getWorld());
                    String previewReason = group == null ? "minimum_two" : group.previewReason(layout);
                    text.append(previewReason.isEmpty() ? label("preview_valid") : reason(previewReason))
                        .append('\n');
                }
            } catch (PatternValidationException ex) {
                text.append(
                    reason(
                        ex.reason()
                            .name()
                            .toLowerCase(java.util.Locale.ROOT)));
                if (ex.rawIndex() >= 0) text.append(" raw ")
                    .append(ex.rawIndex() + 1);
                text.append('\n');
            }
        }
        if (layout != null) {
            for (OrderedPatternLayout.Input input : layout.rawInputs()) {
                if (input.kind() == OrderedPatternLayout.Kind.EMPTY) text.append("raw ")
                    .append(input.rawIndex() + 1)
                    .append(" - ")
                    .append(label("empty_raw_slot"))
                    .append('\n');
            }
        }
        if (group != null) {
            for (int i = 0; i < group.itemMembers()
                .size(); i++) appendMember(text, group, layout, false, i, active);
            for (int i = 0; i < group.fluidMembers()
                .size(); i++) appendMember(text, group, layout, true, i, active);
            text.append(label("native_progress"))
                .append(' ');
            int[] progress = group.diagnosticProgress();
            if (progress == null) text.append(label("unbound"));
            else text.append(progress[0])
                .append('/')
                .append(progress[1]);
            text.append('\n');
            String groupReason = group.reason()
                .isEmpty() ? "idle" : group.reason();
            text.append(reason(groupReason));
            String detail = group.faultDetail();
            if (!detail.isEmpty()) {
                text.append(" (")
                    .append(encodeFaultDetail(detail))
                    .append(')');
            }
        } else {
            if (anchor.matrixPort()
                .quarantined()) {
                text.append(
                    reason(
                        anchor.matrixPort()
                            .fault()));
                String detail = anchor.matrixPort()
                    .faultDetail();
                if (!detail.isEmpty()) {
                    text.append(" (")
                        .append(encodeFaultDetail(detail))
                        .append(')');
                }
            } else {
                text.append(reason("minimum_two"));
            }
        }
        return text.toString();
    }

    private static void appendMember(StringBuilder text, OrderedAssemblyGroup group, OrderedPatternLayout layout,
        boolean fluid, int ordinal, boolean active) {
        MatrixAssemblyMember physical = (fluid ? group.fluidMembers() : group.itemMembers()).get(ordinal);
        java.util.List<OrderedPatternLayout.Input> inputs = layout == null ? java.util.Collections.emptyList()
            : fluid ? layout.fluids() : layout.items();
        OrderedPatternLayout.Input input = ordinal < inputs.size() ? inputs.get(ordinal) : null;
        MatrixAssemblyMember storage = group.diagnosticMaterialMember(physical);
        ItemStack item = storage.matrixItem();
        FluidStack liquid = storage.matrixFluidStack();
        int[] position = group.diagnosticMemberPosition(fluid, ordinal);
        String kind = fluid ? "F" : "I";
        text.append('\n')
            .append(label(fluid ? "fluid_member" : "item_member"))
            .append(' ')
            .append(ordinal + 1)
            .append(" @ ")
            .append(position[0])
            .append(", ")
            .append(position[1])
            .append(", ")
            .append(position[2])
            .append('\n');
        int table = input == null ? -1 : active ? group.diagnosticTableIndex(fluid, ordinal) : input.transportIndex();
        text.append("raw ")
            .append(input == null ? "-" : input.rawIndex() + 1)
            .append(" | table ")
            .append(table < 0 ? "-" : table + 1)
            .append(" | ")
            .append(label("native_position"))
            .append(' ')
            .append(kind)
            .append(ordinal + 1)
            .append('\n');
        text.append(label("required"))
            .append(' ')
            .append(input == null ? "-" : input.amount())
            .append(" | ")
            .append(label("cached"))
            .append(' ')
            .append(fluid ? liquid == null ? 0 : liquid.amount : item == null ? 0 : item.stackSize)
            .append(" | ")
            .append(label("consumed"))
            .append(' ');
        if (active && group.diagnosticConsumptionObserved()) text.append(group.diagnosticConsumed(fluid, ordinal));
        else text.append('-');
        if (fluid) text.append(" mB");
        text.append('\n');
        if (input != null) {
            if (fluid) text.append(
                token(
                    input.fluidStack()
                        .getUnlocalizedName()));
            else {
                ItemStack material = input.itemStack();
                text.append(
                    material.hasDisplayName() ? material.getDisplayName()
                        : token(material.getUnlocalizedName() + ".name"));
            }
            text.append('\n');
        }
    }

    private static String label(String name) {
        return token("gtswn.matrix." + name);
    }

    private static String reason(String name) {
        return token("gtswn.matrix.reason." + name);
    }

    private static String formatStatus(String code, String detail) {
        String key = "gtswn.matrix.reason." + code;
        String base = StatCollector.canTranslate(key) ? tr(key) : code;
        if (detail != null && !detail.isEmpty()) {
            base = base + " (" + translateFaultDetail(detail) + ")";
        }
        return EnumChatFormatting.getTextWithoutFormattingCodes(base);
    }

    private static String encodeFaultDetail(String detail) {
        int sep = detail.indexOf(':');
        String key = sep >= 0 ? detail.substring(0, sep) : detail;
        String arg = sep >= 0 ? detail.substring(sep + 1) : "";
        String langKey = "gtswn.matrix.fault." + key;
        String encoded = StatCollector.canTranslate(langKey) ? token(langKey) : key;
        return arg.isEmpty() ? encoded : encoded + ": " + arg;
    }

    private static String translateFaultDetail(String detail) {
        int sep = detail.indexOf(':');
        String key = sep >= 0 ? detail.substring(0, sep) : detail;
        String arg = sep >= 0 ? detail.substring(sep + 1) : "";
        String langKey = "gtswn.matrix.fault." + key;
        String translated = StatCollector.canTranslate(langKey) ? tr(langKey) : key;
        return arg.isEmpty() ? translated : translated + ": " + arg;
    }

    private static String token(String key) {
        return "[[" + key + "]]";
    }

    /** Only keys and facts are synchronized; rendering translates in the viewer's language. */
    private static String translateTokens(String encoded) {
        StringBuilder translated = new StringBuilder();
        int cursor = 0;
        for (int start; (start = encoded.indexOf("[[", cursor)) >= 0;) {
            int end = encoded.indexOf("]]", start + 2);
            if (end < 0) break;
            translated.append(encoded, cursor, start)
                .append(tr(encoded.substring(start + 2, end)));
            cursor = end + 2;
        }
        return EnumChatFormatting.getTextWithoutFormattingCodes(
            translated.append(encoded, cursor, encoded.length())
                .toString());
    }
}
