// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.awt.image.BufferedImage;
import java.io.InputStream;

import javax.imageio.ImageIO;

import org.junit.Test;

public class WirelessCapBankTopSpriteTest {

    @Test
    public void everyFrameKeepsThePortAboveTheLightsAndTheCasingUnderTheirTransparentMargin() throws Exception {
        BufferedImage casing = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        BufferedImage port = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                casing.setRGB(x, y, 0xff44515b);
                port.setRGB(x, y, 0xff44515b);
            }
        }
        port.setRGB(16, 16, 0xff3eda76);
        try (InputStream stream = getClass()
            .getResourceAsStream("/assets/gtswn/textures/blocks/wireless_link_dynamo_front.png")) {
            assertNotNull(stream);
            BufferedImage lights = ImageIO.read(stream);
            BufferedImage ordinary = WirelessCapBankTopSprite.compose(casing, null, lights);
            BufferedImage output = WirelessCapBankTopSprite.compose(casing, port, lights);
            assertEquals(32, output.getWidth());
            assertEquals(48 * 32, output.getHeight());
            for (int frame = 0; frame < 48; frame++) {
                int top = frame * 32;
                assertEquals(0xff44515b, output.getRGB(0, top));
                assertEquals(0xff3eda76, output.getRGB(16, top + 16));
                assertEquals(ordinary.getRGB(15, top + 16), output.getRGB(15, top + 16));
                assertEquals(lights.getRGB(7, frame * 16 + 8), output.getRGB(15, top + 16));
            }
        }
    }
}
