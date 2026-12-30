// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import javax.imageio.ImageIO;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;

import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Bake the selected resource pack's port markings above the existing animated light array. */
@SideOnly(Side.CLIENT)
final class WirelessCapBankTopSprite extends TextureAtlasSprite {

    private static final String CASING = "capacitorBank";
    private static final ResourceLocation LIGHTS = new ResourceLocation(
        "gtswn",
        "textures/blocks/wireless_link_dynamo_front.png");

    private final String face;
    private final IIcon fallback;
    private boolean loaded;

    private WirelessCapBankTopSprite(String name, String face, IIcon fallback) {
        super(name);
        this.face = face;
        this.fallback = fallback;
    }

    static IIcon register(IIconRegister register, String face) {
        IIcon original = register.registerIcon("enderio:" + face);
        if (!(register instanceof TextureMap)) return original;
        TextureMap atlas = (TextureMap) register;
        String name = "gtswn:wireless_link_top_" + face.toLowerCase(Locale.ROOT);
        TextureAtlasSprite sprite = atlas.getTextureExtry(name);
        if (sprite == null) {
            sprite = new WirelessCapBankTopSprite(name, face, original);
            atlas.setTextureEntry(name, sprite);
        }
        return sprite;
    }

    static IIcon select(IIcon icon) {
        return icon instanceof WirelessCapBankTopSprite && !((WirelessCapBankTopSprite) icon).loaded
            ? ((WirelessCapBankTopSprite) icon).fallback
            : icon;
    }

    @Override
    public boolean hasCustomLoader(IResourceManager manager, ResourceLocation location) {
        return true;
    }

    @Override
    public boolean load(IResourceManager manager, ResourceLocation location) {
        loaded = false;
        try {
            IResource lights = manager.getResource(LIGHTS);
            BufferedImage strip = readImage(lights);
            BufferedImage casing = readNativeFace(manager, CASING);
            BufferedImage port = face.equals(CASING) ? null : readNativeFace(manager, face);
            BufferedImage image = compose(casing, port, strip);
            BufferedImage[] levels = new BufferedImage[32 - Integer.numberOfLeadingZeros(image.getWidth())];
            levels[0] = image;
            loadSprite(levels, (AnimationMetadataSection) lights.getMetadata("animation"), false);
            loaded = true;
            return false;
        } catch (IOException | RuntimeException ex) {
            FMLClientHandler.instance()
                .trackBrokenTexture(location, ex.getMessage());
            return true;
        }
    }

    private static BufferedImage readNativeFace(IResourceManager manager, String name) throws IOException {
        return readImage(manager.getResource(new ResourceLocation("enderio", "textures/blocks/" + name + ".png")));
    }

    private static BufferedImage readImage(IResource resource) throws IOException {
        try (InputStream stream = resource.getInputStream()) {
            BufferedImage image = ImageIO.read(stream);
            if (image == null) throw new IOException("Invalid capacitor bank texture");
            return image;
        }
    }

    static BufferedImage compose(BufferedImage casing, BufferedImage port, BufferedImage lights) {
        int frame = lights.getWidth();
        int frames = lights.getHeight() / frame;
        if (frames == 0 || lights.getHeight() % frame != 0) throw new IllegalArgumentException("Invalid light frames");
        int size = Math.max(frame, casing.getWidth());
        if (port != null) size = Math.max(size, port.getWidth());
        BufferedImage background = scaleFace(casing, size);
        BufferedImage markings = port == null ? null : scaleFace(port, size);
        if (markings != null) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (markings.getRGB(x, y) == background.getRGB(x, y)) markings.setRGB(x, y, 0);
                }
            }
        }
        BufferedImage result = new BufferedImage(size, Math.multiplyExact(size, frames), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (int i = 0; i < frames; i++) {
                int top = size * i;
                graphics.drawImage(background, 0, top, null);
                graphics.drawImage(lights, 0, top, size, top + size, 0, i * frame, frame, (i + 1) * frame, null);
                if (markings != null) graphics.drawImage(markings, 0, top, null);
            }
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static BufferedImage scaleFace(BufferedImage image, int size) {
        BufferedImage result = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int frame = image.getWidth();
            graphics.drawImage(image, 0, 0, size, size, 0, 0, frame, frame, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }
}
