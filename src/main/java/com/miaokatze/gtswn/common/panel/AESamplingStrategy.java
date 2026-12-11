// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.panel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/** AE 采样策略（G4 = v1.7.14）：{@link AEMonitorController} 采样段的存量收集抽象。 */
public interface AESamplingStrategy {

    /** 收集全部被监视 key 的当前 AE 存量。 */
    Map<String, Long> collect(AEMonitorController.AEQuery query, List<ItemStack> items, List<FluidStack> fluids);

    /** 策略名（对账/降级日志用） */
    String name();

    /**
     * 逐 key 查询实现（现状路径封装）：每 key 一次 {@link AEMonitorController.AEQuery#itemAmount} /
     * {@link AEMonitorController.AEQuery#fluidAmount}（TE 内 findPrecise），putIfAbsent 保持
     * 同 aeKey 首个 stack 优先。
     */
    final class PerKey implements AESamplingStrategy {

        public static final PerKey INSTANCE = new PerKey();

        private PerKey() {}

        @Override
        public Map<String, Long> collect(AEMonitorController.AEQuery query, List<ItemStack> items,
            List<FluidStack> fluids) {
            Map<String, Long> result = new HashMap<>();
            for (ItemStack stack : items) {
                String key = AEMonitorController.aeKey(stack);
                if (key == null) continue;
                result.putIfAbsent(key, Long.valueOf(query.itemAmount(stack)));
            }
            for (FluidStack fluid : fluids) {
                String key = AEMonitorController.aeKey(fluid);
                if (key == null) continue;
                result.putIfAbsent(key, Long.valueOf(query.fluidAmount(fluid)));
            }
            return result;
        }

        @Override
        public String name() {
            return "per-key";
        }
    }

    /**
     * 批量实现（保留原策略类名）：经 {@link AEMonitorController.AEQuery#bulkAmounts} 每通道获取一次
     * storage list，再以原生 findPrecise 查询完整身份，未命中 key 以 0 计。
     */
    final class SingleIteration implements AESamplingStrategy {

        public static final SingleIteration INSTANCE = new SingleIteration();

        private SingleIteration() {}

        @Override
        public Map<String, Long> collect(AEMonitorController.AEQuery query, List<ItemStack> items,
            List<FluidStack> fluids) {
            return query.bulkAmounts(items, fluids);
        }

        @Override
        public String name() {
            return "single-iteration";
        }
    }
}
