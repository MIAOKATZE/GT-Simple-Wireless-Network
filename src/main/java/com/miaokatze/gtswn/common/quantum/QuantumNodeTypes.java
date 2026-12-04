// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridHost;

/** Resolves the machine class AE indexes and the binding carried by a quantum center or relay. */
public final class QuantumNodeTypes {

    /** 已注册的量子节点类（tile 侧类加载期写入，主线程网格枚举只读；volatile 保守可见性） */
    private static volatile Class<? extends IGridHost> nodeClass = null;

    private QuantumNodeTypes() {}

    /** Only the central machine carries this binding. Side parts on the same tile have their own identity. */
    public static TileEntityNetworkQuantumNode core(IGridHost machine) {
        if (machine instanceof QuantumNodePart part) return part.quantumNode();
        return machine instanceof TileEntityNetworkQuantumNode legacy ? legacy : null;
    }

    static TileEntityNetworkQuantumNode owner(IGridHost machine) {
        return machine instanceof QuantumNodeBridgeRelay relay ? relay.owner() : core(machine);
    }

    /**
     * tile 侧节点类加载时注册。节点类在 {@code BlockRegistrar.registerTileEntity}
     * （preInit）即被加载，早于任何网格枚举（运行期主线程）。
     */
    public static void register(Class<? extends IGridHost> clazz) {
        nodeClass = clazz;
    }

    /** 已注册的量子节点类；未注册（理论不可达）返回 null，调用方按零节点处理 */
    public static Class<? extends IGridHost> nodeClass() {
        return nodeClass;
    }
}
