// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

import javax.imageio.ImageIO;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.resources.data.AnimationMetadataSectionSerializer;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.miaokatze.gtswn.config.Config;

public class LinkNodeSpriteTest {

    @Test
    public void nativeCoverPairsLoopAtTheSameCadenceInsideFourteenPixels() throws IOException {
        assertEquals(6, new HashSet<>(Config.TAP_SPRITES).size());
        for (String style : Config.TAP_SPRITES) {
            String prefix = "/assets/gtswn/textures/blocks/covers/" + style;
            assertArrayEquals(style, verify(prefix + "_energy.png"), verify(prefix + "_dynamo.png"));
        }
    }

    private int[] verify(String path) throws IOException {
        URL png = getClass().getResource(path);
        URL metadata = getClass().getResource(path + ".mcmeta");
        assertNotNull(path, png);
        assertNotNull(path + ".mcmeta", metadata);
        BufferedImage sheet = ImageIO.read(png);
        assertNotNull(path, sheet);
        assertEquals(path, 16, sheet.getWidth());
        assertEquals(path, 0, sheet.getHeight() % 16);
        int count = sheet.getHeight() / 16;
        assertTrue(path, count >= 6 && count <= 12);

        AnimationMetadataSection animation;
        try (InputStreamReader reader = new InputStreamReader(metadata.openStream(), StandardCharsets.UTF_8)) {
            JsonObject section = new JsonParser().parse(reader)
                .getAsJsonObject()
                .getAsJsonObject("animation");
            assertNotNull(path, section);
            assertFalse(
                path,
                section.has("interpolate") && section.get("interpolate")
                    .getAsBoolean());
            animation = new AnimationMetadataSectionSerializer()
                .deserialize(section, AnimationMetadataSection.class, null);
        }
        // With no explicit frame list, the atlas plays every row of the strip in order.
        assertEquals(path, 0, animation.getFrameCount());
        TextureAtlasSprite sprite = new TextureAtlasSprite(path) {};
        sprite.loadSprite(new BufferedImage[] { sheet }, animation, false);
        assertEquals(path, count, sprite.getFrameCount());
        for (int frame = 0; frame < count; frame++) {
            int[] pixels = sprite.getFrameTextureData(frame)[0];
            int[] next = sprite.getFrameTextureData((frame + 1) % count)[0];
            String label = path + " frame " + frame;
            boolean visible = false;
            boolean changed = false;
            for (int i = 0; i < pixels.length; i++) {
                changed |= pixels[i] != next[i] && ((pixels[i] | next[i]) >>> 24) != 0;
                if ((pixels[i] >>> 24) == 0) continue;
                assertTrue(label, i / 16 > 0 && i / 16 < 15 && i % 16 > 0 && i % 16 < 15);
                visible = true;
            }
            assertTrue(label + " is blank", visible);
            assertTrue(label + " repeats", changed);
        }
        return new int[] { count, animation.getFrameTime() };
    }
}
