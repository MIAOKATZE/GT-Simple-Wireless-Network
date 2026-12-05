// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.client.testworld.WirelessStorageClientScenario.check;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.miaokatze.gtswn.common.storage.WirelessStorageStatus;
import com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute;
import com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.Step;
import com.miaokatze.gtswn.crossmod.ae2.storage.WirelessEnergyCellFace;
import com.miaokatze.gtswn.crossmod.enderio.storage.WirelessCapBankBlock;

import appeng.api.implementations.items.IAEItemPowerStorage;
import cofh.api.energy.IEnergyContainerItem;
import crazypants.enderio.machine.capbank.TileCapBank;

/** Captures the real world and Forge inventory render at the same animation time and charge. */
final class WirelessStorageTopCheck {

    private final Map<String, Object> result = new LinkedHashMap<>();
    private String drawn = "";

    static int slot(Step step) {
        if (step.x() == WirelessStorageClientRoute.DENSE) return 7;
        return step.x() == WirelessStorageClientRoute.AE ? 1 : step.x() == WirelessStorageClientRoute.BANK ? 2 : 3;
    }

    boolean placed(Minecraft mc, Step step) {
        TileEntity tile = mc.theWorld.getTileEntity(step.x(), step.y() + 1, step.z());
        return tile instanceof WirelessStorageStatus storage && storage.wirelessStored()
            .doubleValue() == 0;
    }

    boolean inspect(Minecraft mc, Step step) throws Exception {
        if (result.containsKey(step.name())) return true;
        ItemStack stack = mc.thePlayer.inventory.mainInventory[slot(step)];
        TileEntity tile = mc.theWorld.getTileEntity(step.x(), step.y(), step.z());
        if (stack == null || !(tile instanceof WirelessStorageStatus status)) return false;
        Block block = mc.theWorld.getBlock(step.x(), step.y(), step.z());
        check(Block.getBlockFromItem(stack.getItem()) == block, "Wrong item/world block pair");
        boolean cell = stack.getItem() instanceof IAEItemPowerStorage;
        double itemEnergy = cell ? ((IAEItemPowerStorage) stack.getItem()).getAECurrentPower(stack)
            : ((IEnergyContainerItem) stack.getItem()).getEnergyStored(stack);
        check(
            itemEnergy == 0 && status.wirelessStored()
                .doubleValue() == itemEnergy,
            "Mismatched item/world charge");
        TextureAtlasSprite lights = mc.getTextureMapBlocks()
            .getAtlasSprite("gtswn:wireless_link_dynamo_front");
        TextureAtlasSprite worldSprite, itemSprite;
        String mode = "NONE";
        boolean special = "port".equals(step.action());
        if (cell) {
            worldSprite = itemSprite = (TextureAtlasSprite) ((WirelessEnergyCellFace) block).topOverlay();
            check(worldSprite == lights, "AE top does not use the registered dynamo sprite");
        } else {
            TileCapBank bank = (TileCapBank) tile;
            mode = bank.getIoMode(ForgeDirection.UP)
                .name();
            String expected = special ? step.name()
                .endsWith("output") ? "PUSH" : "DISABLED" : "NONE";
            if (!expected.equals(mode)) return false;
            worldSprite = (TextureAtlasSprite) block.getIcon(mc.theWorld, step.x(), step.y(), step.z(), 1);
            itemSprite = (TextureAtlasSprite) ((WirelessCapBankBlock) block).getItemTop(stack);
            check(itemSprite == block.getIcon(1, stack.getItemDamage()), "Empty stock item has a configured port");
            check(
                special != (worldSprite == itemSprite),
                "Item and world top selection disagree with port mode " + mode);
        }
        check(
            lights.hasAnimationMetadata() && worldSprite.hasAnimationMetadata()
                && itemSprite.hasAnimationMetadata()
                && lights.getFrameCount() == 48
                && worldSprite.getFrameCount() == 48
                && itemSprite.getFrameCount() == 48,
            "Unanimated original or selected sprite " + worldSprite.getIconName());
        int checked = checkFrames(lights, itemSprite);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("item", stack.getDisplayName());
        info.put("worldStored", status.wirelessStored());
        info.put("itemStored", itemEnergy);
        info.put("nativeTopMode", mode);
        info.put("worldSprite", worldSprite.getIconName());
        info.put("itemSprite", itemSprite.getIconName());
        info.put("sameAtlasEntry", itemSprite == worldSprite);
        info.put("opaqueLightPixelsMatchedAcross48Frames", checked);
        result.put(step.name(), info);
        return true;
    }

    private static int checkFrames(TextureAtlasSprite source, TextureAtlasSprite item) {
        int n = source.getIconWidth(), dst = item.getIconWidth(), count = 0;
        check(n == 16 && dst >= n && dst % n == 0, "Unexpected top sprite dimensions " + n + "/" + dst);
        for (int f = 0; f < 48; f++) {
            int[] raw = source.getFrameTextureData(f)[0];
            int[] actual = item.getFrameTextureData(f)[0];
            for (int y = 0; y < dst; y++) for (int x = 0; x < dst; x++) {
                int pixel = raw[y * n / dst * n + x * n / dst];
                if (pixel >>> 24 != 255) continue;
                check(actual[y * dst + x] == pixel, "Lamp texel differs in actual atlas frame " + f);
                count++;
            }
        }
        check(count >= 48 * 192, "Lamp comparison did not cover the complete strip");
        return count;
    }

    boolean hasComparison(Step step) {
        return result.containsKey(step.name());
    }

    boolean drewItem(Step step) {
        return drawn.equals(step.name());
    }

    Map<String, Object> evidence() {
        return result;
    }

    void drawItem(Minecraft mc, Step step) {
        ItemStack stack = mc.thePlayer.inventory.mainInventory[slot(step)];
        if (stack == null) return;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            int w = Math.max(90, mc.fontRenderer.getStringWidth(stack.getDisplayName()) + 14);
            Gui.drawRect(6, 6, 6 + w, 100, 0xc91a1921);
            mc.fontRenderer.drawStringWithShadow(stack.getDisplayName(), 12, 12, 0xffffff);
            mc.fontRenderer
                .drawStringWithShadow(slot(step) == 1 || slot(step) == 7 ? "0 AE" : "0 RF", 12, 83, 0xffffff);
            GL11.glTranslatef(14, 27, 0);
            GL11.glScalef(3, 3, 1);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            RenderHelper.enableGUIStandardItemLighting();
            RenderItem.getInstance()
                .renderItemAndEffectIntoGUI(mc.fontRenderer, mc.getTextureManager(), stack, 0, 0);
            drawn = step.name();
        } finally {
            RenderHelper.disableStandardItemLighting();
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
