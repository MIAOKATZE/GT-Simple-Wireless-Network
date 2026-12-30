// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.Locale;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.monitoring.MonitorProfile;
import com.miaokatze.gtswn.network.C2SPacketMonitorProfileAction;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.S2CPacketMonitorProfiles;
import com.miaokatze.gtswn.network.S2CPacketMonitorProfiles.Entry;
import com.miaokatze.gtswn.network.telemetry.MonitorCapabilities;

import codegt.mui2.v7.modules.StatusFooterDock.DockTone;

/** Native presentation of the authoritative, paginated profile metadata. */
public final class GuiMonitorProfiles extends GtswnMuiScreen implements MonitorProfilesList.Binding {

    private static final int RETRY_TICKS = 100;
    private static long sequence = 1;

    private final IPanelHandler renamePanel;
    private S2CPacketMonitorProfiles state;
    private UUID selected;
    private UUID webConfirmation;
    private String reader = "";
    private String interval = "20";
    private String status;
    private DockTone statusTone = DockTone.READY;
    private int pendingTicks;
    private int readerIndex;
    private C2SPacketMonitorProfileAction pending;
    private MonitorProfileRename rename;

    public GuiMonitorProfiles(S2CPacketMonitorProfiles initial) {
        this(initial, resolution());
    }

    private GuiMonitorProfiles(S2CPacketMonitorProfiles initial, ScaledResolution viewport) {
        this(initial, viewport.getScaledWidth(), viewport.getScaledHeight());
    }

    GuiMonitorProfiles(S2CPacketMonitorProfiles initial, int width, int height) {
        super("monitor_profiles", panelWidth(width), panelHeight(height));
        state = initial;
        status = initial.message;
        if (!initial.entries.isEmpty()) select(0);
        useV9();
        new MonitorProfilesList(
            getMainPanel(),
            GtswnV9.SKIN,
            GuiMonitorProfiles::labelText,
            this,
            panelWidth(width),
            panelHeight(height));
        renamePanel = IPanelHandler.simple(getMainPanel(), (parent, player) -> {
            Entry entry = selection();
            rename = new MonitorProfileRename(
                GtswnV9.SKIN,
                GuiMonitorProfiles::renameText,
                entry.name,
                name -> saveName(entry.id, name),
                this::retry,
                panelWidth(width));
            return rename.panel();
        }, true);
    }

    private static ScaledResolution resolution() {
        Minecraft mc = Minecraft.getMinecraft();
        return new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
    }

    private static int panelWidth(int width) {
        return Math.max(320, Math.min(640, width));
    }

    private static int panelHeight(int height) {
        return Math.max(240, Math.min(360, height));
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.profiles." + key);
    }

    private static String labelText(String key) {
        String local = "gtswn.profiles.v9.list." + key;
        return StatCollector.canTranslate(local) ? StatCollector.translateToLocal(local) : tr(key);
    }

    private static String renameText(String key) {
        return tr("v9.rename." + key);
    }

    private Entry selection() {
        int row = selected();
        return row < 0 ? null : state.entries.get(row);
    }

    private boolean supported() {
        return MonitorCapabilities.clientSupports(MonitorCapabilities.PROFILES);
    }

    private boolean canRetry() {
        return pending != null && pendingTicks >= RETRY_TICKS && supported();
    }

    @Override
    public boolean allowed(String action) {
        if ("refresh".equals(action) && canRetry()) return true;
        if (pending != null || !supported()) return false;
        Entry entry = selection();
        return switch (action) {
            case "prev" -> state.page > 0;
            case "next" -> (state.page + 1) * S2CPacketMonitorProfiles.PAGE_SIZE < state.total;
            case "refresh", "import" -> true;
            case "recover" -> entry != null;
            case "rename", "share", "revoke", "offline", "web" -> entry != null && entry.editable;
            default -> false;
        };
    }

    @Override
    public void send(String action) {
        if (!allowed(action)) return;
        if ("refresh".equals(action) && canRetry()) {
            retry(pending.requestId);
            return;
        }
        Entry entry = selection();
        if ("rename".equals(action)) {
            renamePanel.deleteCachedPanel();
            renamePanel.openPanel();
            return;
        }
        if ("web".equals(action) && !entry.web && !entry.id.equals(webConfirmation)) {
            webConfirmation = entry.id;
            status = tr("webWarning");
            statusTone = DockTone.DIRTY;
            return;
        }
        webConfirmation = null;
        UUID target = null;
        int ticks = entry == null ? 20 : entry.interval;
        try {
            if ("share".equals(action) || "revoke".equals(action)) {
                String uuid = reader.trim();
                target = UUID.fromString(uuid);
                if (!target.toString()
                    .equalsIgnoreCase(uuid)) throw new IllegalArgumentException();
            } else if ("offline".equals(action)) {
                ticks = Integer.parseInt(interval.trim());
                if (ticks < 20 || ticks > 72000) throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            status = tr("invalid");
            statusTone = DockTone.ERROR;
            return;
        }
        int page = state.page + ("prev".equals(action) ? -1 : "next".equals(action) ? 1 : 0);
        int kind = switch (action) {
            case "import" -> C2SPacketMonitorProfileAction.IMPORT_HELD;
            case "recover" -> C2SPacketMonitorProfileAction.RECOVER;
            case "share" -> C2SPacketMonitorProfileAction.SHARE;
            case "revoke" -> C2SPacketMonitorProfileAction.REVOKE;
            case "offline" -> C2SPacketMonitorProfileAction.OFFLINE;
            case "web" -> C2SPacketMonitorProfileAction.WEB;
            default -> C2SPacketMonitorProfileAction.LIST;
        };
        boolean enable = entry != null && (kind == C2SPacketMonitorProfileAction.OFFLINE ? !entry.offline : !entry.web);
        dispatch(new C2SPacketMonitorProfileAction(sequence++, kind, page, selected, target, enable, ticks));
    }

    private long saveName(UUID id, String name) {
        Entry entry = selection();
        if (!allowed("rename") || !entry.id.equals(id)) return -1;
        try {
            dispatch(C2SPacketMonitorProfileAction.rename(sequence++, state.page, id, name));
            return pending.requestId;
        } catch (IllegalArgumentException invalid) {
            return -1;
        }
    }

    private void dispatch(C2SPacketMonitorProfileAction packet) {
        pending = packet;
        pendingTicks = 0;
        status = tr("waiting");
        statusTone = DockTone.PENDING;
        GTSWNPacketHandler.NETWORK.sendToServer(packet);
    }

    private boolean retry(long request) {
        if (!canRetry() || pending.requestId != request) return false;
        dispatch(pending);
        return true;
    }

    public void receive(S2CPacketMonitorProfiles response) {
        if (pending == null || response.requestId != pending.requestId) return;
        C2SPacketMonitorProfileAction request = pending;
        pending = null;
        state = response;
        status = response.message;
        statusTone = response.success ? DockTone.SUCCESS : DockTone.ERROR;
        if (request.action == C2SPacketMonitorProfileAction.IMPORT_HELD && !state.entries.isEmpty())
            selected = state.entries.get(state.entries.size() - 1).id;
        if (selection() == null) selected = state.entries.isEmpty() ? null : state.entries.get(0).id;
        Entry entry = selection();
        if (entry != null && (response.success || request.action != C2SPacketMonitorProfileAction.OFFLINE))
            interval = Integer.toString(entry.interval);
        if (renamePanel.isPanelOpen() && rename != null && rename.expectsReceipt(response.requestId)) {
            String name = entry != null && entry.id.equals(request.profile) ? entry.name : request.name;
            rename.receive(response.requestId, response.success, name, response.message);
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (pending == null || ++pendingTicks != RETRY_TICKS) return;
        status = tr("timeout");
        statusTone = DockTone.DIRTY;
        if (renamePanel.isPanelOpen() && rename != null) rename.retryAvailable(pending.requestId, supported());
    }

    @Override
    public boolean onKeyPressed(char key, int code) {
        if (renamePanel.isPanelOpen() && rename != null) {
            if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                rename.save();
                return true;
            }
            if (code == Keyboard.KEY_ESCAPE) {
                rename.cancel();
                return true;
            }
        } else if (code == Keyboard.KEY_TAB && canCycleReader()) {
            cycleReader();
            return true;
        }
        return super.onKeyPressed(key, code);
    }

    @Override
    public int rowCount() {
        return state.entries.size();
    }

    @Override
    public String rowLabel(int index) {
        Entry row = state.entries.get(index);
        return profileName(row) + " · "
            + tr(row.editable ? "owner" : "reader")
            + " · "
            + tr(
                "status." + MonitorProfile.Status.values()[row.status].name()
                    .toLowerCase(Locale.ROOT));
    }

    @Override
    public String title() {
        int pages = Math
            .max(1, (state.total + S2CPacketMonitorProfiles.PAGE_SIZE - 1) / S2CPacketMonitorProfiles.PAGE_SIZE);
        return tr("title") + "  " + (state.page + 1) + "/" + pages;
    }

    @Override
    public String details() {
        return selection() == null ? profileName()
            : tr("sources") + " " + sources() + "  " + tr("readers") + " " + readers();
    }

    @Override
    public String profileName() {
        Entry entry = selection();
        return entry == null ? labelText("noSelection") : profileName(entry);
    }

    private static String profileName(Entry entry) {
        return entry.name.isEmpty() ? entry.id.toString()
            .substring(0, 8) : entry.name;
    }

    @Override
    public String status() {
        return supported() ? status : tr("unsupported");
    }

    @Override
    public DockTone statusTone() {
        return supported() ? statusTone : DockTone.ERROR;
    }

    @Override
    public String hint() {
        return tr(webConfirmation == null ? "recoverCharging" : "webSetup");
    }

    @Override
    public String notice(int line) {
        if (selection() == null) return line == 0 ? tr("empty") : "";
        return labelText((webConfirmation == null ? "recoverCharging" : "webSetup") + (line == 0 ? "Title" : "Detail"));
    }

    @Override
    public String sources() {
        Entry entry = selection();
        return entry == null ? "–" : Integer.toString(entry.sources);
    }

    @Override
    public String readers() {
        Entry entry = selection();
        return entry == null ? "–" : Integer.toString(entry.readers);
    }

    @Override
    public String savedInterval() {
        Entry entry = selection();
        return entry == null ? "–" : Integer.toString(entry.interval);
    }

    @Override
    public String savedFlag(boolean offline) {
        Entry entry = selection();
        return entry == null ? "–" : tr((offline ? entry.offline : entry.web) ? "on" : "off");
    }

    @Override
    public String readerPreview() {
        Entry entry = selection();
        if (entry != null && !entry.editable) return labelText("ownerReaders");
        if (entry == null || entry.readerIds.isEmpty()) return labelText("noReaders");
        return entry.readerIds.get(Math.floorMod(readerIndex, entry.readerIds.size()))
            .toString();
    }

    @Override
    public boolean canCycleReader() {
        Entry entry = selection();
        return entry != null && !entry.readerIds.isEmpty();
    }

    @Override
    public void cycleReader() {
        Entry entry = selection();
        if (entry == null || entry.readerIds.isEmpty()) return;
        reader = entry.readerIds.get(Math.floorMod(readerIndex++, entry.readerIds.size()))
            .toString();
        status = tr("readerHint");
        statusTone = DockTone.READY;
    }

    @Override
    public String help(String key) {
        return tr(key);
    }

    @Override
    public String rowHint(int row) {
        Entry entry = state.entries.get(row);
        return profileName(entry) + " · " + tr("owner") + " " + entry.owner;
    }

    @Override
    public String interval() {
        return interval;
    }

    @Override
    public void interval(String value) {
        interval = value;
    }

    @Override
    public String reader() {
        return reader;
    }

    @Override
    public void reader(String value) {
        reader = value;
    }

    @Override
    public int selected() {
        for (int row = 0; row < state.entries.size(); row++) {
            if (state.entries.get(row).id.equals(selected)) return row;
        }
        return -1;
    }

    @Override
    public void select(int row) {
        if (row < 0 || row >= state.entries.size()) return;
        Entry entry = state.entries.get(row);
        selected = entry.id;
        webConfirmation = null;
        readerIndex = 0;
        interval = Integer.toString(entry.interval);
    }

    @Override
    public String label(String action) {
        if ("refresh".equals(action)) return tr(canRetry() ? "retry" : "refresh");
        Entry entry = selection();
        if ("web".equals(action) && entry != null && entry.id.equals(webConfirmation)) return tr("confirmWeb");
        return tr(action) + " · " + savedFlag("offline".equals(action));
    }
}
