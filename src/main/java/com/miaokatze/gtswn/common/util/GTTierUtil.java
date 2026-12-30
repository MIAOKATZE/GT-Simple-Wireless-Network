// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import gregtech.api.enums.GTValues;

/** GT 电压等级工具类 */
public class GTTierUtil {

    /**
     * GT 电压等级名称
     */
    public static final String[] TIER_NAMES = { "ULV", "LV", "MV", "HV", "EV", "IV", "LuV", "ZPM", "UV", "UHV", "UEV",
        "UIV", "UMV", "UXV", "MAX" };

    /**
     * GT5U 电压等级格式色，保留原生下划线、粗体等高等级修饰。
     */
    public static final String[] TIER_COLORS = java.util.Arrays.copyOf(GTValues.TIER_COLORS, TIER_NAMES.length);

    /** Standard Minecraft text RGB for a GT tier; unknown tiers have no voltage tint. */
    public static int tierRgb(int tier) {
        if (tier < 0 || tier >= TIER_COLORS.length) return -1;
        String formatting = TIER_COLORS[tier];
        for (int i = 0; i + 1 < formatting.length(); i++) {
            if (formatting.charAt(i) != '§') continue;
            int code = Character.digit(formatting.charAt(++i), 16);
            if (code < 0) continue;
            int bright = (code >> 3 & 1) * 85;
            int red = (code >> 2 & 1) * 170 + bright;
            int green = (code >> 1 & 1) * 170 + bright;
            int blue = (code & 1) * 170 + bright;
            if (code == 6) red += 85;
            return red << 16 | green << 8 | blue;
        }
        return -1;
    }

    /** 获取 EU/t 对应的 GT 电压等级索引 */
    public static int getGTTier(double euPerTick) {
        double absEU = Math.abs(euPerTick);
        int tier = 0;
        for (int i = 0; i < TIER_NAMES.length; i++) {
            if (absEU < GTValues.V[i] * 5) {
                tier = i;
                break;
            }
            if (i == TIER_NAMES.length - 1) {
                tier = i;
            }
        }

        // B2-07：amperage 保持 double——(int) 强转在 absEU ≥ 4.6×10^18 EU/t 时会回绕成负数，
        // 令「amperage > 4」过载升级误判为不过载；此处仅参与比较，无显示语义
        double amperage = Math.ceil(absEU / GTValues.V[tier]);
        if (amperage > 4 && tier < TIER_NAMES.length - 1) {
            tier++;
            amperage = Math.ceil(absEU / GTValues.V[tier]);
            while (amperage > 4 && tier < TIER_NAMES.length - 1) {
                tier++;
                amperage = Math.ceil(absEU / GTValues.V[tier]);
            }
        }
        return tier;
    }

    /** 将 EU/t 转换为 GT 的电流+电压等级格式（统一方法的整数调用侧薄委托）。 */
    public static String formatGTPower(double euPerTick) {
        return formatGTPowerDecimal(Math.abs(euPerTick));
    }

    /** 将 EU/t 转换为 GT 的电流+电压等级格式（「电流*电压」统一格式化方法）。 */
    public static String formatGTPowerDecimal(double euPerTick) {
        int tier = getGTTier(euPerTick);
        double voltage = GTValues.V[tier];
        double absEU = Math.abs(euPerTick);
        // MAX 档无更高级可升：电流不封顶，按真实比值继续增大（仍保留 1 位小数）
        double amp = absEU / voltage;
        // 四舍五入保留 1 位小数（先乘 10 取整再除回，防二进制浮点 String.format 边界抖动）
        double rounded = Math.round(amp * 10.0D) / 10.0D;
        String color = TIER_COLORS[tier];
        String tierName = TIER_NAMES[tier];
        String sign = euPerTick < 0.0D ? "-" : "";
        return color + sign + String.format(java.util.Locale.ROOT, "%.1f", rounded) + "A " + tierName;
    }
}
