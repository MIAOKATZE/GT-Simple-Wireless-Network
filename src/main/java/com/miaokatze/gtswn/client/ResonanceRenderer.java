// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import java.nio.FloatBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.world.World;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLContext;

import com.gtnewhorizon.gtnhlib.client.renderer.shader.ShaderProgram;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaokatzecore.client.render.internal.AngelicaFfpBridge;

import cpw.mods.fml.common.Loader;

/** Client-only GT TESR. The crystal mesh and its 160 glints require three instanced draws in total. */
public final class ResonanceRenderer {

    private static final ResonanceRenderer INSTANCE = new ResonanceRenderer();
    private final ResonancePose pose = new ResonancePose();
    private final FloatBuffer axes = BufferUtils.createFloatBuffer(ResonancePose.COUNT * ResonancePose.STRIDE);
    private final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private final boolean angelica = Loader.isModLoaded("angelica");
    private volatile boolean reload;
    private boolean failed;
    private ContextCapabilities context;
    private ShaderProgram program;
    private int vao, stars, vbo;
    private int modelView, projection, center, ink, seconds, still, pass, scale;
    private float red, green, blue;

    private ResonanceRenderer() {}

    public static void reload() {
        INSTANCE.reload = true;
    }

    public static void draw(double x, double y, double z, float partialTicks, double relief) {
        World world = Minecraft.getMinecraft().theWorld;
        if (world == null) return;
        double time = (world.getTotalWorldTime() + (double) partialTicks) / 20;
        INSTANCE.render(x, y, z, time, relief);
    }

    private void render(double x, double y, double z, double time, double relief) {
        float[] frame = pose.frame(time, relief);
        red = (float) (.556 + (.968 - .556) * relief);
        green = (float) (.729 + (.981 - .729) * relief);
        blue = (float) (.89 + (1 - .89) * relief);
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            if (!drawShader(x, y, z, time, relief, frame)) fallback(x, y, z, time, relief, frame);
        } finally {
            GL11.glPopAttrib();
        }
    }

    private boolean drawShader(double x, double y, double z, double time, double relief, float[] frame) {
        if (AngelicaFfpBridge.isSDLGPU()) return false;
        ContextCapabilities current = GLContext.getCapabilities();
        if (!current.OpenGL33) return false;
        if (reload || current != context) {
            reload = false;
            dispose(current);
            context = current;
            failed = false;
        }
        if (failed) return false;
        try {
            if (angelica ? !AngelicaFfpBridge.supported() : GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != 0)
                return false;
        } catch (LinkageError missingBackend) {
            failed = true;
            return false;
        }
        int oldArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int oldBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        try {
            if (program == null) initialize();
            axes.clear();
            axes.put(frame);
            axes.flip();
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, axes, GL15.GL_STREAM_DRAW);
            program.use();
            camera(GL11.GL_PROJECTION_MATRIX, projection);
            camera(GL11.GL_MODELVIEW_MATRIX, modelView);
            GL20.glUniform3f(center, (float) x, (float) y, (float) z);
            GL20.glUniform3f(ink, red, green, blue);
            GL20.glUniform1f(scale, ResonancePose.SCALE);
            GL20.glUniform1f(seconds, (float) time);
            GL20.glUniform1f(still, (float) (relief * relief));
            GL20.glUniform1i(pass, 0);
            GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 324, ResonancePose.COUNT);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUniform1i(pass, 1);
            GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, ResonancePose.COUNT);
            GL30.glBindVertexArray(stars);
            GL20.glUniform1i(pass, 2);
            GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, 160);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            failed = true;
            GTSimpleWirelessNetwork.LOG.warn("Resonance shader unavailable, using tessellated crystals", ex);
            return false;
        } finally {
            GL30.glBindVertexArray(oldArray);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, oldBuffer);
            ShaderProgram.unbind();
            if (angelica) AngelicaFfpBridge.restore();
            if (failed) dispose(current);
        }
    }

    private void camera(int key, int location) {
        matrix.clear();
        GL11.glGetFloat(key, matrix);
        matrix.rewind();
        GL20.glUniformMatrix4(location, false, matrix);
    }

    private void initialize() {
        stars = GL30.glGenVertexArrays();
        vao = GL30.glGenVertexArrays();
        vbo = GL15.glGenBuffers();
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        for (int k = 0; k < 3; k++) {
            GL20.glEnableVertexAttribArray(k);
            GL20.glVertexAttribPointer(k, 4, GL11.GL_FLOAT, false, ResonancePose.STRIDE * 4, k * 16L);
            GL33.glVertexAttribDivisor(k, 1);
        }
        program = new ShaderProgram("gtswn", "shaders/resonance.vert", "shaders/resonance.frag");
        if (program.getProgram() == 0) throw new IllegalStateException("Resonance shader link failed");
        modelView = program.getUniformLocation("modelView");
        projection = program.getUniformLocation("projection");
        center = program.getUniformLocation("center");
        ink = program.getUniformLocation("ink");
        seconds = program.getUniformLocation("seconds");
        still = program.getUniformLocation("still");
        pass = program.getUniformLocation("passIndex");
        scale = program.getUniformLocation("sizeFactor");
    }

    private void dispose(ContextCapabilities current) {
        if (current == context) {
            if (program != null && program.getProgram() != 0) program.close();
            if (vao != 0) GL30.glDeleteVertexArrays(vao);
            if (stars != 0) GL30.glDeleteVertexArrays(stars);
            if (vbo != 0) GL15.glDeleteBuffers(vbo);
        }
        program = null;
        vao = stars = vbo = 0;
    }

    private static double pulse(double phase, double seconds, double still) {
        double crest = Math.pow(.5 + .5 * Math.cos(phase - 2.17 * seconds), 4);
        double linger = Math.pow(.5 + .5 * Math.cos(phase * .84 - .34 * seconds), 5);
        return crest + (linger - crest) * still;
    }

    // Preserve the same motion, gaps, changing colour and pulse on non-GLSL renderers or inside shader packs.
    private void fallback(double x, double y, double z, double time, double relief, float[] f) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setBrightness(0xF000F0);
        double stillness = relief * relief;
        for (int i = 0; i < f.length; i += ResonancePose.STRIDE) {
            double cx = f[i + 3], cy = f[i + 7], cz = f[i + 11];
            double pulse = pulse(1.8 * cx + 1.43 * cy + 1.72 * cz + .47 * cx * cy, time, stillness);
            double width = ResonancePose.SCALE * (1 - (.12 - .114 * stillness) * (1 - pulse));
            for (int face = 0; face < 6; face++) {
                int axis = face / 2;
                int normal = i + axis * 4;
                int u = i + (axis + 1) % 3 * 4, v = i + (axis + 2) % 3 * 4;
                int sign = (face & 1) == 0 ? 1 : -1;
                float lit = (float) (.24 + .115 * axis + .18 * pulse + (sign > 0 ? .08 : 0));
                double px = x + ResonancePose.SCALE * cx + width * sign * f[normal];
                double py = y + ResonancePose.SCALE * cy + width * sign * f[normal + 1];
                double pz = z + ResonancePose.SCALE * cz + width * sign * f[normal + 2];
                t.setColorOpaque_F(red * lit, green * lit, blue * lit);
                for (int k = 0; k < 4; k++) corner(t, f, px, py, pz, u, v, k, width * .87);
                t.setColorOpaque_F(red, green, blue);
                for (int k = 0; k < 4; k++) {
                    int next = (k + 1) & 3;
                    corner(t, f, px, py, pz, u, v, k, width);
                    corner(t, f, px, py, pz, u, v, next, width);
                    corner(t, f, px, py, pz, u, v, next, width * .87);
                    corner(t, f, px, py, pz, u, v, k, width * .87);
                }
            }
        }
        t.draw();
    }

    private static void corner(Tessellator t, float[] f, double x, double y, double z, int u, int v, int k, double w) {
        double a = k == 1 || k == 2 ? w : -w;
        double b = k < 2 ? -w : w;
        t.addVertex(x + a * f[u] + b * f[v], y + a * f[u + 1] + b * f[v + 1], z + a * f[u + 2] + b * f[v + 2]);
    }
}
