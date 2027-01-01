// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.*;

import java.util.UUID;

import org.junit.Test;

import com.miaokatze.gtswn.common.team.TeamAction;
import com.miaokatze.gtswn.common.team.TeamOp;
import com.miaokatze.gtswn.common.team.TeamView;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class TeamPacketTest {

    @Test
    public void rejectAllTruncationsAndTrailingBytes() {
        int[] icon = new int[256];
        icon[255] = 0xff00beef;
        UUID id = UUID.randomUUID();
        ByteBuf b = Unpooled.buffer();
        new TeamPacket.Request(3, new TeamAction(TeamOp.CREATE, id, 10, null, "星环", icon, 0x010203)).toBytes(b);
        TeamPacket.Request r = new TeamPacket.Request();
        for (int n = 0; n < b.readableBytes(); n++) {
            r.fromBytes(b.slice(0, n));
            assertNull(r.action);
        }
        r.fromBytes(b.duplicate());
        assertEquals("星环", r.action.name);
        assertEquals(id, r.action.root);
        assertEquals(Integer.valueOf(0x010203), r.action.color);
        assertArrayEquals(icon, r.action.icon);
        r.fromBytes(
            b.writeByte(0)
                .duplicate());
        assertNull(r.action);
        b.setByte(4, 255);
        r.fromBytes(b.slice(0, b.readableBytes() - 1));
        assertNull(r.action);
    }

    @Test
    public void renameSeparatesBlackFromMissingAndRejectsOutOfRangeColors() {
        UUID root = UUID.randomUUID();
        for (Integer rgb : new Integer[] { null, 0, 0x123456, 0xffffff, -1, 0x1000000 }) {
            ByteBuf b = Unpooled.buffer();
            new TeamPacket.Request(1, new TeamAction(TeamOp.RENAME, root, 1, null, "Orion", null, rgb)).toBytes(b);
            TeamPacket.Request r = new TeamPacket.Request();
            r.fromBytes(b);
            if (rgb == null || rgb >= 0 && rgb <= 0xffffff) assertEquals(rgb, r.action.color);
            else assertNull(r.action);
        }
    }

    @Test
    public void snapshotRoundTrip() {
        TeamView v = new TeamView();
        v.root = v.self = v.captain = UUID.randomUUID();
        v.members.add(new TeamView.Person(v.self, "A", true, false, false));
        v.icon[1] = 0xffadce45;
        v.color = 0x123456;
        UUID captain = UUID.randomUUID();
        v.grids.add(new TeamView.Grid(v.root, "星环", "A", 1, 1, false, false, v.icon, captain, 0));
        ByteBuf b = Unpooled.buffer();
        new TeamPacket.Reply(16, v).toBytes(b);
        TeamPacket.Reply r = new TeamPacket.Reply();
        r.fromBytes(b.duplicate());
        assertEquals(16, r.ticket);
        assertEquals(v.self, r.view.members.get(0).id);
        assertEquals("星环", r.view.grids.get(0).name);
        assertEquals(v.color, r.view.color);
        assertEquals(captain, r.view.grids.get(0).captainId);
        assertEquals(0, r.view.grids.get(0).color);
        assertArrayEquals(v.icon, r.view.grids.get(0).icon);
        r.fromBytes(b.slice(0, b.readableBytes() - 1));
        assertNull(r.view);
    }
}
