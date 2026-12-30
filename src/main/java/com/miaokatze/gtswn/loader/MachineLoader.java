// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.loader;

import com.miaokatze.gtswn.register.RegistrationManager;
import com.miaokatze.gtswn.register.StandardMachineRegistrar;

/**
 * 机器加载器
 * 负责初始化并执行所有元机器实体 (MTE) 的注册逻辑。
 * 通过 RegistrationManager 统一管理注册流程，确保注册顺序可控。
 */
public class MachineLoader {

    /**
     * 初始化所有机器
     * 该方法应在模组预初始化 (PreInit) 或初始化 (Init) 阶段调用
     */
    public static void initMachines() {
        RegistrationManager manager = RegistrationManager.getInstance();

        // 创建单方块机器的注册器实例
        StandardMachineRegistrar standardMachineRegistrar = new StandardMachineRegistrar();
        manager.addRegistrar(standardMachineRegistrar::registerAll);

        // 统一执行所有已添加的注册任务
        manager.registerAll();
    }
}
