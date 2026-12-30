// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.dashboard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Flat, bounded wire format. Native references are stripped before publishing to viewers. */
public final class Board {

    public static final int MAX_BYTES = 28500;
    public int theme;
    public boolean offline = true;
    public final List<Card> cards = new ArrayList<>();

    public static final class Card {

        public int x, y, w, h, color, accent, form, style, columns = 1;
        public float speed, intensity, glow;
        // Negative values mean unavailable, never an assumed capacity or a stopped clock.
        public double fraction = -1, seconds = -1, target;
        public boolean stock;
        public String caption = "", detail = "", foot = "";
        public String title = "", value = "";
        public transient String kind = "", metric = "", source = "", key = "", panel = "";
        public boolean cached;
        public double[] trend = new double[0];
    }

    private static String text(DataInputStream in, int max) throws IOException {
        String value = in.readUTF();
        if (value.length() > max || value.indexOf(167) >= 0
            || value.chars()
                .anyMatch(c -> c < 32 && c != 10))
            throw new IOException();
        return value;
    }

    public byte[] encode(boolean privateFields) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            out.writeByte(theme);
            out.writeBoolean(offline);
            out.writeShort(cards.size());
            for (Card c : cards) {
                out.writeInt(c.x);
                out.writeInt(c.y);
                out.writeByte(c.w);
                out.writeByte(c.h);
                out.writeInt(c.color);
                out.writeInt(c.accent);
                out.writeByte(c.form);
                out.writeByte(c.style);
                out.writeByte(c.columns);
                out.writeFloat(c.speed);
                out.writeFloat(c.intensity);
                out.writeFloat(c.glow);
                out.writeDouble(c.fraction);
                out.writeDouble(c.seconds);
                out.writeDouble(c.target);
                out.writeBoolean(c.stock);
                out.writeUTF(c.caption);
                out.writeUTF(c.detail);
                out.writeUTF(c.foot);
                out.writeUTF(c.title);
                out.writeUTF(c.value);
                out.writeBoolean(c.cached);
                out.writeByte(c.trend.length);
                for (double d : c.trend) out.writeDouble(d);
                if (privateFields) {
                    out.writeUTF(c.kind);
                    out.writeUTF(c.metric);
                    out.writeUTF(c.source);
                    out.writeUTF(c.key);
                    out.writeUTF(c.panel);
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
        if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("Layout exceeds packet budget");
        return bytes.toByteArray();
    }

    public static Board decode(byte[] bytes, boolean privateFields) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) return null;
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(bytes)))) {
            Board board = new Board();
            board.theme = in.readUnsignedByte();
            board.offline = in.readBoolean();
            int count = in.readUnsignedShort();
            if (board.theme > 3 || count < 1 || count > 512) return null;
            for (int i = 0; i < count; i++) {
                Card c = new Card();
                c.x = in.readInt();
                c.y = in.readInt();
                c.w = in.readUnsignedByte();
                c.h = in.readUnsignedByte();
                if (Math.abs((long) c.x) > 1000000 || Math.abs((long) c.y) > 1000000
                    || c.w < 1
                    || c.h < 1
                    || c.w > 64
                    || c.h > 64) return null;
                c.color = in.readInt();
                c.accent = in.readInt();
                c.form = in.readUnsignedByte();
                c.style = in.readUnsignedByte();
                c.columns = in.readUnsignedByte();
                c.speed = in.readFloat();
                c.intensity = in.readFloat();
                c.glow = in.readFloat();
                c.fraction = in.readDouble();
                c.seconds = in.readDouble();
                c.target = in.readDouble();
                c.stock = in.readBoolean();
                if (c.form > 8 || c.style > 4
                    || c.columns < 1
                    || c.columns > 64
                    || !(c.speed >= 0 && c.speed <= 3
                        && c.intensity >= 0
                        && c.intensity <= 1
                        && c.glow >= 0
                        && c.glow <= 2
                        && c.fraction >= -1
                        && c.fraction <= 1
                        && c.seconds >= -1
                        && c.seconds < 86400
                        && c.target >= 0
                        && Double.isFinite(c.target)))
                    return null;
                c.caption = text(in, 64);
                c.detail = text(in, 128);
                c.foot = text(in, 96);
                c.title = text(in, 96);
                c.value = text(in, 384);
                c.cached = in.readBoolean();
                int points = in.readUnsignedByte();
                if (points > 48) return null;
                c.trend = new double[points];
                for (int j = 0; j < points; j++) if (!Double.isFinite(c.trend[j] = in.readDouble())) return null;
                if (privateFields) {
                    c.kind = text(in, 24);
                    c.metric = text(in, 32);
                    c.source = text(in, 36);
                    c.key = text(in, 256);
                    c.panel = text(in, 36);
                    if (!c.source.isEmpty()) UUID.fromString(c.source);
                }
                board.cards.add(c);
            }
            return in.read() == -1 ? board : null;
        } catch (IOException | IllegalArgumentException malformed) {
            return null;
        }
    }
}
