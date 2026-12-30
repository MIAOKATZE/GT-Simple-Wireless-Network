// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine.base;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/** 监视器类机器基类 */
public abstract class MTEMonitor extends MetaTileEntity {

    // === 核心字段 ===

    /**
     * 机器拥有者的 UUID
     * <p>
     * 在 {@link #onFirstTick(IGregTechTileEntity)} 中自动初始化
     */
    protected UUID ownerUUID;

    /** 显示模式 */
    protected int displayMode = 0;

    /**
     * 机器显示名称（用于 Tooltip）
     */
    protected final String[] mDescriptionArray;

    // === 构造函数 ===

    /** ID 构造函数（注册时使用） */
    public MTEMonitor(int aID, String aName, String aNameRegional, String[] aDescription) {
        super(aID, aName, aNameRegional, 0); // 0 个物品槽
        this.mDescriptionArray = aDescription != null ? aDescription : new String[0];
    }

    /** 拷贝构造函数（{@link #newMetaEntity(IGregTechTileEntity)} 时使用） */
    public MTEMonitor(String aName, String[] aDescription) {
        super(aName, 0); // 0 个物品槽
        this.mDescriptionArray = aDescription != null ? aDescription : new String[0];
    }

    // === 必须实现的抽象方法 ===

    /** 创建新的机器实例（用于方块放置和克隆） */
    @Override
    public abstract IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity);

    // === 默认禁用系统（final 防止子类误用）===

    /**
     * 污染值（监视器不产生污染）
     *
     * @return 始终返回 0
     */
    public final int getPollution() {
        return 0;
    }

    /**
     * 是否允许电力输出（监视器不输出电力）
     *
     * @return 始终返回 false
     */
    public final boolean isEnetOutput() {
        return false;
    }

    /**
     * 是否允许电力输入（监视器不输入电力）
     *
     * @return 始终返回 false
     */
    public final boolean isEnetInput() {
        return false;
    }

    /**
     * 最大储能（监视器无内部储能）
     *
     * @return 始终返回 0
     */
    public final long maxEUStore() {
        return 0;
    }

    /**
     * 最大电力输入（监视器不接受电力输入）
     *
     * @return 始终返回 0
     */
    public final long maxEUInput() {
        return 0;
    }

    /**
     * 最大电力输出（监视器不输出电力）
     *
     * @return 始终返回 0
     */
    public final long maxEUOutput() {
        return 0;
    }

    // === 红石控制（可选覆盖）===

    /** 是否允许通用红石输出 */
    public boolean allowGeneralRedstoneOutput() {
        return false;
    }

    /** 获取通用红石信号强度 */
    public byte getGeneralRS(ForgeDirection side) {
        return 0;
    }

    /** 获取机器描述（Tooltip） */
    @Override
    public String[] getDescription() {
        return mDescriptionArray;
    }

    // === GUI 系统（可选覆盖）===

    /** 右键点击机器时打开 GUI */
    @Override
    public boolean onRightclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer) {
        if (aBaseMetaTileEntity.isClientSide()) {
            return true;
        }
        // 打开 GUI
        openGui(aPlayer);
        return true;
    }

    /** 启用 ModularUI 2 */
    @Override
    protected boolean useMui2() {
        return true;
    }

    /** 构建 ModularUI 2 主面板 */
    @Override
    public ModularPanel buildUI(PosGuiData guiData, PanelSyncManager syncManager, UISettings uiSettings) {
        // 默认空实现，子类按需覆盖
        return null;
    }

    // === 生命周期钩子 ===

    /** 首次 Tick 回调 */
    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);

        // 仅在服务端初始化 ownerUUID
        if (ownerUUID == null && aBaseMetaTileEntity.isServerSide()) {
            ownerUUID = aBaseMetaTileEntity.getOwnerUuid();
        }
    }

    // === NBT 数据持久化 ===

    /** 保存 NBT 数据 */
    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        // 保存拥有者 UUID
        if (ownerUUID != null) {
            aNBT.setString("ownerUUID", ownerUUID.toString());
        }

        // 保存显示模式
        aNBT.setInteger("displayMode", displayMode);
    }

    /** 加载 NBT 数据 */
    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        // 加载拥有者 UUID
        if (aNBT.hasKey("ownerUUID")) {
            try {
                ownerUUID = UUID.fromString(aNBT.getString("ownerUUID"));
            } catch (Exception e) {
                ownerUUID = null;
            }
        }

        // 加载显示模式（钳制到 [0, 2]）
        displayMode = Math.max(0, Math.min(2, aNBT.getInteger("displayMode")));
    }

    /** 初始化默认模式（包括机器朝向） */
    @Override
    public void initDefaultModes(NBTTagCompound aNBT) {
        // 监视器不需要特殊初始化，GT 框架会根据玩家朝向自动设置方块朝向
        // 这里保持空实现即可
    }

    /** 验证朝向是否合法 */
    @Override
    public boolean isFacingValid(ForgeDirection facing) {
        return facing != null && facing != ForgeDirection.UNKNOWN;
    }

    /** 获取 TileEntity 基础类型 */
    @Override
    public byte getTileEntityBaseType() {
        return 0;
    }

    // === 工具方法 ===

    /** 翻译文本（实例方法，可在非构造函数中使用） */
    protected String translate(String key, Object... args) {
        return StatCollector.translateToLocalFormatted(key, args);
    }

    /**
     * 获取拥有者 UUID
     *
     * @return 拥有者 UUID，未初始化时返回 null
     */
    protected UUID getOwnerUUID() {
        return ownerUUID;
    }

    /**
     * 获取显示模式
     *
     * @return 显示模式（0=常规计数，1=科学计数，2=千位计数）
     */
    protected int getDisplayMode() {
        return displayMode;
    }

    /** 设置显示模式 */
    protected void setDisplayMode(int mode) {
        this.displayMode = mode;
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().markDirty();
        }
    }
}
