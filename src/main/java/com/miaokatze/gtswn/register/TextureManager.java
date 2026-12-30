// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.register;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.miaokatze.gtswn.config.Config;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.render.TextureFactory;

/**
 * 材质注册管理器
 * 统一管理模组内的所有材质资源，提供材质缓存、自定义图标定义以及资源路径创建功能。
 */
public class TextureManager {

    // --- 无线能量监视器材质图标 ---
    /** 无线能量监视器正面材质（红石信号关闭） */
    public static final IIconContainer TEX_WIRELESS_MONITOR_OFF = Textures.BlockIcons
        .custom("gtswn:Wireless_Energy_Monitor_OFF");
    /** 无线能量监视器正面材质（红石信号开启） */
    public static final IIconContainer TEX_WIRELESS_MONITOR_ON = Textures.BlockIcons
        .custom("gtswn:Wireless_Energy_Monitor_ON");

    // --- 无线覆盖板材质图标 ---
    /** 无线能量输入覆盖板材质 */
    public static final IIconContainer TEX_WIRELESS_CONNECTOR_INPUT = Textures.BlockIcons
        .custom("gtswn:covers/wireless_connector_input");
    /** 无线能量输出覆盖板材质 */
    public static final IIconContainer TEX_WIRELESS_CONNECTOR_OUTPUT = Textures.BlockIcons
        .custom("gtswn:covers/wireless_connector_output");
    public static final IIconContainer TEX_WIRELESS_CONNECTOR_INPUT_OLDPLUS = Textures.BlockIcons
        .custom("gtswn:covers/wireless_connector_input_oldplus");
    public static final IIconContainer TEX_WIRELESS_CONNECTOR_OUTPUT_OLDPLUS = Textures.BlockIcons
        .custom("gtswn:covers/wireless_connector_output_oldplus");

    public static final IIconContainer TEX_LINK_NODE_CLEAR = Textures.BlockIcons
        .custom("gtswn", "covers/link_node_clear");

    private static final Map<String, ITexture> textureCache = new ConcurrentHashMap<>();
    private static final Map<String, ITexture[]> LINK_NODE_COVERS = new HashMap<>();

    // Register both directions before GT stitches the block atlas. Minecraft owns the animation clock.
    static {
        registerCover("old", TEX_WIRELESS_CONNECTOR_INPUT, TEX_WIRELESS_CONNECTOR_OUTPUT);
        registerCover("oldplus", TEX_WIRELESS_CONNECTOR_INPUT_OLDPLUS, TEX_WIRELESS_CONNECTOR_OUTPUT_OLDPLUS);
        for (String material : Config.TAP_SPRITES) {
            registerCover(
                material,
                Textures.BlockIcons.custom("gtswn", "covers/" + material + "_energy"),
                Textures.BlockIcons.custom("gtswn", "covers/" + material + "_dynamo"));
        }
    }

    private static void registerCover(String material, IIconContainer energy, IIconContainer dynamo) {
        LINK_NODE_COVERS.put(material, new ITexture[] { TextureFactory.of(energy), TextureFactory.of(dynamo) });
    }

    /** High uses the registered transparent cover underneath its honeycomb mesh. */
    @SideOnly(Side.CLIENT)
    public static ITexture getLinkNodeCoverTexture(String material, boolean energy) {
        if (Config.HONEYCOMB.equals(material)) return null;
        ITexture[] faces = LINK_NODE_COVERS.get(material);
        if (faces == null) faces = LINK_NODE_COVERS.get("bolt");
        return faces[energy ? 0 : 1];
    }

    /** 获取或创建材质 */
    public static ITexture getOrCreateTexture(String name, IIconContainer icon) {
        return textureCache.computeIfAbsent(name, k -> TextureFactory.of(icon));
    }

    /** 从缓存中获取材质 */
    public static ITexture getTexture(String name) {
        return textureCache.get(name);
    }

    /**
     * 清空所有材质缓存
     * 通常在模组重载或测试时使用
     */
    public static void clearCache() {
        textureCache.clear();
    }
}
