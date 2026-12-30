// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.device;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicGenerator;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.generators.MTELightningRod;
import gregtech.common.tileentities.generators.MTESolarGenerator;
import gregtech.common.tileentities.machines.multi.MTEDieselEngineLegacy;
import gregtech.common.tileentities.machines.multi.MTEExtremeCombustionEngine;
import gregtech.common.tileentities.machines.multi.MTELargeCombustionEngine;
import gregtech.common.tileentities.machines.multi.MTELargeNaquadahReactor;
import gregtech.common.tileentities.machines.multi.turbines.MTELargeTurbineBase;
import gregtech.common.tileentities.machines.multi.xlturbines.MTEXLTurbineBase;

/** 设备信息终端统一机器判别式（最小公共 helper；D1 三处调用点共用，避免判别式复制漂移）。 */
public final class DeviceMachineTypes {

    /** GTSR 巨型蒸汽轮机机组类（GTSR 未安装时为 null）；仅加载不初始化，避免早期类加载副作用。 */
    private static final Class<?> GTSR_MEGA_STEAM_TURBINE = lookupGtsrMegaSteamTurbine();

    /**
     * 发电白名单——精确 simple-name 包含集（12 项；路径均相对参考源码
     * {@code Source_Code_Reference_Collection\GT5-Unofficial-5.09.54.133\src\main\java}，
     * 行号为类声明行，逐一核实）。命中判发电仅指 powerType 方向，幅值仍走既有采集链。
     */
    private static final Set<String> GENERATOR_CLASS_NAMES = Collections.unmodifiableSet(
        new HashSet<>(
            Arrays.asList(
                // gregtech/common/tileentities/machines/multi/MTEUniversalChemicalFuelEngine.java:62
                // extends TTMultiblockBase；:231 setPowerFlow 写正 lEUt=发电
                "MTEUniversalChemicalFuelEngine",
                // goodgenerator/blocks/tileEntity/MTEUniversalChemicalFuelEngineLegacy.java:54
                "MTEUniversalChemicalFuelEngineLegacy",
                // goodgenerator/blocks/tileEntity/MTEMultiNqGeneratorLegacy.java:57
                "MTEMultiNqGeneratorLegacy",
                // gregtech/common/tileentities/machines/multi/MTELargeTurbineLegacy.java:64（abstract 基类）
                "MTELargeTurbineLegacy",
                // goodgenerator/blocks/tileEntity/base/MTELargeTurbineBaseLegacy.java:49（GG 大型涡轮 legacy 基类）
                "MTELargeTurbineBaseLegacy",
                // gtPlusPlus/xmod/gregtech/common/tileentities/machines/multi/production/turbines/
                // MTELargerTurbineBaseLegacy.java:62（GT++ 超大型涡轮 legacy 基类）
                "MTELargerTurbineBaseLegacy",
                // gregtech/common/tileentities/machines/multi/MTELargeNeutralizationEngine.java:77
                "MTELargeNeutralizationEngine",
                // gtPlusPlus/xmod/gregtech/common/tileentities/machines/multi/production/MTELargeRocketEngine.java:56
                "MTELargeRocketEngine",
                // gtPlusPlus/xmod/gregtech/common/tileentities/machines/multi/production/
                // MTELargeSemifluidGenerator.java:44
                "MTELargeSemifluidGenerator",
                // gtPlusPlus/xmod/gregtech/common/tileentities/machines/multi/production/MTENuclearReactor.java:65
                "MTENuclearReactor",
                // gtnhintergalactic/tile/multi/TileEntityDysonSwarm.java:65——extends TTMultiblockBase；权威值只在
                // :197 private long euPerTick（:276 按模组数×每模组功率×功率因子算，:547/:554 NBT 读写），
                // 入网经 :307-308 addEnergyOutput_EM(euPerTick, 1)，且全类不写 lEUt/mEUt ⇒ 符号层与词条
                // 幅值都取不到，幅值只能由 provider 字段链（DeviceSpecialPowerProvider）给
                "TileEntityDysonSwarm",
                // goodgenerator/blocks/tileEntity/AntimatterGenerator.java:63——已知非目标：该类只维护私有
                // euLastCycle（:73、:204、getter :330），无 lEUt/mEUt 记账 ⇒ 名称链只得 powerType 方向，
                // 幅值仍真双零（方向兜底按发电落 out）
                "AntimatterGenerator")));

    /** 发电白名单——精确 simple-name 排除集（12 项，优先级高于包含集，链上命中即判非发电）。 */
    private static final Set<String> EXCLUDED_GENERATOR_CLASS_NAMES = Collections.unmodifiableSet(
        new HashSet<>(
            Arrays.asList(
                // gregtech/common/tileentities/machines/multi/MTEWormholeGenerator.java:86——无 EU 记账
                "MTEWormholeGenerator",
                // goodgenerator/blocks/tileEntity/base/MTELargeFusionComputer.java:81——聚变控制器本身纯耗电：
                // 运行时权威 lEUt 由继承的 MTEExtendedPowerMultiBlockBase.java:108-113 setEnergyUsage 强制
                // 写为负（:241-242 只是 loadNBTData（:237 起、:239 注释 Migration code）的旧档符号迁移，
                // 不是产能时写负），:321 decreaseStoredEnergyUnits(-lEUt, true) 按需求功率扣能、
                // :561 面板键 gg.infodata.fusion.req 显示 formatNumber(-lEUt)「需求功率」，全类无 Dynamo
                // 仓与 addEnergyOutput；聚变的 EU 回报经等离子产物在别处兑现，不由本控制器入网。注：其
                // lEUt 为真实 EU 耗电量（负值）⇒ 结构闸门下负 lEUt 恒可信，真双零时符号层正确记入耗电腿
                "MTELargeFusionComputer",
                // tectech/thing/metaTileEntity/multi/bec/MTEBECGenerator.java:52——lEUt 负（耗电维持 BEC）
                "MTEBECGenerator",
                // kubatech/tileentity/gregtech/multiblock/MTEHighTempGasCooledReactor.java:99——lEUt 负
                "MTEHighTempGasCooledReactor",
                // bartworks/common/tileentities/multis/MTEThoriumHighTempReactor.java:69——lEUt 负
                "MTEThoriumHighTempReactor",
                // gtPlusPlus/xmod/gregtech/common/tileentities/automation/MTETesseractGenerator.java:39——输电装置
                "MTETesseractGenerator",
                // kekztech/common/tileentities/MTELapotronicSuperCapacitor.java:91——储能
                "MTELapotronicSuperCapacitor",
                // tectech/thing/metaTileEntity/multi/MTEActiveTransformer.java:55——输电
                "MTEActiveTransformer",
                // tectech/thing/metaTileEntity/multi/MTETeslaTower.java:103——输电
                "MTETeslaTower",
                // gtPlusPlus/xmod/gregtech/common/tileentities/machines/multi/storage/MTEPowerSubStation.java:85——配能
                "MTEPowerSubStation",
                // gregtech/common/tileentities/machines/multi/MTELargeBoiler.java:63——mEUt 为燃料消耗值非 EU
                "MTELargeBoiler",
                // gregtech/common/tileentities/machines/multi/MTEThermalBoiler.java:58——同 Boiler 族；且它是
                // MTEExtendedPowerMultiBlockBase 子类却把 lEUt 复用为「产汽量」（:168 蒸汽
                // amount/进度/2、:170 高压蒸汽 amount/进度、:180 无水时归 0），全类不写 EU ⇒
                // 除名链一票否决外，其正 lEUt 还会被 readEuFlow 的结构闸门（结构无动态仓 ⇒ 正长功率
                // 不采信，见类注释）清零；同族的 MTEThermalBoilerLegacy / MTELargeBoilerBase 与
                // MTEAdvHeatExchanger 同样由该结构闸门拦下，不再依赖名称名单
                "MTEThermalBoiler")));

    /** 名称链上溯深度上限：防御异常类层级/生成代理导致无上溯终止；正常 GT MTE 链远浅于此值。 */
    private static final int NAME_CHAIN_MAX_DEPTH = 32;

    private DeviceMachineTypes() {}

    private static Class<?> lookupGtsrMegaSteamTurbine() {
        try {
            return Class.forName(
                "com.miaokatze.gtsr.common.machine.MTEMegaSteamTurbineArray",
                false,
                DeviceMachineTypes.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    /** D1 工作机器判别式（绑定 / 放置登记 / 采样自愈 / 世界扫描统一口径）： */
    public static boolean isWorkingMachine(IMetaTileEntity mte) {
        return mte instanceof MTEBasicMachine || mte instanceof MTEMultiBlockBase
            || mte instanceof MTEBasicGenerator
            || mte instanceof MTESolarGenerator
            || mte instanceof MTELightningRod
            || DeviceDefaultRecognitionPolicy.isPassiveFacility(mte);
    }

    /** 发电分类谓词（powerType=1）：发电常规机 / 太阳能 / 避雷针 / 大型涡轮 / XL 涡轮 / */
    public static boolean isGeneratorMachine(IMetaTileEntity mte) {
        return mte instanceof MTEBasicGenerator || mte instanceof MTESolarGenerator
            || mte instanceof MTELightningRod
            || mte instanceof MTELargeTurbineBase
            || mte instanceof MTEXLTurbineBase
            || mte instanceof MTELargeNaquadahReactor
            || mte instanceof MTELargeCombustionEngine
            || mte instanceof MTEExtremeCombustionEngine
            || mte instanceof MTEDieselEngineLegacy
            || (GTSR_MEGA_STEAM_TURBINE != null && GTSR_MEGA_STEAM_TURBINE.isInstance(mte))
            || (mte != null && nameChainHitsGenerator(mte.getClass()));
    }

    /** 名称链谓词（package-private 仅供 {@code DeviceGeneratorNameChainTest} 以纯 JVM 桩类 */
    static boolean nameChainHitsGenerator(Class<?> clazz) {
        return nameChainHitsAnyName(clazz, GENERATOR_CLASS_NAMES)
            && !nameChainHitsAnyName(clazz, EXCLUDED_GENERATOR_CLASS_NAMES);
    }

    /** 名称链遍历唯一实现（private）：从 {@code clazz} 起沿 {@code getSuperclass()} 上溯，逐段 */
    private static boolean nameChainHitsAnyName(Class<?> clazz, Set<String> names) {
        int depth = 0;
        for (Class<?> c = clazz; c != null && depth < NAME_CHAIN_MAX_DEPTH; c = c.getSuperclass(), depth++) {
            if (names.contains(c.getSimpleName())) {
                return true;
            }
        }
        return false;
    }
}
