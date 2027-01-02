// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.Base64;

/** Editable terminal draft. Only the selected ingredients and their controls cross the wire. */
public final class ResonancePlan {

    public static final int MAX_ROWS = 7;
    public static final int MAX_ENCODED_LENGTH = 108;
    private static final int VERSION = 1;

    /** Column, slot, then [catalogue id, portions]. IDs are local to a column. */
    public int[][][] mix = { {}, {}, {} };
    public int[] r = { 0, 1, 2 };
    public int[] via = { 1, 2, 0 };
    public int[] spare = { 2, 0, 1 };
    public int[] z = new int[3];
    public final int[] wave = new int[ResonanceModel.materials[0].length];
    public final int[][] nozzle = new int[wave.length][2];

    public static ResonancePlan preset(int index) {
        ResonanceModel.Preset p = ResonanceModel.presets[index];
        ResonancePlan d = new ResonancePlan();
        d.mix = copyRows(p.mix);
        d.r = p.r.clone();
        d.via = p.via.clone();
        d.spare = p.spare.clone();
        d.z = p.z.clone();
        for (int i = 0; i < p.sprays.length; i++) {
            int k = p.mix[0][i][0];
            d.wave[k] = p.sprays[i][0];
            d.nozzle[k][0] = p.sprays[i][1];
            d.nozzle[k][1] = p.sprays[i][2];
        }
        return d;
    }

    private static int[][][] copyRows(int[][][] rows) {
        int[][][] result = new int[rows.length][][];
        for (int i = 0; i < rows.length; i++) {
            result[i] = new int[rows[i].length][];
            for (int j = 0; j < rows[i].length; j++) result[i][j] = rows[i][j].clone();
        }
        return result;
    }

    public ResonancePlan copy() {
        ResonancePlan d = new ResonancePlan();
        d.mix = copyRows(mix);
        d.r = r.clone();
        d.via = via.clone();
        d.spare = spare.clone();
        d.z = z.clone();
        for (int i = 0; i < wave.length; i++) {
            d.wave[i] = wave[i];
            d.nozzle[i][0] = nozzle[i][0];
            d.nozzle[i][1] = nozzle[i][1];
        }
        return d;
    }

    private static boolean route(int[] v) {
        return v != null && v.length == 3 && v[0] >= 0 && v[0] < 3 && v[1] >= 0 && v[1] < 3 && v[2] >= 0 && v[2] < 3;
    }

    public boolean valid() {
        if (mix == null || mix.length != 3 || !route(r) || !route(via) || !route(spare) || z == null || z.length != 3)
            return false;
        for (int i = 0; i < 3; i++) {
            int[][] row = mix[i];
            if (row == null || row.length < 1
                || row.length > MAX_ROWS
                || via[i] == spare[i]
                || z[i] < 0
                || z[i] >= ResonanceModel.traits[i].length) return false;
            for (int j = 0; j < row.length; j++) {
                int[] p = row[j];
                if (p == null || p.length != 2 || p[1] < 1 || p[1] > 99) return false;
                int k = p[0];
                if (k < 0 || k >= ResonanceModel.materials[i].length) return false;
                for (int l = 0; l < j; l++) if (row[l][0] == k) return false;
                if (i == 0 && (wave[k] < 0 || wave[k] > 4
                    || nozzle[k] == null
                    || nozzle[k].length != 2
                    || nozzle[k][0] < -5
                    || nozzle[k][0] > 5
                    || nozzle[k][1] < -5
                    || nozzle[k][1] > 5)) return false;
            }
        }
        return true;
    }

    public String encode() {
        if (!valid()) return "";
        ByteBuffer b = ByteBuffer.allocate(1 + 3 * 5 + MAX_ROWS * 9);
        b.put((byte) VERSION);
        for (int i = 0; i < 3; i++) {
            b.put((byte) r[i])
                .put((byte) via[i])
                .put((byte) spare[i])
                .put((byte) z[i])
                .put((byte) mix[i].length);
            for (int[] p : mix[i]) {
                int k = p[0];
                b.put((byte) k)
                    .put((byte) p[1]);
                if (i == 0) b.put((byte) wave[k])
                    .put((byte) nozzle[k][0])
                    .put((byte) nozzle[k][1]);
            }
        }
        return Base64.getEncoder()
            .encodeToString(java.util.Arrays.copyOf(b.array(), b.position()));
    }

    /** Bounded and fail-closed for both saved NBT and untrusted UI input. */
    public static ResonancePlan decode(String encoded) {
        if (encoded == null || encoded.isEmpty() || encoded.length() > MAX_ENCODED_LENGTH) return null;
        try {
            ByteBuffer b = ByteBuffer.wrap(
                Base64.getDecoder()
                    .decode(encoded));
            if (b.get() != VERSION) return null;
            ResonancePlan d = new ResonancePlan();
            for (int i = 0; i < 3; i++) {
                d.r[i] = b.get();
                d.via[i] = b.get();
                d.spare[i] = b.get();
                d.z[i] = b.get();
                int n = b.get();
                if (n < 1 || n > MAX_ROWS) return null;
                d.mix[i] = new int[n][2];
                for (int[] p : d.mix[i]) {
                    int k = b.get() & 255;
                    if (k >= ResonanceModel.materials[i].length) return null;
                    p[0] = k;
                    p[1] = b.get();
                    if (i == 0) {
                        d.wave[k] = b.get();
                        d.nozzle[k][0] = b.get();
                        d.nozzle[k][1] = b.get();
                    }
                }
            }
            return !b.hasRemaining() && d.valid() ? d : null;
        } catch (IllegalArgumentException | BufferUnderflowException ignored) {
            return null;
        }
    }
}
