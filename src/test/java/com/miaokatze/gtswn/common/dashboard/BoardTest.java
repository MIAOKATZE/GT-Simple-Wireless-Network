// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.dashboard;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Random;
import java.util.UUID;

import org.junit.Test;

import com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil;
import com.miaokatze.gtswn.network.DashboardPacket;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class BoardTest {

    @Test
    public void everyOriginHasOneRectangleAndHolesFailClosed() {
        Random random = new Random(214);
        for (int i = 0; i < 200; i++) {
            int w = i == 0 ? 64 : 2 + random.nextInt(63), h = i == 0 ? 64 : 2 + random.nextInt(63);
            int a = random.nextInt(w), b = random.nextInt(h);
            int missingX = (a + 1) % w, missingY = (b + 1) % h;
            WallShape.Plane<Boolean> plane = (x, y) -> x + a >= 0 && x + a < w && y + b >= 0 && y + b < h ? Boolean.TRUE
                : null;
            WallShape<Boolean> shape = WallShape.scan(plane);
            assertEquals(w, shape.width());
            assertEquals(h, shape.height());
            assertEquals(-a, shape.left);
            assertEquals(-b, shape.top);
            assertNull(WallShape.scan((x, y) -> x + a == missingX && y + b == missingY ? null : plane.get(x, y)));
        }
        assertNull(WallShape.scan((x, y) -> x >= 0 && x < 65 && y == 0 ? Boolean.TRUE : null));
        assertNull(WallShape.scan((x, y) -> x == 0 && y >= 0 && y < 65 ? Boolean.TRUE : null));
        assertEquals(1, WallShape.scan((x, y) -> x == 0 && y == 0 ? Boolean.TRUE : null).members.size());
    }

    @Test
    public void allEdgesAndConcaveCornersHaveArt() {
        int count = 0;
        for (int mask = 0; mask < 256; mask++) {
            if (!ScreenStructureUtil.validMask(mask)) continue;
            count++;
            for (String dir : new String[] { "industrial_dashboard", "network_info_panel" }) assertNotNull(
                getClass().getResource("/assets/gtswn/textures/blocks/" + dir + "/screen_connected_" + mask + ".png"));
        }
        assertEquals(47, count);
    }

    @Test
    public void redactionAndBoundedDecoding() {
        Board b = new Board();
        Board.Card c = new Board.Card();
        c.title = "Test";
        c.source = UUID.randomUUID()
            .toString();
        c.key = "secret";
        c.w = 4;
        c.h = 2;
        c.trend = new double[] { 1, 2, 3 };
        b.cards.add(c);
        byte[] wire = b.encode(true);
        assertEquals(c.key, Board.decode(wire, true).cards.get(0).key);
        for (int i = 0; i < wire.length; i++) assertNull(Board.decode(Arrays.copyOf(wire, i), true));
        Board.Card visible = Board.decode(b.encode(false), false).cards.get(0);
        assertEquals("", visible.key);
        assertEquals("", visible.source);
        assertArrayEquals(c.trend, visible.trend, 0);
        c.x = Integer.MIN_VALUE;
        assertNull(Board.decode(b.encode(true), true));
        c.x = 1;
        c.trend[1] = Double.NaN;
        assertNull(Board.decode(b.encode(true), true));
        c.trend = new double[0];
        c.w = 65;
        assertNull(Board.decode(b.encode(true), true));
    }

    @Test
    public void packetRejectsTruncatedAndOversizedInput() {
        DashboardPacket.Request r = new DashboardPacket.Request(DashboardPacket.CLEAR, UUID.randomUUID());
        ByteBuf b = Unpooled.buffer();
        try {
            r.toBytes(b);
            for (int i = 0; i < b.readableBytes(); i++) {
                DashboardPacket.Request bad = new DashboardPacket.Request();
                bad.fromBytes(b.slice(0, i));
                assertEquals(0, bad.action);
            }
            DashboardPacket.Request valid = new DashboardPacket.Request();
            valid.fromBytes(b.duplicate());
            assertEquals(r.action, valid.action);
            assertEquals(r.id, valid.id);
            b.writeZero(Board.MAX_BYTES + 1);
            valid.fromBytes(b);
            assertEquals(0, valid.action);
        } finally {
            b.release();
        }
    }

    @Test
    public void styleRoundTripsWithNoSourceAuthorityAndRejectsInvalidRanges() {
        Board b = new Board();
        Board.Card c = new Board.Card();
        c.w = 5;
        c.h = 3;
        c.color = 0xff112233;
        c.accent = 0xff556677;
        c.seconds = 711.5;
        c.fraction = .5;
        c.target = 500;
        c.speed = 1;
        c.intensity = .25f;
        c.glow = .75f;
        c.key = "private";
        b.cards.add(c);
        for (int form = 0; form <= 8; form++) for (int style = 0; style <= 4; style++) {
            c.form = form;
            c.style = style;
            Board.Card v = Board.decode(b.encode(false), false).cards.get(0);
            assertEquals(style, v.style);
            assertEquals(form, v.form);
            assertEquals(c.color, v.color);
            assertEquals(c.accent, v.accent);
            assertEquals(c.seconds, v.seconds, 0);
            assertEquals(c.fraction, v.fraction, 0);
            assertEquals(c.target, v.target, 0);
            assertEquals("", v.key);
        }
        c.style = 5;
        assertNull(Board.decode(b.encode(true), true));
        c.style = 0;
        c.form = 9;
        assertNull(Board.decode(b.encode(true), true));
        c.form = 1;
        c.glow = Float.NaN;
        assertNull(Board.decode(b.encode(true), true));
        c.glow = 1;
        c.seconds = Double.POSITIVE_INFINITY;
        assertNull(Board.decode(b.encode(true), true));
        assertEquals(-1, OfflineReadings.ratio(1, 0), 0);
        assertEquals(1, OfflineReadings.ratio(110, 100), 0);
        assertEquals(.6, OfflineReadings.ratio(3, 5), 0);
    }
}
