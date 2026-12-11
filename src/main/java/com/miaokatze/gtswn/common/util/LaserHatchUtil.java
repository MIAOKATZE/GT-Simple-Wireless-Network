// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.S2FPacketSetSlot;
import net.minecraft.tileentity.TileEntity;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.MetaTileEntityIDs;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;

/** 激光仓工具类 */
public class LaserHatchUtil {

    /** 判断 MTE 是否为激光仓（激光源仓/激光靶仓） */
    public static boolean isLaserHatch(IMetaTileEntity mte) {
        return mte instanceof MTEHatch hatch && hatch.getConnectionType() == MTEHatch.ConnectionType.LASER;
    }

    /** 判断方块实体是否为激光仓 */
    public static boolean isLaserHatch(TileEntity te) {
        if (!(te instanceof IGregTechTileEntity gtTe)) return false;
        return isLaserHatch(gtTe.getMetaTileEntity());
    }

    /** 读取激光仓专属电压：源仓 maxEUOutput()=V[mTier]、靶仓 maxEUInput()=V[mTier]，恒非零 */
    public static long getLaserVoltage(IMetaTileEntity mte) {
        MetaTileEntity hatch = (MetaTileEntity) mte;
        long v = hatch.maxEUOutput();
        return v > 0 ? v : hatch.maxEUInput();
    }

    /** 读取激光仓专属安培：源仓 maxAmperesOut()=Amperes、靶仓 maxAmperesIn()=Amperes+(Amperes>>2) */
    public static long getLaserAmperage(IMetaTileEntity mte) {
        MetaTileEntity hatch = (MetaTileEntity) mte;
        long a = hatch.maxAmperesOut();
        return a > 1 ? a : hatch.maxAmperesIn();
    }

    /** 获取激光真空管物品栈（机器方块 sBlockMachines + meta LaserVacuumPipe.ID，与 MetaTileEntity.getStackForm 同构造） */
    public static ItemStack getLaserPipeItemStack() {
        return new ItemStack(GregTechAPI.sBlockMachines, 1, MetaTileEntityIDs.LaserVacuumPipe.ID);
    }

}
