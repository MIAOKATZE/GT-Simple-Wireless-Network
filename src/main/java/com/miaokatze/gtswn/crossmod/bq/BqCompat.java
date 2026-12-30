// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.bq;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.Loader;

/** BetterQuesting 可选集成探测类（任务注入 PoC）。 */
public final class BqCompat {

    /** BQ 是否已加载（preInit 探测结果） */
    private static boolean bqLoaded = false;

    private BqCompat() {}

    /**
     * preInit 探测 BQ 是否存在（使用 Forge {@link Loader#isModLoaded(String)}，不触发 BQ 类初始化；
     * 纯 JVM 测试环境中 {@code Loader.instance()} 不可用时安全降级为 false）。
     */
    public static void detect() {
        boolean loaded = false;
        try {
            if (Loader.instance() != null) {
                loaded = Loader.isModLoaded("betterquesting");
            }
        } catch (RuntimeException | LinkageError ignored) {
            loaded = false;
        }
        bqLoaded = loaded;
        if (bqLoaded) {
            GTSimpleWirelessNetwork.LOG.debug("[BQ] 检测到 BetterQuesting，任务注入集成启用");
        } else {
            GTSimpleWirelessNetwork.LOG.debug("[BQ] 未检测到 BetterQuesting，任务注入集成静默停用");
        }
    }

    /**
     * @return BQ 是否已加载（preInit 探测结果）
     */
    public static boolean isBqLoaded() {
        return bqLoaded;
    }
}
