// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.items;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_EnergyWireless;
import com.miaokatze.gtswn.common.covers.WirelessNodeRegistry;
import com.miaokatze.gtswn.common.device.DeviceLinkTargets;
import com.miaokatze.gtswn.common.gui.TerminalSupplyStore;
import com.miaokatze.gtswn.common.util.AnimationQualityHints;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.gtswn.common.util.LaserHatchUtil;
import com.miaokatze.gtswn.common.util.LinkLossTooltip;

import appeng.api.features.IWirelessTermHandler;
import appeng.api.util.IConfigManager;
import appeng.util.ConfigManager;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.covers.CoverPlacer;
import gregtech.api.covers.CoverRegistry;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IBasicEnergyContainer;
import gregtech.api.interfaces.tileentity.ICoverable;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicBatteryBuffer;
import gregtech.api.util.GTUtility;
import gregtech.common.covers.Cover;

/**
 * 无线网络链路终端
 * <p>
 * 一个便携式的无线网络分接设备，允许玩家将任意能量容器连接到GT无线网络。
 * 功能特性：
 * - 右键空气：切换手持模式（能源/动力），更新材质
 * - Alt + 右击空气：打开终端容器界面
 * - Alt + Shift + 对空气长按右键 1 秒：蓄力扫描节点，穿墙显示 15 秒
 * - 右键能量容器：赋予或取消无线连接状态
 * - Shift + 右键能量容器：切换输入/输出模式
 * - 自动读取目标能量容器的电压等级
 */
@cpw.mods.fml.common.Optional.InterfaceList({
    @cpw.mods.fml.common.Optional.Interface(iface = "baubles.api.IBauble", modid = "Baubles"),
    @cpw.mods.fml.common.Optional.Interface(iface = "baubles.api.expanded.IBaubleExpanded", modid = "Baubles") })
public class WirelessEnergyTap extends Item
    implements baubles.api.IBauble, baubles.api.expanded.IBaubleExpanded, IWirelessTermHandler {

    @Override
    public void onUpdate(ItemStack stack, World world, net.minecraft.entity.Entity entity, int slot, boolean held) {
        com.miaokatze.gtswn.common.baubles.TerminalAcquisitionHint.observe(stack, entity);
    }

    /** 仅供社区按类型识别，不接管 AE 无线终端。 */
    @Override
    public boolean canHandle(ItemStack stack) {
        return false;
    }

    /** 不提供 AE 能源判定。 */
    @Override
    public boolean hasPower(EntityPlayer player, double amount, ItemStack stack) {
        return false;
    }

    /** 不消耗 AE 能源。 */
    @Override
    public boolean usePower(EntityPlayer player, double amount, ItemStack stack) {
        return false;
    }

    /** 每次返回独立空配置，不关联终端 NBT。 */
    @Override
    public IConfigManager getConfigManager(ItemStack stack) {
        return new ConfigManager((manager, settingName, newValue) -> {});
    }

    /** 此终端不保存 AE 配对密钥。 */
    @Override
    public String getEncryptionKey(ItemStack stack) {
        return "";
    }

    /** 此终端忽略 AE 配对写入。 */
    @Override
    public void setEncryptionKey(ItemStack stack, String key, String name) {}

    /** NBT 键名：存储当前输出模式(true=动力, false=能源) */
    private static final String NBT_OUTPUT_MODE = "OutputMode";

    /** NBT 键名：绑定提示已显示次数(达到上限后不再提示) / Bind notify count (stops after reaching max) */
    private static final String NBT_BIND_NOTIFY_COUNT = "BindNotifyCount";

    /** 绑定提示最大显示次数 / Max bind notify times */
    private static final int MAX_BIND_NOTIFY = 10;

    /** 两个材质图标 */
    private net.minecraft.util.IIcon[] icons = new net.minecraft.util.IIcon[2];

    /**
     * 构造函数：初始化无线网络链路终端的基础属性
     */
    public WirelessEnergyTap() {
        super();
        // 设置未本地化名称 (Unlocalized Name)，用于关联语言文件
        setUnlocalizedName("wirelessEnergyTap");
        // 默认材质由 registerIcons + getIconFromDamage 处理，无需在此 setTextureName（v1.2.1 移除冗余调用）
        // 设置创造模式标签页
        setCreativeTab(CreativeTabs.tabMisc);
        // 设置最大堆叠数量为 1
        setMaxStackSize(1);
        // 允许显示 tooltip
        setHasSubtypes(true);
    }

    @Override
    public EnumAction getItemUseAction(ItemStack stack) {
        return EnumAction.bow;
    }

    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return 72000;
    }

    /** 确保 ItemStack 的 NBT 标签已创建 */
    private void ensureNBT(ItemStack aStack) {
        if (aStack.stackTagCompound == null) {
            aStack.stackTagCompound = new NBTTagCompound();
        }
    }

    /** First use, dimension changes, rollback and old NBT establish a fresh four-tick cooldown. */
    private boolean canTrigger(ItemStack aStack, World world) {
        ensureNBT(aStack);
        return WirelessTapCooldown
            .consume(aStack.stackTagCompound, world.getTotalWorldTime(), world.provider.dimensionId);
    }

    /**
     * 显形冷却消费入口（公共）：语义与 {@link #canTrigger} 完全一致（4 tick 冷却检查 + LastUseTime 更新），
     * 供网络层 {@code NodeRevealRequestQueue} 主线程 drain 消费节点显形请求。
     * Consume the reveal cooldown (public): same semantics as canTrigger, for NodeRevealRequestQueue.
     *
     * @param player 请求玩家（取其当前手持物品栈参与冷却 NBT 读写）
     * @return 冷却已消耗（本次允许触发）返回 true；仍在冷却或未手持本物品返回 false
     */
    public boolean tryConsumeRevealCooldown(EntityPlayer player) {
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null || held.getItem() != this) {
            return false;
        }
        return canTrigger(held, player.worldObj);
    }

    /** Explicit accessory source after the server has consumed its wheel click receipt. */
    public boolean tryConsumeRevealCooldown(EntityPlayer player, ItemStack stack) {
        if (player == null || player.worldObj == null
            || player.worldObj.isRemote
            || stack == null
            || stack.getItem() != this
            || stack.stackSize != 1) return false;
        for (ItemStack accessory : com.miaokatze.gtswn.common.baubles.TerminalBaubles.terminals(player))
            if (accessory == stack) return canTrigger(stack, player.worldObj);
        return false;
    }

    /**
     * 获取当前输出模式
     */
    private boolean getOutputMode(ItemStack aStack) {
        ensureNBT(aStack);
        return aStack.stackTagCompound.getBoolean(NBT_OUTPUT_MODE);
    }

    /**
     * 静态方法：获取物品的输出模式（供客户端渲染器等外部调用）
     * <p>
     * 返回 true = 动力模式（紫色辅助线），false = 能源模式（黄色辅助线）。
     * 不修改 NBT，仅读取。
     *
     * @param stack 物品栈
     * @return 是否为动力模式
     */
    public static boolean getOutputModeStatic(ItemStack stack) {
        if (stack == null || stack.stackTagCompound == null) {
            return false; // 默认能源模式
        }
        return stack.stackTagCompound.getBoolean("OutputMode");
    }

    /**
     * 切换输出模式
     */
    private boolean toggleOutputMode(ItemStack aStack) {
        ensureNBT(aStack);
        boolean current = aStack.stackTagCompound.getBoolean(NBT_OUTPUT_MODE);
        boolean newMode = !current;
        aStack.stackTagCompound.setBoolean(NBT_OUTPUT_MODE, newMode);
        return newMode;
    }

    /**
     * 绑定成功后提示玩家:覆盖板绑定的是机器拥有者的电网,请确认团队已共享电网。
     * 前 MAX_BIND_NOTIFY 次显示,之后不再提示。计数写入链路终端 NBT。
     * Notify player after successful bind: cover binds to machine owner's grid, confirm team shared grid.
     * Shown first MAX_BIND_NOTIFY times, then suppressed. Count stored in tap NBT.
     */
    private void notifyBindOwner(ItemStack stack, List<IChatComponent> messages) {
        ensureNBT(stack);
        int count = stack.stackTagCompound.getInteger(NBT_BIND_NOTIFY_COUNT);
        if (count >= MAX_BIND_NOTIFY) return;
        int remaining = MAX_BIND_NOTIFY - count;
        String msg = String.format(StatCollector.translateToLocal("gtswn.chat.tap.bind_notify"), remaining);
        messages.add(new ChatComponentText(msg));
        stack.stackTagCompound.setInteger(NBT_BIND_NOTIFY_COUNT, count + 1);
    }

    /**
     * 检查指定的覆盖板是否是我们的GTswn覆盖板
     */
    public static boolean isOurGTswnCover(ItemStack coverStack) {
        if (coverStack == null || coverStack.getItem() == null) {
            return false;
        }
        Item item = coverStack.getItem();
        return item instanceof GTSwnCoverEnergyWireless || item instanceof GTSwnCoverDynamoWireless;
    }

    /**
     * 处理机器交互的逻辑（公共方法）
     */
    private void handleMachineInteraction(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        int side, float hitX, float hitY, float hitZ) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IBasicEnergyContainer)) {
            player.addChatMessage(
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.not_energy_container")));
            return;
        }

        IBasicEnergyContainer container = (IBasicEnergyContainer) te;

        // 激光仓检测：激光源仓/靶仓的 getOutputVoltage 被 isEnetOutput=false 门控为 0，需直读仓专属 V/A
        // Laser hatch: isEnetOutput=false gates getOutputVoltage to 0, read hatch-specific V/A directly
        IMetaTileEntity laserMte = (te instanceof IGregTechTileEntity igte) ? igte.getMetaTileEntity() : null;
        if (!DeviceLinkTargets.acceptsLinkNodes(laserMte)) {
            player.addChatMessage(new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.link_dynamo")));
            return;
        }
        boolean laserHatch = laserMte != null && LaserHatchUtil.isLaserHatch(laserMte);

        // === 首先检查：整个机器是否有我们的GTswn覆盖板 ===
        if (te instanceof ICoverable) {
            ICoverable coverable = (ICoverable) te;
            // 使用 GT 工具同款九宫格换算：点击面中心=原面，边中=相邻面，角=对侧面
            // 使链路终端支持像 GT 扳手/覆盖板工具一样通过方块边角向其他面放置覆盖板
            ForgeDirection targetSide = GTUtility
                .determineWrenchingSide(ForgeDirection.getOrientation(side), hitX, hitY, hitZ);

            // 检查所有面是否有我们的覆盖板
            boolean hasOurCover = false;
            ForgeDirection coverSide = null;
            ItemStack foundCover = null;
            for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
                ItemStack coverItem = coverable.getCoverItemAtSide(dir);
                if (isOurGTswnCover(coverItem)) {
                    hasOurCover = true;
                    coverSide = dir;
                    foundCover = coverItem;
                    break;
                }
            }

            // === 如果有我们的覆盖板，移除它 ===
            if (hasOurCover) {
                ItemStack removed = coverable.detachCover(coverSide);
                // D3 兜底自愈：拆下成功即出册（幂等，坐标未册时无效果），防覆盖板被绕过终端移除后索引残留
                WirelessNodeRegistry.get(world)
                    .unregister(world, x, y, z);
                player.addChatMessage(
                    new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.unlink_success")));
                if (removed != null) {
                    player.addChatMessage(
                        new ChatComponentText(
                            StatCollector.translateToLocal("gtswn.chat.tap.cover_item") + removed.getDisplayName()));
                }
                return;
            }

            // === 如果没有我们的覆盖板，继续检测参数，然后附着 ===

            // === 目标面已有外来覆盖板时终止附着，防止挤掉原有覆盖板 ===
            // 本 mod 覆盖板已在上方分支被移除，能走到这里说明 targetSide 上的覆盖板必为外来覆盖板
            // 必须检测 targetSide（九宫格换算的预计附加面）而非原始 side，与下方 placeCover 严格同面
            installCover(
                stack,
                player,
                world,
                x,
                y,
                z,
                coverable,
                container,
                laserMte,
                targetSide,
                getOutputMode(stack),
                true);
        } else {
            player.addChatMessage(
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.no_cover_support")));
        }
    }

    private void installCover(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        ICoverable coverable, IBasicEnergyContainer container, IMetaTileEntity laserMte, ForgeDirection targetSide,
        boolean outputMode, boolean notify) {
        boolean laserHatch = laserMte != null && LaserHatchUtil.isLaserHatch(laserMte);
        if (coverable.hasCoverAtSide(targetSide)) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cover_exists")));
            return;
        }

        // 1. 检查是否有电容
        long capacity = container.getEUCapacity();
        if (capacity <= 0) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.no_capacity")));
            return;
        }

        // 获取当前输出模式

        if (outputMode) {
            // === 动力模式:虚拟导线,读取机器输出 V/A 取电 ===
            // Dynamo cover reads machine output V/A per tick, drains into capacity buffer
            attachDynamoCoverForFullTake(stack, player, world, x, y, z, coverable, targetSide, notify);
            return;
        }

        // === 能源模式:读取电压/安培,输出检测信息 ===
        // 2. 获取电压
        long voltage = container.getInputVoltage();
        if (voltage <= 0) {
            // 尝试获取输出电压作为备份
            voltage = container.getOutputVoltage();
        }

        // 激光仓专属电压（源仓=maxEUOutput()、靶仓=maxEUInput()，均 V[mTier] 恒非零）
        if (laserHatch) {
            voltage = LaserHatchUtil.getLaserVoltage(laserMte);
        }

        if (voltage <= 0) {
            message(player, notify, new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.no_voltage")));
            return;
        }

        // 3. 获取安培；电池箱按槽位容量；其余机器实测 ≤ 1（等级不匹配等）兜底 3A，不抬升实测值
        long amperage = container.getInputAmperage();

        // 电池箱安培按槽位容量 = 槽数×1，最小 2A，与已放入电池数无关 / Battery buffer amperage = slots × 1, minimum 2A, regardless of
        // inserted cells
        if (laserMte instanceof MTEBasicBatteryBuffer batteryBuffer) {
            amperage = Math.max(batteryBuffer.getSizeInventory(), 2);
        }

        if (amperage <= 1) {
            amperage = 3;
        }

        // 激光仓专属安培（源仓=maxAmperesOut()、靶仓=maxAmperesIn()，恒>1，3A 兜底不生效）
        if (laserHatch) {
            amperage = LaserHatchUtil.getLaserAmperage(laserMte);
        }

        // 4. 计算电容量 = 电压 × 安培 × 800 tick
        // Calculate cover capacity = voltage × amperage × 800 ticks
        // SWN-BUG-06+SWN-OPT-17：公式收敛至 CoverMaths.bufferCapacity 单源（与能源覆盖板实配共享）
        long coverCapacity = CoverMaths.bufferCapacity(voltage, amperage);

        // 5. 输出检测信息到聊天
        message(
            player,
            notify,
            new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.machine_detected")));
        message(
            player,
            notify,
            new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.capacity") + capacity + " EU"));
        message(
            player,
            notify,
            new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.voltage") + voltage + " EU/t"));
        message(
            player,
            notify,
            new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.amperage") + amperage + " A"));
        message(
            player,
            notify,
            new ChatComponentText(
                StatCollector.translateToLocal("gtswn.chat.tap.cover_capacity") + coverCapacity + " EU"));

        // === 准备附着我们的覆盖板（能源模式） ===
        ItemStack coverStack = GTSWNItemList.GTswn_Cover_Energy_Wireless.get(1);

        if (coverStack != null) {
            // 1. 获取CoverPlacer
            CoverPlacer placer = CoverRegistry.getCoverPlacer(coverStack);

            // 2. 检查是否可以放置
            if (!placer.isCoverPlaceable(targetSide, coverStack, coverable)) {
                message(
                    player,
                    notify,
                    new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cannot_place_cover")));
                return;
            }

            int suppliesBefore = TerminalSupplyStore.count(player, TerminalSupplyStore.Kind.TUBE);
            // 生存模式激光仓绑定消耗 1 根真空管；创造模式无需持有或消耗。
            if (laserHatch && !player.capabilities.isCreativeMode
                && !TerminalSupplyStore.consume(player, TerminalSupplyStore.Kind.TUBE)) {
                message(
                    player,
                    notify,
                    new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.laser_missing_pipe")));
                return;
            }
            if (laserHatch && !player.capabilities.isCreativeMode) {
                message(
                    player,
                    notify,
                    new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.laser_consumed")));
            }

            // 3. 使用CoverPlacer放置
            String modeText = StatCollector.translateToLocal("gtswn.chat.tap.mode_energy");
            message(
                player,
                notify,
                new ChatComponentText(
                    StatCollector.translateToLocal("gtswn.chat.tap.attaching") + modeText
                        + StatCollector.translateToLocal("gtswn.chat.tap.attaching_suffix")));
            placer.placeCover(player, coverStack, coverable, targetSide);

            // 4. 找到刚附着的覆盖板并配置它
            Cover placedCover = coverable.getCoverAtSide(targetSide);
            if (!(placedCover instanceof GTswn_Cover_EnergyWireless energyCover)) {
                message(
                    player,
                    notify,
                    new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cannot_place_cover")));
                return;
            }
            // v1.2.1 改进：使用 Math.toIntExact 替代 (int) 强转，溢出时抛出异常暴露问题而非静默截断
            // GT 电压/安培实际不会超出 int 范围（MAX 级约 2^30），此处 toIntExact 安全
            energyCover.configure(Math.toIntExact(voltage), Math.toIntExact(amperage));
            // D3 兜底自愈：placeCover+configure 成功即入册（能源节点，幂等）
            WirelessNodeRegistry.get(world)
                .register(world, x, y, z, WirelessNodeRegistry.TYPE_ENERGY);

            // 5. 提示成功
            List<IChatComponent> messages = new ArrayList<>();
            messages.add(
                TerminalSupplyStore.appendRemaining(
                    new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.link_success")),
                    player,
                    TerminalSupplyStore.Kind.TUBE,
                    suppliesBefore));
            messages.add(new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.mode_text") + modeText));
            messages.add(
                new ChatComponentText(
                    StatCollector.translateToLocal("gtswn.chat.tap.voltage_tier") + voltage + " EU/t"));
            messages.add(
                new ChatComponentText(
                    StatCollector.translateToLocal("gtswn.chat.tap.amperage_tier") + amperage + " A"));
            messages.add(
                new ChatComponentText(
                    StatCollector.translateToLocal("gtswn.chat.tap.cover_capacity") + coverCapacity + " EU"));
            // 6. 绑定提示(前 MAX_BIND_NOTIFY 次)
            if (notify) notifyBindOwner(stack, messages);
            if (notify) AnimationQualityHints.linkSuccess(player, messages);
        } else {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cannot_get_cover")));
        }
    }

    private static void message(EntityPlayer player, boolean notify, IChatComponent message) {
        if (notify) player.addChatMessage(message);
    }

    public enum LinkResult {
        APPLIED,
        SKIPPED,
        FAILED,
        COOLDOWN
    }

    /** Explicit desired state shares the hand tool's install/configure and detach callbacks. */
    public LinkResult setLinkState(ItemStack stack, EntityPlayer player, World world, IGregTechTileEntity tile,
        ForgeDirection side, boolean dynamo, boolean desiredState) {
        if (world.isRemote || stack == null
            || stack.getItem() != this
            || tile.getWorld() != world
            || tile.isDead()
            || !DeviceLinkTargets.acceptsLinkNodes(tile.getMetaTileEntity())
            || side == ForgeDirection.UNKNOWN) return LinkResult.FAILED;
        int nodes = 0;
        ForgeDirection nodeSide = null;
        com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase node = null;
        for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
            if (tile.getCoverAtSide(face) instanceof com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase found) {
                nodes++;
                nodeSide = face;
                node = found;
            }
        }
        if (nodes > 1 || nodes == 1 && (nodeSide != side || node.nodeTypeId() != (dynamo ? 1 : 0)))
            return LinkResult.FAILED;
        if (desiredState == (nodes == 1)) return LinkResult.SKIPPED;
        if (desiredState && (tile.hasCoverAtSide(side) || tile.getEUCapacity() <= 0)) return LinkResult.FAILED;
        if (!canTrigger(stack, world)) return LinkResult.COOLDOWN;
        if (!desiredState) {
            tile.detachCover(side);
            if (tile.hasCoverAtSide(side)) return LinkResult.FAILED;
            WirelessNodeRegistry.get(world)
                .unregister(world, tile.getXCoord(), tile.getYCoord(), tile.getZCoord());
            return LinkResult.APPLIED;
        }
        installCover(
            stack,
            player,
            world,
            tile.getXCoord(),
            tile.getYCoord(),
            tile.getZCoord(),
            tile,
            tile,
            tile.getMetaTileEntity(),
            side,
            dynamo,
            false);
        Object placed = tile.getCoverAtSide(side);
        return placed instanceof com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase
            && ((com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase) placed).nodeTypeId() == (dynamo ? 1 : 0)
                ? LinkResult.APPLIED
                : LinkResult.FAILED;
    }

    /**
     * 动力模式附着覆盖板（来着全收）
     * <p>
     * 动力覆盖板每 tick 读取机器输出 V/A 并取电,存入电容量为 2^63-1 的内部缓冲池,每 600 tick 上送到电网。
     * 无需读取电压/安培/间隔参数,configure() 不接受参数。
     * 不输出 chat 调试信息,只提示链接成功+模式。
     *
     * @param stack      链路终端物品栈(用于读写绑定提示计数NBT)
     * @param player     操作玩家
     * @param world      目标世界(附着成功后入册 {@link WirelessNodeRegistry})
     * @param x          目标机器 X(入册坐标)
     * @param y          目标机器 Y(入册坐标)
     * @param z          目标机器 Z(入册坐标)
     * @param coverable  目标机器
     * @param targetSide 附着面
     */
    private void attachDynamoCoverForFullTake(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        ICoverable coverable, ForgeDirection targetSide, boolean notify) {
        ItemStack coverStack = GTSWNItemList.GTswn_Cover_Dynamo_Wireless.get(1);
        if (coverStack == null) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cannot_get_cover")));
            return;
        }

        CoverPlacer placer = CoverRegistry.getCoverPlacer(coverStack);
        if (!placer.isCoverPlaceable(targetSide, coverStack, coverable)) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cannot_place_cover")));
            return;
        }

        int suppliesBefore = TerminalSupplyStore.count(player, TerminalSupplyStore.Kind.TUBE);
        // 生存模式激光仓绑定消耗 1 根真空管；创造模式无需持有或消耗。
        IMetaTileEntity mte = (coverable instanceof IGregTechTileEntity igte) ? igte.getMetaTileEntity() : null;
        boolean laserHatch = mte != null && LaserHatchUtil.isLaserHatch(mte);
        if (laserHatch && !player.capabilities.isCreativeMode
            && !TerminalSupplyStore.consume(player, TerminalSupplyStore.Kind.TUBE)) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.laser_missing_pipe")));
            return;
        }
        if (laserHatch && !player.capabilities.isCreativeMode) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.laser_consumed")));
        }

        // 放置覆盖板
        // 动力模式:虚拟导线,每 tick 读取机器输出 V/A 取电,每 600 tick 上送电网
        // Dynamo mode: virtual cable, drains V×A per tick, uploads to network every 600 ticks
        String modeText = StatCollector.translateToLocal("gtswn.chat.tap.mode_power");
        message(
            player,
            notify,
            new ChatComponentText(
                StatCollector.translateToLocal("gtswn.chat.tap.attaching") + modeText
                    + StatCollector.translateToLocal("gtswn.chat.tap.attaching_suffix")));
        placer.placeCover(player, coverStack, coverable, targetSide);

        // 配置覆盖板:无需参数
        Cover placedCover = coverable.getCoverAtSide(targetSide);
        if (!(placedCover instanceof GTswn_Cover_DynamoWireless dynamoCover)) {
            message(
                player,
                notify,
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.cannot_place_cover")));
            return;
        }
        dynamoCover.configure();
        // D3 兜底自愈：placeCover+configure 成功即入册（动力节点，幂等）
        WirelessNodeRegistry.get(world)
            .register(world, x, y, z, WirelessNodeRegistry.TYPE_DYNAMO);

        // 只输出简洁成功信息
        List<IChatComponent> messages = new ArrayList<>();
        messages.add(
            TerminalSupplyStore.appendRemaining(
                new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.link_success")),
                player,
                TerminalSupplyStore.Kind.TUBE,
                suppliesBefore));
        messages.add(new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.tap.mode_text") + modeText));
        // 绑定提示(前 MAX_BIND_NOTIFY 次)
        if (notify) notifyBindOwner(stack, messages);
        if (notify) AnimationQualityHints.linkSuccess(player, messages);
    }

    /**
     * 获取未本地化名称
     */
    @Override
    public String getUnlocalizedName(ItemStack aStack) {
        return "wirelessEnergyTap";
    }

    /**
     * 获取物品的显示名称（本地化）
     */
    @Override
    public String getItemStackDisplayName(ItemStack aStack) {
        return StatCollector.translateToLocal("item.wirelessEnergyTap.name");
    }

    /**
     * 处理右键方块事件（阻止打开GUI）
     */
    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // 只在服务端处理
        if (world.isRemote) {
            return false;
        }

        // 检查是否可以触发（防止短时间内重复触发）
        if (!canTrigger(stack, world)) {
            return true; // 返回true阻止继续处理
        }

        // Shift+右键：切换模式，不与机器交互
        if (player.isSneaking()) {
            boolean newMode = toggleOutputMode(stack);
            stack.setItemDamage(newMode ? 1 : 0);
            String modeKey = newMode ? "gtswn.chat.tap.mode.output" : "gtswn.chat.tap.mode.input";
            String msg = StatCollector.translateToLocal(modeKey);
            player.addChatMessage(new ChatComponentText(msg));
            return true; // 返回true阻止继续处理
        }

        // 普通右键：与机器交互
        handleMachineInteraction(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
        return true; // 返回true阻止继续处理
    }

    /**
     * 处理右键空气事件
     * <p>
     * Shift 分支（切换模式）：行为与原版保持一致——客户端直接 return，服务端 canTrigger 冷却检查
     * 通过后 toggle 模式 + chat 提示。
     * Alt界面与Alt+Shift蓄力由客户端 {@code RevealTriggerHandler} 发送服务端意图。
     */
    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (!TerminalAirInteraction.isAir(player)) return stack;
        // 只有 shift+右键才切换模式（对着空气）
        if (player.isSneaking()) {
            // 只在服务端处理
            if (world.isRemote) {
                return stack;
            }

            // 检查是否可以触发（防止短时间内重复触发）
            if (!canTrigger(stack, world)) {
                return stack;
            }

            boolean newMode = toggleOutputMode(stack);
            stack.setItemDamage(newMode ? 1 : 0);
            String modeKey = newMode ? "gtswn.chat.tap.mode.output" : "gtswn.chat.tap.mode.input";
            String msg = StatCollector.translateToLocal(modeKey);
            player.addChatMessage(new ChatComponentText(msg));
            return stack;
        }

        // Alt界面与Alt+Shift蓄力由客户端独立意图处理。
        return stack;
    }

    /**
     * 注册图标
     */
    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister register) {
        // 注册输入模式图标
        icons[0] = register.registerIcon("gtswn:wireless_energy_tap_input");
        // 注册输出模式图标
        icons[1] = register.registerIcon("gtswn:wireless_energy_tap_output");
        // 为了默认情况
        this.itemIcon = icons[0];
    }

    /**
     * 获取图标，根据 damage 值切换材质
     */
    @Override
    public net.minecraft.util.IIcon getIconFromDamage(int aDamage) {
        // 防止数组越界
        if (aDamage < 0 || aDamage >= icons.length) {
            return icons[0];
        }
        return icons[aDamage];
    }

    /**
     * 获取图标，用于手持时
     */
    @Override
    public net.minecraft.util.IIcon getIcon(ItemStack aStack, int aPass) {
        // 优先从 ItemStack 的 damage 值获取
        return this.getIconFromDamage(aStack.getItemDamage());
    }

    /**
     * 添加物品的额外信息（Tooltip）
     */
    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean f3_h) {
        com.miaokatze.gtswn.common.baubles.TerminalBaubles.addSlotTooltip(list, 1);
        DeviceTooltip.state(list);
        boolean outputMode = getOutputModeStatic(stack);
        String modeKey = outputMode ? "gtswn.tooltip.tap.mode.output" : "gtswn.tooltip.tap.mode.input";
        list.add(StatCollector.translateToLocal(modeKey));
        list.add(LinkLossTooltip.tapLoss(outputMode));
        DeviceTooltip.description(
            list,
            "item.wirelessEnergyTap.desc",
            "gtswn.tooltip.tap.owner",
            "gtswn.tooltip.tap.laser_pipe_cost");
        DeviceTooltip.controls(
            list,
            "gtswn.tooltip.tap.usage.bind",
            "gtswn.tooltip.tap.usage.mode",
            "gtswn.tooltip.tap.usage.gui",
            "gtswn.tooltip.tap.reveal",
            "gtswn.tooltip.tap.reveal.repeat");
        DeviceTooltip.finish(list);
    }

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public baubles.api.BaubleType getBaubleType(ItemStack stack) {
        return baubles.api.BaubleType.UNIVERSAL;
    }

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public String[] getBaubleTypes(ItemStack stack) {
        return new String[] { com.miaokatze.gtswn.common.baubles.TerminalBaubles.TYPES[1] };
    }

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public void onWornTick(ItemStack stack, net.minecraft.entity.EntityLivingBase player) {
        com.miaokatze.gtswn.common.baubles.TerminalAcquisitionHint.observe(stack, player);
    }

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public void onEquipped(ItemStack stack, net.minecraft.entity.EntityLivingBase player) {
        com.miaokatze.gtswn.common.baubles.TerminalBaubles.onEquipped(stack, player);
    }

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public void onUnequipped(ItemStack stack, net.minecraft.entity.EntityLivingBase player) {}

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public boolean canEquip(ItemStack stack, net.minecraft.entity.EntityLivingBase player) {
        return stack != null && stack.stackSize == 1;
    }

    @Override
    @cpw.mods.fml.common.Optional.Method(modid = "Baubles")
    public boolean canUnequip(ItemStack stack, net.minecraft.entity.EntityLivingBase player) {
        return true;
    }
}
