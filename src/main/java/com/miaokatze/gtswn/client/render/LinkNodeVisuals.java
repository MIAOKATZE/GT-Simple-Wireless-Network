// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.miaokatze.gtswn.config.Config;

/** Honeycomb geometry, animation and particle math, independent of OpenGL. */
public final class LinkNodeVisuals {

    public static final double CELL_RADIUS = .078;
    public static final double COLUMN_RADIUS = .36;
    public static final int SIZE = 64;
    public static final int WALL_COLUMNS = 64;
    public static final List<Cell> CELLS = cells();
    private static final int[][] NORMALS = { { 0, -1, 0 }, { 0, 1, 0 }, { 0, 0, -1 }, { 0, 0, 1 }, { -1, 0, 0 },
        { 1, 0, 0 } };

    private LinkNodeVisuals() {}

    public static boolean usesEffects(String material) {
        return Config.HONEYCOMB.equals(material) || "old".equals(material) || "oldplus".equals(material);
    }

    public static boolean changesBakedFace(String previous, String material) {
        return previous != null && !previous.equals(material);
    }

    /** Keep the same local mesh across small camera movements, before vertices narrow to floats. */
    public static int renderOrigin(double camera) {
        return (int) Math.floor(camera) & ~63;
    }

    public static int voltageRgb(String material, boolean enabled, int rgb) {
        return enabled && Config.HONEYCOMB.equals(material) ? rgb : -1;
    }

    public static boolean voltageCell(int ring, int voltageRgb) {
        return voltageCell(ring, voltageRgb, 75);
    }

    public static int voltageRings(int percent) {
        return (Math.max(25, Math.min(100, percent)) + 24) / 25;
    }

    public static boolean voltageCell(int ring, int voltageRgb, int percent) {
        return ring < voltageRings(percent) && voltageRgb >= 0;
    }

    /** The default 75% colors the inner three rings; configurable proportions follow the same radial bands. */
    public static int cellRgb(int ring, boolean energy, int voltageRgb) {
        return cellRgb(ring, energy, voltageRgb, 75);
    }

    public static int cellRgb(int ring, boolean energy, int voltageRgb, int percent) {
        return voltageCell(ring, voltageRgb, percent) ? voltageRgb : energy ? 0xFFB523 : 0xDE4AFF;
    }

    public static double particleVoltageRadius(int percent) {
        return COLUMN_RADIUS * voltageRings(percent) / 4D;
    }

    /** Particle centers follow the selected voltage-color proportion; the surrounding column keeps its type color. */
    public static int particleVoltageRgb(double u, double v, int voltageRgb) {
        return particleVoltageRgb(u, v, voltageRgb, 75);
    }

    public static int particleVoltageRgb(double u, double v, int voltageRgb, int percent) {
        double radius = particleVoltageRadius(percent);
        return u * u + v * v <= radius * radius ? voltageRgb : -1;
    }

    /** A bounded resource identity independent of world instances and texture allocation order. */
    public static String texturePath(boolean energy, int voltageRgb, int voltagePercent) {
        return "dynamic/link_node/high/" + (energy ? "energy" : "dynamo")
            + "/"
            + Integer.toHexString(voltageRgb)
            + "/"
            + voltageRings(voltagePercent);
    }

    public static boolean pulseActive(double seconds) {
        return phase(seconds) < 5;
    }

    private static double phase(double seconds) {
        return seconds - Math.floor(seconds / 10) * 10;
    }

    private static final ThreadLocal<Lighting> LIGHTING = ThreadLocal.withInitial(Lighting::new);

    public static double brightness(Cell cell, double seconds, boolean energy) {
        return LIGHTING.get()
            .at(seconds)[energy ? 0 : 1][cell.index];
    }

    /** Copy both directions (energy, dynamo) into the renderer's reusable wall buffers. */
    public static void fillBrightness(double seconds, double[][] target) {
        double[][] light = LIGHTING.get()
            .at(seconds);
        System.arraycopy(light[0], 0, target[0], 0, CELLS.size());
        System.arraycopy(light[1], 0, target[1], 0, CELLS.size());
    }

    /** Each white texel modulates the original vertex RGB by exactly the streamed 8-bit alpha. */
    public static boolean writeWallAlpha(double[][] light, float opacity, int[] pixels) {
        boolean changed = false;
        for (int direction = 0; direction < 2; direction++) {
            for (int i = 0; i < CELLS.size(); i++) {
                int index = direction * WALL_COLUMNS + i;
                float alpha = (float) (opacity * (.25 + light[direction][i] * .6));
                int value = (int) (alpha * 255) << 24 | 0xFFFFFF;
                changed |= pixels[index] != value;
                pixels[index] = value;
            }
        }
        return changed;
    }

    /** All voltage tiers and walls share the same exact sample time within a frame. */
    private static final class Lighting {

        private final double[][] light = new double[2][CELLS.size()];
        private final double[] pulse = new double[4];
        private final int[] owners = new int[CELLS.size() * 2];
        private final double[] starts = new double[owners.length], durations = new double[owners.length];
        private int flashes;
        private long cycle = Long.MIN_VALUE;
        private double lastTime = Double.NaN;

        private double[][] at(double seconds) {
            if (seconds == lastTime) return light;
            double p = phase(seconds);
            if (p < 5) {
                for (int i = 0; i < pulse.length; i++) {
                    double arrival = .45 + i / 3D * 3.5;
                    pulse[i] = Math.max(0, 1 - Math.abs(p - arrival) / .65);
                }
                for (int i = 0; i < CELLS.size(); i++) {
                    int ring = CELLS.get(i).ring;
                    light[0][i] = pulse[3 - ring];
                    light[1][i] = pulse[ring];
                }
            } else {
                int next = (int) Math.floor(seconds / 10);
                if (next != cycle) schedule(next);
                java.util.Arrays.fill(light[0], 0);
                for (int i = 0; i < flashes; i++) {
                    double progress = (p - 5 - starts[i]) / durations[i];
                    if (progress > 0 && progress < 1) {
                        double envelope = Math.sin(progress * Math.PI);
                        int cell = owners[i];
                        light[0][cell] = Math.max(light[0][cell], envelope * envelope);
                    }
                }
                System.arraycopy(light[0], 0, light[1], 0, CELLS.size());
            }
            lastTime = seconds;
            return light;
        }

        private void schedule(int next) {
            cycle = next;
            flashes = 0;
            for (int i = 0; i < CELLS.size(); i++) {
                Cell cell = CELLS.get(i);
                int seed = ((cell.q + 3) * 7 + cell.r + 3) ^ next * 0x9E3779B9;
                for (int flash = 1; flash <= 2; flash++) {
                    int event = seed ^ flash * 0x85EBCA6B;
                    if (randomUnit(event) >= .6) continue;
                    owners[flashes] = i;
                    durations[flashes] = .75 + randomUnit(event ^ 0xC2B2AE35) * .4;
                    starts[flashes] = randomUnit(event ^ 0x27D4EB2F) * (5 - durations[flashes]);
                    flashes++;
                }
            }
        }
    }

    private static double randomUnit(int seed) {
        seed ^= seed >>> 16;
        seed *= 0x85EBCA6B;
        seed ^= seed >>> 13;
        seed *= 0xC2B2AE35;
        seed ^= seed >>> 16;
        return (seed >>> 8) / 16777216D;
    }

    public static double surfaceDepth(Cell cell, double depth, double relief) {
        double band = cell.ring / 3D;
        return depth * (1 - Math.abs(relief) * (relief >= 0 ? band : 1 - band));
    }

    /** Finite face-local double geometry, shared by every source and both texture passes. */
    public static final class Geometry {

        public static final int SURFACE_VERTICES = CELLS.size() * 8;

        @FunctionalInterface
        public interface Vertex {

            void add(double x, double y, double z, double u, double v);
        }

        private final double[][][] surfaces = new double[6][CELLS.size()][24];
        private final double[][][] walls = new double[6][CELLS.size()][42];
        private final double[] depths = new double[CELLS.size()];

        public Geometry(double depth, double relief) {
            for (int cellIndex = 0; cellIndex < CELLS.size(); cellIndex++) {
                Cell cell = CELLS.get(cellIndex);
                double top = depths[cellIndex] = Math.max(.001, surfaceDepth(cell, depth, relief));
                for (int side = 0; side < 6; side++) {
                    double[] surface = surfaces[side][cellIndex], wall = walls[side][cellIndex];
                    for (int axis = 0; axis < 3; axis++) {
                        surface[axis] = pointCoordinate(side, axis, cell.u, cell.v, top);
                    }
                    for (int edge = 0; edge <= 6; edge++) {
                        for (int axis = 0; axis < 3; axis++) {
                            surface[(edge + 1) * 3
                                + axis] = pointCoordinate(side, axis, cell.surfaceU(edge), cell.surfaceV(edge), top);
                            wall[edge * 6
                                + axis] = pointCoordinate(side, axis, cell.wallU(edge), cell.wallV(edge), .001);
                            wall[edge * 6 + 3
                                + axis] = pointCoordinate(side, axis, cell.wallU(edge), cell.wallV(edge), top);
                        }
                    }
                }
            }
        }

        public double depth(int cell) {
            return depths[cell];
        }

        /** Read-only xyz triples: center, followed by all seven separately evaluated hexagon corners. */
        public double[] surface(int side, int cell) {
            return surfaces[side][cell];
        }

        /** The cap is planar with affine UVs. Split across opposite corners, keeping the six original edges. */
        public void emitSurface(Vertex sink, int side, int index, int x, int y, int z) {
            Cell cell = CELLS.get(index);
            double[] points = surfaces[side][index];
            for (int edge = 0; edge < 6; edge += 3) {
                for (int vertex = edge + 1; vertex <= edge + 4; vertex++) {
                    int offset = vertex * 3;
                    sink.add(
                        x + points[offset],
                        y + points[offset + 1],
                        z + points[offset + 2],
                        cell.textureU(vertex),
                        cell.textureV(vertex));
                }
            }
        }

        /** Read-only xyz triples: bottom/top pairs for corners zero through six. */
        public double[] wall(int side, int cell) {
            return walls[side][cell];
        }
    }

    /** A column terminates at its local model surface; legacy covers have no shell offset. */
    public static double particleDepth(String material, double u, double v, double depth, double relief, boolean energy,
        double progress) {
        return particleDepth(
            Config.HONEYCOMB.equals(material) ? nearestCell(u, v) : null,
            depth,
            relief,
            energy,
            progress);
    }

    /** Particles travel along a face normal, so their nearest cell never changes. */
    public static Cell nearestCell(double u, double v) {
        Cell nearest = CELLS.get(0);
        double distance = Double.MAX_VALUE;
        for (Cell cell : CELLS) {
            double du = u - cell.u, dv = v - cell.v;
            double candidate = du * du + dv * dv;
            if (candidate < distance) {
                distance = candidate;
                nearest = cell;
            }
        }
        return nearest;
    }

    public static double particleDepth(Cell cell, double depth, double relief, boolean energy, double progress) {
        double surface = cell == null ? 0 : Math.max(.001, surfaceDepth(cell, depth, relief));
        return .01 + surface + (energy ? 1 - progress : progress) * .5;
    }

    public static double[] normal(int side) {
        return new double[] { NORMALS[side][0], NORMALS[side][1], NORMALS[side][2] };
    }

    /** Face-local coordinates; depth is always outside the original full block. */
    public static double[] point(int side, double u, double v, double depth) {
        return new double[] { pointCoordinate(side, 0, u, v, depth), pointCoordinate(side, 1, u, v, depth),
            pointCoordinate(side, 2, u, v, depth) };
    }

    /** Same arithmetic and face basis as point(), without allocating temporary vectors per vertex. */
    public static double pointCoordinate(int side, int axis, double u, double v, double depth) {
        int a = axis == (side < 4 ? 0 : 2) ? 1 : 0;
        int b = axis == (side < 2 ? 2 : 1) ? 1 : 0;
        return .5 + NORMALS[side][axis] * (.5 + depth) + a * u + b * v;
    }

    public static double[] sampleColumn(Random random) {
        double angle = random.nextDouble() * Math.PI * 2;
        double radius = Math.sqrt(random.nextDouble()) * COLUMN_RADIUS;
        return new double[] { Math.cos(angle) * radius, Math.sin(angle) * radius };
    }

    public static double[] velocity(int side, boolean energy, double speed) {
        double[] n = normal(side);
        double sign = energy ? -speed : speed;
        return new double[] { n[0] * sign, n[1] * sign, n[2] * sign };
    }

    /** Both endpoints are invisible, with eight-tick smooth entrance and exit windows. */
    public static double particleAlpha(double age, double life) {
        return smoothStep(age / 8) * smoothStep((life - age) / 8);
    }

    /** Actual render opacity, retaining the original body/glow multipliers and overall transparency. */
    public static double particleOpacity(double age, double life, boolean glow) {
        return particleAlpha(age, life) * (glow ? .22 : .82) * .8;
    }

    private static double smoothStep(double value) {
        double t = Math.max(0, Math.min(1, value));
        return t * t * (3 - 2 * t);
    }

    public static int[] pixels(double seconds, boolean energy, boolean emissive) {
        return pixels(seconds, energy, emissive, -1);
    }

    public static int[] pixels(double seconds, boolean energy, boolean emissive, int voltageRgb) {
        return pixels(seconds, energy, emissive, voltageRgb, 75);
    }

    public static int[] pixels(double seconds, boolean energy, boolean emissive, int voltageRgb, int percent) {
        int[] pixels = new int[SIZE * SIZE];
        writeFrame(seconds, energy, voltageRgb, percent, emissive ? null : pixels, emissive ? pixels : null);
        return pixels;
    }

    /** Fully transparent additive frames can skip both the upload and the draw. */
    public static boolean writeFrame(double seconds, boolean energy, int voltageRgb, int percent, int[] base,
        int[] glow) {
        Raster raster = Raster.INSTANCE;
        if (base != null) java.util.Arrays.fill(base, 0);
        if (glow != null) java.util.Arrays.fill(glow, 0);
        boolean lit = false;
        double[] lights = LIGHTING.get()
            .at(seconds)[energy ? 0 : 1];
        for (int i = 0; i < CELLS.size(); i++) {
            Cell cell = CELLS.get(i);
            double light = lights[i];
            int rgb = cellRgb(cell.ring, energy, voltageRgb, percent);
            int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
            red += (int) ((255 - red) * light * .65);
            green += (int) ((255 - green) * light * .65);
            blue += (int) ((255 - blue) * light * .65);
            int glowRgb = red << 16 | green << 8 | blue;
            for (int edge = 0; edge < 2; edge++) {
                int basePixel = (edge == 1 ? 125 : 38) << 24 | rgb;
                int glowPixel = (int) (light * (edge == 1 ? 245 : 160)) << 24 | glowRgb;
                if (glowPixel >>> 24 != 0 && raster.pixels[i][edge].length > 0) lit = true;
                for (int pixel : raster.pixels[i][edge]) {
                    if (base != null) base[pixel] = basePixel;
                    if (glow != null) glow[pixel] = glowPixel;
                }
            }
        }
        return lit;
    }

    private static final class Raster {

        private static final Raster INSTANCE = new Raster(SIZE);
        private final int[][][] pixels = new int[CELLS.size()][2][];

        private Raster(int size) {
            int[] owners = new int[size * size];
            java.util.Arrays.fill(owners, -1);
            int[][] counts = new int[CELLS.size()][2];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    double u = (x + .5) / size - .5, v = (y + .5) / size - .5;
                    for (int i = 0; i < CELLS.size(); i++) {
                        Cell cell = CELLS.get(i);
                        double dx = Math.abs(u - cell.u), dy = Math.abs(v - cell.v);
                        double distance = Math.max(dy, (Math.sqrt(3) * dx + dy) / 2);
                        if (distance > CELL_RADIUS * .866) continue;
                        int edge = distance > CELL_RADIUS * .866 - 1.1 / size ? 1 : 0;
                        owners[y * size + x] = i * 2 + edge;
                        counts[i][edge]++;
                        break;
                    }
                }
            }
            for (int i = 0; i < pixels.length; i++) {
                for (int edge = 0; edge < 2; edge++) pixels[i][edge] = new int[counts[i][edge]];
            }
            for (int pixel = owners.length - 1; pixel >= 0; pixel--) {
                int owner = owners[pixel];
                if (owner >= 0) pixels[owner / 2][owner % 2][--counts[owner / 2][owner % 2]] = pixel;
            }
        }
    }

    private static List<Cell> cells() {
        List<Cell> cells = new ArrayList<>();
        for (int q = -3; q <= 3; q++) {
            for (int r = -3; r <= 3; r++) {
                int ring = Math.max(Math.abs(q), Math.max(Math.abs(r), Math.abs(q + r)));
                if (ring <= 3) cells.add(new Cell(cells.size(), q, r, ring));
            }
        }
        return java.util.Collections.unmodifiableList(cells);
    }

    public static final class Cell {

        public final int q, r, ring;
        public final double u, v;
        private final int index;
        private final double[] surfaceU = new double[7], surfaceV = new double[7], wallU = new double[7],
            wallV = new double[7];
        private final double[] textureU = new double[8], textureV = new double[8];

        private Cell(int index, int q, int r, int ring) {
            this.index = index;
            this.q = q;
            this.r = r;
            this.ring = ring;
            u = CELL_RADIUS * 1.5 * q;
            v = CELL_RADIUS * Math.sqrt(3) * (r + q * .5);
            textureU[0] = u + .5;
            textureV[0] = v + .5;
            for (int edge = 0; edge <= 6; edge++) {
                double angle = edge * Math.PI / 3;
                surfaceU[edge] = u + Math.cos(angle) * CELL_RADIUS;
                surfaceV[edge] = v + Math.sin(angle) * CELL_RADIUS;
                wallU[edge] = u + Math.cos(angle) * (CELL_RADIUS * .93);
                wallV[edge] = v + Math.sin(angle) * (CELL_RADIUS * .93);
                textureU[edge + 1] = surfaceU[edge] + .5;
                textureV[edge + 1] = surfaceV[edge] + .5;
            }
        }

        public double surfaceU(int edge) {
            return surfaceU[edge];
        }

        public double surfaceV(int edge) {
            return surfaceV[edge];
        }

        public double wallU(int edge) {
            return wallU[edge];
        }

        public double wallV(int edge) {
            return wallV[edge];
        }

        public double textureU(int vertex) {
            return textureU[vertex];
        }

        public double textureV(int vertex) {
            return textureV[vertex];
        }
    }
}
