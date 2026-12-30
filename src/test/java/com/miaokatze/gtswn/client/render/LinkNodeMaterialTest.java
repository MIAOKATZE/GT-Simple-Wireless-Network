// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;

import javax.imageio.ImageIO;

import org.junit.Test;

import com.miaokatze.gtswn.config.Config;

public class LinkNodeMaterialTest {

    @Test
    public void eachMaterialTransitionRebuildsTheChunkExactlyOnce() {
        for (String material : Config.TAP_MATERIALS) {
            assertEquals(false, LinkNodeVisuals.changesBakedFace(null, material));
            for (String next : Config.TAP_MATERIALS) {
                assertEquals(!material.equals(next), LinkNodeVisuals.changesBakedFace(material, next));
            }
        }
    }

    @Test
    public void onlyHoneycombAndLegacyCoversHaveExtraEffects() {
        for (String material : Config.TAP_MATERIALS) {
            assertEquals(material, !Config.TAP_SPRITES.contains(material), LinkNodeVisuals.usesEffects(material));
        }
        assertEquals(false, LinkNodeVisuals.usesEffects("unknown"));
    }

    @Test
    public void honeycombTextureIdentityDependsOnDirectionAndQuantizedColorSettings() {
        String path = LinkNodeVisuals.texturePath(true, 0xABCDEF, 75);
        assertEquals(path, LinkNodeVisuals.texturePath(true, 0xABCDEF, 51));
        assertTrue(!path.equals(LinkNodeVisuals.texturePath(true, 0xABCDEF, 50)));
        assertTrue(!path.equals(LinkNodeVisuals.texturePath(true, -1, 75)));
        assertTrue(!path.equals(LinkNodeVisuals.texturePath(false, 0xABCDEF, 75)));
    }

    @Test
    public void preservedLegacyAssetsContainFourDistinctTransparentFrames() throws Exception {
        for (String folder : new String[] { "blocks/covers", "covers" }) {
            for (String kind : new String[] { "input", "output" }) {
                String path = "/assets/gtswn/textures/" + folder + "/wireless_connector_" + kind + ".png";
                try (InputStream stream = getClass().getResourceAsStream(path)) {
                    assertNotNull(path, stream);
                    BufferedImage image = ImageIO.read(stream);
                    assertEquals(16, image.getWidth());
                    assertEquals(64, image.getHeight());
                    int[][] frames = new int[4][];
                    for (int i = 0; i < 4; i++) {
                        frames[i] = image.getRGB(0, i * 16, 16, 16, null, 0, 16);
                        assertTrue(
                            Arrays.stream(frames[i])
                                .anyMatch(pixel -> (pixel >>> 24) == 0));
                        assertTrue(
                            Arrays.stream(frames[i])
                                .anyMatch(pixel -> (pixel >>> 24) != 0));
                    }
                    for (int i = 0; i < 4; i++) for (int j = i + 1; j < 4; j++) {
                        assertTrue(path, !Arrays.equals(frames[i], frames[j]));
                    }
                }
            }
        }
    }
}
