// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.team;

import static com.miaokatze.gtswn.common.team.TeamOp.*;
import static org.junit.Assert.*;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import gregtech.common.WirelessComputationPacket;
import gregtech.common.WirelessDataStore;
import gregtech.common.misc.GlobalEnergyWorldSavedData;
import gregtech.common.misc.GlobalVariableStorage;
import gregtech.common.misc.WirelessNetworkManager;
import gregtech.common.misc.spaceprojects.SpaceProjectManager;

/** Exercise GT's actual one-hop team, wireless EU, CWU and data APIs in an isolated native map. */
@SuppressWarnings("deprecation")
public class TeamServiceTest {

    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
    private final Map<UUID, String> online = new HashMap<>();
    private final Map<UUID, UUID> original = SpaceProjectManager.spaceTeams;
    private TeamData data = new TeamData(TeamData.KEY);

    @Before
    public void setup() {
        SpaceProjectManager.spaceTeams = new HashMap<>();
        online.put(a, "Alice");
        online.put(b, "Bob");
        online.put(c, "Chris");
        online.put(d, "Dawn");
    }

    @After
    public void restore() {
        SpaceProjectManager.spaceTeams = original;
    }

    private TeamView run(UUID id, TeamAction action) {
        return TeamService.handle(data, id, action, online, ignored -> "ERROR_NULL_PROFILE");
    }

    private TeamView open(UUID id) {
        return run(id, new TeamAction(OPEN, null, 0L, null, null, null));
    }

    private TeamAction action(UUID id, TeamOp op, UUID target, String name, int[] icon) {
        TeamView view = open(id);
        return new TeamAction(op, view.root, view.revision, target, name, icon);
    }

    private TeamView check(String expected, UUID id, TeamOp op, UUID target) {
        TeamView view = run(id, action(id, op, target, "网络 A", null));
        assertEquals(op.toString(), expected, view.feedback);
        return view;
    }

    private TeamView ok(UUID id, TeamOp op, UUID target) {
        return check("ok", id, op, target);
    }

    private void start() {
        for (UUID id : online.keySet()) check("", id, ACK, null);
        ok(a, CREATE, null);
    }

    private void invite(UUID id) {
        ok(a, INVITE, id);
        assertEquals(a, ok(id, ACCEPT, a).root);
    }

    private void nativeJoin(UUID id, UUID next) {
        UUID previous = SpaceProjectManager.spaceTeams.getOrDefault(id, id);
        SpaceProjectManager.checkOrCreateTeam(next);
        SpaceProjectManager.putInTeam(id, next);
        TeamService.nativeChanged(data, id, previous);
    }

    private void reload() {
        NBTTagCompound tag = new NBTTagCompound();
        data.writeToNBT(tag);
        assertFalse(
            tag.getTagList("Grids", 10)
                .getCompoundTagAt(0)
                .hasKey("Members"));
        data = new TeamData(TeamData.KEY);
        data.readFromNBT(tag);
    }

    @Test
    public void firstReadIsPrivateAndPersistsWithoutInitializingGt() {
        assertFalse(open(a).acknowledged);
        assertFalse(data.isDirty());
        check("read_first", a, CREATE, null);
        assertTrue(check("", a, ACK, null).acknowledged);
        assertTrue(data.isDirty());
        data.setDirty(false);
        check("", a, ACK, null);
        assertFalse(data.isDirty());
        assertTrue(SpaceProjectManager.spaceTeams.isEmpty());
        ok(a, CREATE, null);
        reload();
        assertTrue(open(a).acknowledged);
        assertFalse(open(b).acknowledged);
        assertEquals(1, open(b).grids.size());
        assertFalse(SpaceProjectManager.isInTeam(b));
    }

    @Test
    public void realGtSharesEnergyComputationAndDataWithoutTransferringPersonalBalances() {
        GlobalEnergyWorldSavedData old = GlobalEnergyWorldSavedData.INSTANCE;
        try {
            GlobalEnergyWorldSavedData.INSTANCE = new GlobalEnergyWorldSavedData();
            WirelessNetworkManager.setUserEU(a, BigInteger.valueOf(100));
            WirelessNetworkManager.setUserEU(b, BigInteger.valueOf(30));
            WirelessComputationPacket privatePacket = WirelessComputationPacket.getPacketByUserId(b);
            WirelessDataStore privateData = WirelessDataStore.getWirelessDataSticks(b);
            start();
            invite(b);
            assertEquals(BigInteger.valueOf(100), WirelessNetworkManager.getUserEU(b));
            assertTrue(WirelessNetworkManager.addEUToGlobalEnergyMap(b, -20));
            assertEquals(BigInteger.valueOf(80), WirelessNetworkManager.getUserEU(a));
            assertSame(WirelessDataStore.getWirelessDataSticks(a), WirelessDataStore.getWirelessDataSticks(b));
            WirelessComputationPacket.getPacketByUserId(a).wirelessEnabled = true;
            WirelessComputationPacket.uploadData(a, 32, 100);
            assertEquals(32, WirelessComputationPacket.downloadData(b, 64, 101));
            ok(a, TRANSFER, b);
            assertEquals(a, SpaceProjectManager.getLeader(b));
            assertEquals(BigInteger.valueOf(80), WirelessNetworkManager.getUserEU(b));
            check("anchored", a, LEAVE, null);
            check("anchored", b, KICK, a);
            check("transfer_first", b, LEAVE, null);
            ok(b, TRANSFER, a);
            ok(b, LEAVE, null);
            assertEquals(BigInteger.valueOf(30), WirelessNetworkManager.getUserEU(b));
            assertSame(privateData, WirelessDataStore.getWirelessDataSticks(b));
            assertSame(privatePacket, WirelessComputationPacket.getPacketByUserId(b));
            assertEquals(BigInteger.valueOf(80), WirelessNetworkManager.getUserEU(a));
        } finally {
            GlobalEnergyWorldSavedData.INSTANCE = old;
            for (UUID id : Arrays.asList(a, b)) {
                GlobalVariableStorage.GlobalEnergy.remove(id);
                GlobalVariableStorage.GlobalWirelessComputation.remove(id);
                GlobalVariableStorage.GlobalWirelessDataSticks.remove(id);
            }
        }
    }

    @Test
    public void existingNativeGroupCanListWithoutReplacingItsRoster() {
        nativeJoin(b, a);
        assertFalse(open(b).listed);
        assertEquals(2, open(a).members.size());
        assertTrue(open(c).grids.isEmpty());
        assertFalse(data.isDirty());
        check("", b, ACK, null);
        check("denied", b, CREATE, null);
        Map<UUID, UUID> before = new HashMap<>(SpaceProjectManager.spaceTeams);
        start();
        assertEquals(before, SpaceProjectManager.spaceTeams);
        check("solo_required", a, DISBAND, null);
        ok(b, LEAVE, null);
        ok(a, DISBAND, null);
        assertTrue(open(c).grids.isEmpty());
        assertEquals(a, SpaceProjectManager.getLeader(a));
    }

    @Test
    public void applicationsRequireBothPartiesAndSurviveOfflineApproval() {
        start();
        check("unavailable", a, APPROVE, b);
        check("unavailable", b, ACCEPT, a);
        ok(b, APPLY, a);
        assertEquals(1, open(a).requests.size());
        ok(b, CANCEL, a);
        assertTrue(open(a).requests.isEmpty());
        ok(b, APPLY, a);
        ok(a, REJECT, b);
        check("unavailable", a, APPROVE, b);
        ok(b, APPLY, a);
        online.remove(b);
        reload();
        assertFalse(open(a).requests.get(0).online);
        assertEquals(
            b.toString()
                .substring(0, 8),
            open(a).requests.get(0).name);
        ok(a, APPROVE, b);
        assertEquals(a, open(b).root);
        ok(a, INVITE, c);
        TeamAction oldAccept = action(c, ACCEPT, a, null, null);
        ok(c, DECLINE, a);
        ok(a, INVITE, c);
        assertEquals("stale", run(c, oldAccept).feedback);
        assertEquals(c, open(c).root);
        nativeJoin(c, d);
        assertFalse(open(c).grids.get(0).invited);
        check("solo_required", c, APPLY, a);
        assertEquals(d, open(c).root);
    }

    @Test
    public void privilegesAndPendingConsentCannotOutliveTransferOrRecreatedDirectoryEntry() {
        start();
        invite(b);
        ok(a, PROMOTE, b);
        ok(b, INVITE, c);
        ok(d, APPLY, a);
        TeamAction approve = action(b, APPROVE, d, null, null);
        TeamAction accept = action(c, ACCEPT, a, null, null);
        ok(a, TRANSFER, b);
        assertEquals("stale", run(b, approve).feedback);
        assertEquals("stale", run(c, accept).feedback);
        assertTrue(open(b).requests.isEmpty());
        assertFalse(open(c).grids.get(0).invited);
        assertTrue(open(a).players.isEmpty());
        check("denied", a, PROMOTE, b);
        nativeJoin(b, b);
        assertEquals(a, open(a).captain);
        TeamAction oldApply = action(d, APPLY, a, null, null);
        ok(a, DISBAND, null);
        ok(a, CREATE, null);
        assertEquals("stale", run(d, oldApply).feedback);
    }

    @Test
    public void duplicateJoinsAreInertAndImmediateRejoinDoesNotRecoverAdmin() {
        start();
        invite(b);
        invite(c);
        ok(a, PROMOTE, b);
        ok(a, PROMOTE, c);
        check("denied", b, KICK, c);
        check("denied", b, DEMOTE, c);
        check("denied", b, TRANSFER, c);
        ok(a, DEMOTE, c);
        ok(b, KICK, c);
        assertEquals(c, open(c).root);
        TeamAction invite = action(b, INVITE, c, null, null);
        nativeJoin(b, a);
        assertEquals(invite.revision, open(b).revision);
        nativeJoin(b, b);
        nativeJoin(b, a);
        assertEquals("stale", run(b, invite).feedback);
        check("denied", b, INVITE, c);
        assertTrue(open(b).players.isEmpty());
    }

    @Test
    public void rawMovesAndCyclesFreezeUnsafeNetworksUntilNativeRestore() {
        start();
        invite(b);
        nativeJoin(a, c);
        assertTrue(open(a).broken);
        assertTrue(open(b).broken);
        assertTrue(open(d).grids.isEmpty());
        Map<UUID, UUID> before = new HashMap<>(SpaceProjectManager.spaceTeams);
        check("broken", b, LEAVE, null);
        check("broken", a, CREATE, null);
        assertEquals(before, SpaceProjectManager.spaceTeams);
        nativeJoin(a, a);
        assertTrue(open(a).listed);
        assertFalse(open(b).broken);
        SpaceProjectManager.spaceTeams.put(a, b);
        assertTrue(open(a).broken);
        assertTrue(open(b).broken);
        SpaceProjectManager.spaceTeams.remove(a);
        assertTrue(open(a).broken);
        assertTrue(open(b).broken);
        SpaceProjectManager.spaceTeams.put(a, a);
        ok(b, LEAVE, null);
        nativeJoin(a, c);
        assertTrue(data.grids.isEmpty());
    }

    @Test
    public void iconsNamesAndRolesRoundTripWithNoMutableAliases() {
        start();
        invite(b);
        ok(a, PROMOTE, b);
        int[] pixels = new int[256];
        for (int i = 0; i < pixels.length; i++) pixels[i] = i * 0x01020304;
        int[] expected = pixels.clone();
        TeamView after = run(a, action(a, ICON, null, null, pixels));
        assertEquals("ok", after.feedback);
        pixels[1] = 0;
        after.icon[2] = 0;
        after.grids.get(0).icon[3] = 0;
        reload();
        assertArrayEquals(expected, open(a).icon);
        assertArrayEquals(expected, open(b).grids.get(0).icon);
        assertTrue(open(a).members.get(1).admin);
        for (int size : new int[] { 0, 1, 255, 257, 4096 }) {
            assertEquals("invalid_icon", run(a, action(a, ICON, null, null, new int[size])).feedback);
        }
        assertEquals("denied", run(b, action(b, ICON, null, null, new int[256])).feedback);
        assertEquals("ok", run(a, action(a, RENAME, null, "  北辰-01  ", null)).feedback);
        assertEquals("北辰-01", open(a).name);
        assertEquals("duplicate_name", run(c, action(c, CREATE, null, "北辰-01", null)).feedback);
        for (String name : Arrays.asList("", " ", "01234567890123456", "X\nY", "§aY", "R\u202eX", "a\ud800")) {
            assertEquals("invalid_name", run(a, action(a, RENAME, null, name, null)).feedback);
        }
        assertArrayEquals(expected, open(a).icon);
    }

    private TeamAction color(UUID id, TeamOp op, String name, int rgb) {
        TeamView view = open(id);
        return new TeamAction(op, view.root, view.revision, null, name, null, rgb);
    }

    @Test
    public void onlyCurrentCaptainCanChangeTheSeparateTeamColor() {
        for (UUID id : online.keySet()) check("", id, ACK, null);
        assertEquals("denied", run(a, color(a, CREATE, "Orion", -1)).feedback);
        assertTrue(data.grids.isEmpty());
        assertEquals(0, run(a, color(a, CREATE, "Orion", 0)).color);
        invite(b);
        ok(a, PROMOTE, b);
        assertEquals("denied", run(b, color(b, RENAME, "Orion", 0xabcdef)).feedback);
        assertEquals("denied", run(a, color(a, RENAME, "Other", 0x1000000)).feedback);
        assertEquals("invalid_name", run(a, color(a, RENAME, "§aOther", 0xffffff)).feedback);
        assertEquals("Orion", open(a).name);
        assertEquals(0, open(a).color);
        TeamAction stale = color(a, RENAME, "Orion", 1);
        for (int rgb : new int[] { 0xabcdef, 0xffffff, 0, 1 }) {
            TeamView own = run(a, color(a, RENAME, "Orion", rgb));
            assertEquals("ok", own.feedback);
            assertEquals(rgb, own.color);
            reload();
            assertEquals(rgb, open(b).color);
            assertEquals(rgb, open(c).grids.get(0).color);
            assertEquals("Orion", open(c).grids.get(0).name);
        }
        assertEquals("stale", run(a, stale).feedback);
        ok(a, TRANSFER, b);
        assertEquals(b, open(c).grids.get(0).captainId);
        assertEquals("denied", run(a, color(a, RENAME, "Orion", 0xff3344)).feedback);
        assertEquals(0xff3344, run(b, color(b, RENAME, "Orion", 0xff3344)).color);
        assertEquals(0xff3344, run(b, action(b, RENAME, null, "New name", null)).color);
    }

    @Test
    public void legacyAndMalformedColorsFallBackWithoutChangingTheTeam() {
        start();
        invite(b);
        NBTTagCompound tag = new NBTTagCompound();
        data.writeToNBT(tag);
        NBTTagCompound grid = tag.getTagList("Grids", 10)
            .getCompoundTagAt(0);
        for (int invalid : new int[] { -1, Integer.MIN_VALUE, 0x1000000, Integer.MAX_VALUE, 0 }) {
            if (invalid == 0) grid.removeTag("Color");
            else grid.setInteger("Color", invalid);
            data.readFromNBT(tag);
            assertEquals(TeamView.DEFAULT_COLOR, open(b).color);
            assertEquals(a, open(b).captain);
            assertEquals(2, open(a).members.size());
        }
        grid.setString("Color", "bad");
        data.readFromNBT(tag);
        assertEquals(TeamView.DEFAULT_COLOR, open(a).color);
    }

    @Test
    public void filteredOnlineStateKeepsTheRosterButRemovesInviteCandidates() {
        start();
        invite(b);
        online.remove(b);
        online.remove(c);
        TeamView v = open(a);
        assertEquals(2, v.members.size());
        assertEquals(b, v.members.get(1).id);
        assertFalse(v.members.get(1).online);
        assertEquals(1, v.grids.get(0).online);
        assertEquals(1, v.players.size());
        assertEquals(d, v.players.get(0).id);
        check("unavailable", a, INVITE, c);
    }

    @Test
    public void forgedPlayerActionsCanNeverMutateSomeoneElsesMembership() {
        start();
        invite(b);
        invite(c);
        for (TeamOp op : TeamOp.values()) {
            for (UUID target : Arrays.asList(a, b, c, d, null)) {
                Map<UUID, UUID> before = new HashMap<>(SpaceProjectManager.spaceTeams);
                run(d, new TeamAction(op, a, open(a).revision, target, "Forged", new int[256]));
                assertEquals(op.name(), before, SpaceProjectManager.spaceTeams);
                assertEquals(a, open(a).captain);
            }
        }
    }
}
