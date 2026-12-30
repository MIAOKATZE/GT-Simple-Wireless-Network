// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.waila;

import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.parts.IPartHost;
import cpw.mods.fml.common.Optional;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.IWailaDataProvider;

/** 量子节点 WAILA 数据提供器（v1.6.2）。 */
@Optional.Interface(iface = "mcp.mobius.waila.api.IWailaDataProvider", modid = "Waila")
public class QuantumNodeWailaDataProvider implements IWailaDataProvider {

    /** 同步 NBT 键：桥接在线状态 */
    private static final String TAG_LINKED = "gtswn_qn_linked";

    @Override
    public List<String> getWailaBody(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        NBTTagCompound tag = accessor.getNBTData();
        // 同步数据未到位（如服务端无 NBT 提供器）时不追加任何行
        if (!tag.hasKey(TAG_LINKED)) {
            return currenttip;
        }
        if (accessor.getTileEntity() instanceof IPartHost host && !(host instanceof TileEntityNetworkQuantumNode)) {
            MovingObjectPosition hit = accessor.getPosition();
            if (hit == null || hit.hitVec == null
                || !(host.selectPart(
                    hit.hitVec.addVector(-hit.blockX, -hit.blockY, -hit.blockZ)).part instanceof QuantumNodePart)) {
                return currenttip;
            }
        }
        if (tag.getBoolean(TAG_LINKED)) {
            currenttip.add(StatCollector.translateToLocal("gtswn.waila.quantum_node.online"));
        } else {
            // v1.6.4 起离线不显示原因，原因由右键聊天提示提供
            currenttip.add(StatCollector.translateToLocal("gtswn.waila.quantum_node.offline"));
        }
        return currenttip;
    }

    @Override
    public NBTTagCompound getNBTData(EntityPlayerMP player, TileEntity te, NBTTagCompound tag, World world, int x,
        int y, int z) {
        TileEntityNetworkQuantumNode node = QuantumNodePart.find(te);
        if (node != null) {
            tag.setBoolean(TAG_LINKED, node.isLinked());
        }
        return tag;
    }

    @Override
    public ItemStack getWailaStack(IWailaDataAccessor accessor, IWailaConfigHandler config) {
        return null;
    }

    @Override
    public List<String> getWailaHead(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        return currenttip;
    }

    @Override
    public List<String> getWailaTail(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        return currenttip;
    }
}
