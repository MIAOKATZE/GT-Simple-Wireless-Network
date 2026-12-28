// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import net.minecraft.client.renderer.OpenGlHelper;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLContext;

import com.gtnewhorizon.gtnhlib.client.renderer.shader.ShaderProgram;
import com.miaokatze.gtswn.client.render.LinkNodeVisuals;
import com.miaokatze.gtswn.client.render.LinkNodeVisuals.Cell;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaokatzecore.client.render.internal.AngelicaFfpBridge;

/** Optional renderer, entered only after Core has admitted the ordered, resident Angelica path. */
final class LinkNodeShaders {

    // VoxelGeometry.tessellatedCube, split along the same 1-3 diagonal as Angelica's live quads.
    static final byte[] CUBE = { 0, 1, 2, 1, 3, 2, 4, 6, 5, 6, 7, 5, 0, 4, 1, 4, 5, 1, 2, 3, 6, 3, 7, 6, 0, 2, 4, 2, 6,
        4, 1, 5, 3, 5, 7, 3 };
    private static final int[] CORNERS = { 0, 1, 2, 1, 3, 2 };
    private static final int FLOATS = 8;
    private static final int VERTICES = countStrips() * CORNERS.length;
    private FloatBuffer caps, particles;
    private ContextCapabilities context;
    private ShaderProgram shader;
    private int capVao, capVbo, particleVao, particleVbo, indices;
    private int passLocation, scaleLocation, lightLocation;
    private int vao, buffer;
    private boolean failed, lightmap, uploaded;
    private volatile boolean reload;

    void reload() {
        reload = true;
    }

    void invalidate() {
        uploaded = false;
    }

    boolean ready() {
        if (!Config.honeycombShaders) return false;
        ContextCapabilities current = GLContext.getCapabilities();
        if (!current.OpenGL33) return false;
        if (current != context || reload) {
            reload = false;
            close();
            context = current;
            failed = false;
        }
        if (failed || GL11.glGetInteger(GL13.GL_SAMPLE_BUFFERS) != 0
            || GL11.glIsEnabled(GL11.GL_POLYGON_SMOOTH)
            || GL11.glGetInteger(GL11.GL_POLYGON_MODE) != GL11.GL_FILL) return false;
        for (int i = 0; i < 8; i++) if (GL11.glIsEnabled(GL11.GL_CLIP_PLANE0 + i)) return false;
        if (shader == null) {
            save();
            try {
                initialize();
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                GTSimpleWirelessNetwork.LOG.warn("Honeycomb shader unavailable, using the original renderer", e);
                return false;
            } finally {
                restore();
                if (failed) close();
            }
        }
        OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        try {
            lightmap = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        } finally {
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        }
        return true;
    }

    private void initialize() {
        capVao = GL30.glGenVertexArrays();
        capVbo = GL15.glGenBuffers();
        setup(capVao, capVbo, false);
        particleVao = GL30.glGenVertexArrays();
        particleVbo = GL15.glGenBuffers();
        setup(particleVao, particleVbo, true);
        indices = GL15.glGenBuffers();
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indices);
        ByteBuffer cube = BufferUtils.createByteBuffer(CUBE.length);
        cube.put(CUBE);
        cube.flip();
        GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, cube, GL15.GL_STATIC_DRAW);
        particles = BufferUtils.createFloatBuffer(LinkNodeVisualHandler.PARTICLE_LIMIT * FLOATS);
        shader = new ShaderProgram("gtswn", "shaders/honeycomb.vert", "shaders/honeycomb.frag");
        if (shader.getProgram() == 0) throw new IllegalStateException("Honeycomb shader link failed");
        passLocation = shader.getUniformLocation("passIndex");
        scaleLocation = shader.getUniformLocation("scale");
        lightLocation = shader.getUniformLocation("litByMap");
        int camera = shader.getUniformLocation("angelica_ModelViewProjectionMatrix");
        shader.use();
        shader.bindTextureSlot("surface", 0);
        shader.bindTextureSlot("lightmap", 1);
        // Verify the backend actually supplies the compatibility matrices before drawing any geometry.
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 0);
        FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
        GL20.glGetUniform(shader.getProgram(), camera, matrix);
        for (int i = 0; i < 16; i++) if (matrix.get(i) != 0) return;
        throw new IllegalStateException("No Angelica camera uniform");
    }

    private static void setup(int array, int vbo, boolean instanced) {
        GL30.glBindVertexArray(array);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        for (int i = 0; i < 2; i++) {
            GL20.glEnableVertexAttribArray(i);
            GL20.glVertexAttribPointer(i, 4, GL11.GL_FLOAT, false, FLOATS * 4, i * 16L);
            if (instanced) GL33.glVertexAttribDivisor(i, 1);
        }
    }

    private void save() {
        vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        buffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    }

    private void restore() {
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        ShaderProgram.unbind();
        AngelicaFfpBridge.restore();
    }

    private void bind(int array) {
        save();
        GL30.glBindVertexArray(array);
        shader.use();
        GL20.glUniform1i(lightLocation, lightmap ? 1 : 0);
    }

    boolean needsUpload(int size) {
        if (uploaded) return false;
        int count = size * VERTICES * FLOATS;
        if (caps == null || caps.capacity() < count) caps = BufferUtils.createFloatBuffer(count);
        caps.clear();
        return true;
    }

    void append(LinkNodeVisuals.Geometry model, int side, int x, int y, int z) {
        emit(caps, model, side, x, y, z);
    }

    void beginCaps(int pass, float opacity) {
        bind(capVao);
        if (!uploaded) {
            caps.flip();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, capVbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, caps, GL15.GL_STATIC_DRAW);
            uploaded = true;
        }
        GL20.glUniform1i(passLocation, pass);
        GL20.glUniform1f(scaleLocation, pass == 0 ? (int) (opacity * 255) / 255F : 1);
    }

    void drawCaps(int first, int end) {
        GL11.glDrawArrays(GL11.GL_TRIANGLES, first * VERTICES, (end - first) * VERTICES);
    }

    void endCaps() {
        restore();
    }

    static int countStrips() {
        int count = 0;
        for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i = stripEnd(i)) count++;
        return count;
    }

    // Never combine distinct rings. A tilted view can see the overlap between two different depths.
    static int stripEnd(int start) {
        Cell first = LinkNodeVisuals.CELLS.get(start);
        int end = start + 1;
        while (end < LinkNodeVisuals.CELLS.size()) {
            Cell next = LinkNodeVisuals.CELLS.get(end);
            if (next.q != first.q || next.ring != first.ring) break;
            end++;
        }
        return end;
    }

    static void emit(FloatBuffer out, LinkNodeVisuals.Geometry model, int side, int x, int y, int z) {
        for (int i = 0; i < LinkNodeVisuals.CELLS.size();) {
            Cell first = LinkNodeVisuals.CELLS.get(i);
            int end = stripEnd(i);
            double depth = model.depth(i);
            for (int corner : CORNERS) {
                int sign = (corner & 1) == 0 ? -1 : 1;
                boolean top = (corner & 2) != 0;
                double u = first.u + sign * LinkNodeVisuals.CELL_RADIUS;
                double v = top ? LinkNodeVisuals.CELLS.get(end - 1)
                    .surfaceV(1) : first.surfaceV(5);
                out.put((float) (x + LinkNodeVisuals.pointCoordinate(side, 0, u, v, depth)))
                    .put((float) (y + LinkNodeVisuals.pointCoordinate(side, 1, u, v, depth)))
                    .put((float) (z + LinkNodeVisuals.pointCoordinate(side, 2, u, v, depth)))
                    .put(0)
                    .put((float) (u + .5))
                    .put((float) (v + .5))
                    .put(sign)
                    .put(top ? end - i : 0);
            }
            i = end;
        }
    }

    void startParticles() {
        particles.clear();
    }

    void particle(double x, double y, double z, double age, float red, float green, float blue, int life) {
        particles.put((float) x)
            .put((float) y)
            .put((float) z)
            .put((float) age);
        particles.put(red)
            .put(green)
            .put(blue)
            .put(life);
    }

    void drawParticles(double radius) {
        particles.flip();
        int count = particles.remaining() / FLOATS;
        if (count == 0) return;
        try {
            bind(particleVao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, particleVbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, particles, GL15.GL_STREAM_DRAW);
            for (int pass = 2; pass <= 3; pass++) {
                if (pass == 3) GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL20.glUniform1i(passLocation, pass);
                GL20.glUniform1f(scaleLocation, (float) (radius * (pass == 3 ? 1.85 : 1)));
                GL31.glDrawElementsInstanced(GL11.GL_TRIANGLES, CUBE.length, GL11.GL_UNSIGNED_BYTE, 0L, count);
            }
        } finally {
            restore();
        }
    }

    void close() {
        if (context != null && context == GLContext.getCapabilities()) {
            if (shader != null && shader.getProgram() != 0) shader.close();
            if (capVao != 0) GL30.glDeleteVertexArrays(capVao);
            if (particleVao != 0) GL30.glDeleteVertexArrays(particleVao);
            if (capVbo != 0) GL15.glDeleteBuffers(capVbo);
            if (particleVbo != 0) GL15.glDeleteBuffers(particleVbo);
            if (indices != 0) GL15.glDeleteBuffers(indices);
        }
        shader = null;
        capVao = particleVao = capVbo = particleVbo = indices = 0;
        uploaded = false;
    }
}
