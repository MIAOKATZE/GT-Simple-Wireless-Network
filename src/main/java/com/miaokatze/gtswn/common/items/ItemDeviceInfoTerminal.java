// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.items;

import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.S2FPacketSetSlot;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.device.DeviceMachineIdentity;
import com.miaokatze.gtswn.common.device.DeviceMachineTypes;
import com.miaokatze.gtswn.common.device.DevicePowerCapabilities;
import com.miaokatze.gtswn.common.device.DeviceRegistryData;
import com.miaokatze.gtswn.common.device.DeviceScanManager;
import com.miaokatze.gtswn.common.device.DeviceTerminalDataStore;
import com.miaokatze.gtswn.common.device.DeviceTerminalDataStore.AddResult;
import com.miaokatze.gtswn.common.device.DeviceTerminalRecognitionMode;
import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** 设备信息终端（实施计划阶段 A：物品 + NBT 偏好 + 机器绑定手势）。 */
public class ItemDeviceInfoTerminal extends AbstractWirelessHandheldItem {

    /** 终端实例 UUID（string，首用生成后常驻） */
    public static final String NBT_UUID = "DIT_UUID";

    /** Persistent visual preference; only the server's toggle action writes this value. */
    public static final String NBT_VISUAL_ENABLED = "DIT_VisualEnabled";

    /** GUI 排序列偏好（string：NAME / STATE / INST / AVG / POS，默认 AVG） */
    public static final String NBT_SORT_COLUMN = "DIT_SortCol";

    /** GUI 排序方向偏好（string：ASC / DESC，默认 DESC） */
    public static final String NBT_SORT_DIR = "DIT_SortDir";

    /** GUI 计数法偏好（string：NORMAL / SCIENTIFIC / THOUSANDS，默认 NORMAL） */
    public static final String NBT_NUM_FORMAT = "DIT_NumFmt";

    /** 排序列：机器名 */
    public static final String SORT_NAME = "NAME";

    /** 排序列：状态 */
    public static final String SORT_STATE = "STATE";

    /** 排序列：瞬时 EU/t */
    public static final String SORT_INST = "INST";

    /** 排序列：平均 EU/t（默认） */
    public static final String SORT_AVG = "AVG";

    /** 排序列：位置 */
    public static final String SORT_POS = "POS";

    /** 排序方向：升序 */
    public static final String DIR_ASC = "ASC";

    /** 排序方向：降序（默认） */
    public static final String DIR_DESC = "DESC";

    /** 计数法：常规（默认） */
    public static final String NUM_NORMAL = "NORMAL";

    /** 计数法：科学计数 */
    public static final String NUM_SCIENTIFIC = "SCIENTIFIC";

    /** 计数法：千位分隔 */
    public static final String NUM_THOUSANDS = "THOUSANDS";

    /** 计数法：电压等级（v1.7.2 第四模式） */
    public static final String NUM_VOLTAGE = "VOLTAGE";

    /**
     * 构造函数：初始化设备信息终端的基础属性（仿 {@link ItemNetworkQuantumTerminal}）。
     */
    public ItemDeviceInfoTerminal() {
        super(2);
        setUnlocalizedName("gtswn.deviceInfoTerminal");
        setTextureName("gtswn:Device_Info_Terminal");
    }

    public static boolean isVisualizationEnabled(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemDeviceInfoTerminal
            && stack.stackTagCompound != null
            && stack.stackTagCompound.getBoolean(NBT_VISUAL_ENABLED);
    }

    public static void setVisualizationEnabled(ItemStack stack, boolean enabled) {
        ensureNBT(stack).setBoolean(NBT_VISUAL_ENABLED, enabled);
    }

    /** Held enabled terminal wins, then the current enabled UUID, then a stable inventory-slot fallback. */
    public static int findEnabledTerminalSlot(ItemStack[] inventory, int heldSlot, UUID preferred) {
        if (heldSlot >= 0 && heldSlot < inventory.length
            && isVisualizationEnabled(inventory[heldSlot])
            && readTerminalId(inventory[heldSlot]) != null) return heldSlot;
        String token = preferred == null ? null : preferred.toString();
        int fallback = -1;
        for (int i = 0; i < inventory.length; i++) {
            ItemStack stack = inventory[i];
            if (!isVisualizationEnabled(stack) || readTerminalId(stack) == null) continue;
            if (token != null && token.equals(stack.stackTagCompound.getString(NBT_UUID))) return i;
            if (fallback < 0) fallback = i;
        }
        return fallback;
    }

    @Override
    public boolean hasEffect(ItemStack stack, int pass) {
        return isVisualizationEnabled(stack) || super.hasEffect(stack, pass);
    }

    /** 右击加工 GT 机器 = 绑定到本终端（onItemUseFirst 服务端权威处理并拦截，客户端放行）。 */
    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // Client visual/modifier intents consume use before native block activation/C08; ordinary binding sends C08.
        if (world.isRemote) {
            if (GTSimpleWirelessNetwork.proxy.handleDeviceVisualizationRightClick()) return true;
            if (player.isSneaking()) GTSimpleWirelessNetwork.proxy.openDeviceInfoTerminalSettingsGui();
            return false;
        }
        if (player instanceof EntityPlayerMP visualPlayer
            && com.miaokatze.gtswn.network.DeviceTerminalVisualActionQueue.shouldConsumeVanillaUse(visualPlayer, stack))
            return true;
        UUID profileTerminal = readTerminalId(stack);
        if (profileTerminal != null) {
            com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles
                .get(world);
            if (!profiles.canModify(player.getUniqueID(), profileTerminal)) return true;
            // Profiles import a fixed authorized source set. Use a legacy terminal to prepare a new import.
            if (!player.isSneaking() && profiles.profileForTerminal(profileTerminal) != null) return true;
        }
        // Native/server callers retain the same mode action; the normal client sends an explicit action before C08.
        if (player.isSneaking()) {
            ensureTerminalIdSynced(player, stack);
            TileEntity clicked = world.getTileEntity(x, y, z);
            if (player instanceof EntityPlayerMP modePlayer && clicked instanceof IGregTechTileEntity
                && DeviceMachineTypes.isWorkingMachine(((IGregTechTileEntity) clicked).getMetaTileEntity()))
                DeviceTerminalRecognitionMode
                    .cycle(modePlayer, stack, DeviceRegistryData.makeKey(world.provider.dimensionId, x, y, z));
            return true;
        }
        // ③ 非 GT 方块：放行（等效空手交互，不提示不拦截）
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IGregTechTileEntity)) {
            return false;
        }
        // ④ GT 非工作机器（D1 不通过，含发电常规机/太阳能/避雷针在内均可绑定）：提示原因并拦截
        IMetaTileEntity mte = ((IGregTechTileEntity) te).getMetaTileEntity();
        if (!DeviceMachineTypes.isWorkingMachine(mte)) {
            sendMessage(player, "gtswn.device.chat.not_machine");
            return true;
        }
        // ⑤ 加工机器：登记表无则补登（owner=点击者；放置事件未覆盖到的旁路路径在此兜底）
        int dim = world.provider.dimensionId;
        String key = DeviceRegistryData.makeKey(dim, x, y, z);
        String localName = mte.getLocalName();
        DeviceRegistryData registry = DeviceRegistryData.get(world);
        DeviceRegistryData.DeviceEntry known = registry.getEntry(key);
        if (known == null) {
            registry.register(key, player.getUniqueID(), localName, ((IGregTechTileEntity) te).getMetaTileID());
        } else if (known.metaTileId != ((IGregTechTileEntity) te).getMetaTileID()
            || !java.util.Objects.equals(known.localName, localName)) {
                registry.register(key, known.owner, localName, ((IGregTechTileEntity) te).getMetaTileID());
            }
        UUID terminalId = ensureTerminalIdSynced(player, stack);
        // 首用生成 UUID 后立即同步手持槽：GUI 锚点/客户端缓存键依赖客户端 NBT 的 UUID，
        // 1.7.10 原地 NBT 变更不自动推送（否则新终端扫描绑定后 GUI 因客户端 UUID 缺失永远空列表）
        DeviceTerminalDataStore store = DeviceTerminalDataStore.get(world);
        AddResult result = store.addBinding(
            terminalId,
            key,
            localName,
            dim,
            x,
            y,
            z,
            DeviceMachineTypes.isGeneratorMachine(mte) ? DeviceTerminalDataStore.POWER_TYPE_GENERATE
                : DeviceTerminalDataStore.POWER_TYPE_CONSUME,
            ((IGregTechTileEntity) te).getMetaTileID(),
            DeviceMachineIdentity.linkNodeType(mte),
            DevicePowerCapabilities.capabilityMask(mte));
        switch (result) {
            case SUCCESS:
                sendMessage(player, "gtswn.device.chat.bound", localName);
                break;
            case ALREADY_BOUND:
                sendMessage(player, "gtswn.device.chat.already_bound");
                break;
            case LIMIT_REACHED:
                sendMessage(player, "gtswn.device.chat.limit", Config.deviceTerminalMaxMachines);
                break;
            default:
                break;
        }
        return true;
    }

    /** Plain visual clicks travel when aimed or open the list; Shift opens settings; Alt charges a scan. */
    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote) {
            if (GTSimpleWirelessNetwork.proxy.handleDeviceVisualizationRightClick()) return stack;
            // 原纯GuiScreen保持本地打开，不污染背包容器windowId。
            if (player.isSneaking()) {
                GTSimpleWirelessNetwork.proxy.openDeviceInfoTerminalSettingsGui();
            } else {
                GTSimpleWirelessNetwork.proxy.openDeviceInfoTerminalGui();
            }
            return stack;
        }
        if (player instanceof EntityPlayerMP visualPlayer
            && com.miaokatze.gtswn.network.DeviceTerminalVisualActionQueue.shouldConsumeVanillaUse(visualPlayer, stack))
            return stack;
        ensureTerminalIdSynced(player, stack);
        return stack;
    }

    public static void startChargedScan(EntityPlayerMP player, ItemStack stack) {
        DeviceScanManager.startScan(player, ensureTerminalIdSynced(player, stack));
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean advanced) {
        com.miaokatze.gtswn.common.baubles.TerminalBaubles.addSlotTooltip(list, 2);
        DeviceTooltip.state(list);
        DeviceTooltip.add(
            list,
            readTerminalId(stack) == null ? "gtswn.tooltip.device.new" : "gtswn.tooltip.device.initialized",
            isVisualizationEnabled(stack) ? "gtswn.tooltip.device.visual.on" : "gtswn.tooltip.device.visual.off");
        DeviceTooltip.description(
            list,
            "gtswn.tooltip.device.description",
            "gtswn.tooltip.device.bindings",
            "gtswn.tooltip.device.visual.inventory");
        DeviceTooltip.controls(
            list,
            "item.gtswn.deviceInfoTerminal.tooltip.l1",
            "item.gtswn.deviceInfoTerminal.tooltip.l2",
            "item.gtswn.deviceInfoTerminal.tooltip.l3",
            "item.gtswn.deviceInfoTerminal.tooltip.visual",
            "item.gtswn.deviceInfoTerminal.tooltip.scan.details",
            "item.gtswn.deviceInfoTerminal.tooltip.scan.repeat",
            "item.gtswn.deviceInfoTerminal.tooltip.l4",
            "gtswn.tooltip.device.usage.name");
        DeviceTooltip.finish(list);
    }

    /** 取或生成本终端实例 UUID（首用生成并写入 NBT）。 */
    public static UUID getOrCreateTerminalId(ItemStack stack) {
        NBTTagCompound tag = ensureNBT(stack);
        String id = tag.getString(NBT_UUID);
        if (id == null || id.isEmpty()) {
            id = UUID.randomUUID()
                .toString();
            tag.setString(NBT_UUID, id);
        }
        return UUID.fromString(id);
    }

    /** 只读解析终端 UUID（缺失 / 非法返回 null）。 */
    public static UUID readTerminalId(ItemStack stack) {
        if (stack == null || stack.stackTagCompound == null) {
            return null;
        }
        String id = stack.stackTagCompound.getString(NBT_UUID);
        if (id == null || id.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 读取排序列偏好（非法 / 缺省回退 AVG） */
    public static String getSortColumn(ItemStack stack) {
        if (stack.stackTagCompound == null) {
            return SORT_AVG;
        }
        String value = stack.stackTagCompound.getString(NBT_SORT_COLUMN);
        if (SORT_NAME.equals(value) || SORT_STATE.equals(value)
            || SORT_INST.equals(value)
            || SORT_AVG.equals(value)
            || SORT_POS.equals(value)) {
            return value;
        }
        return SORT_AVG;
    }

    /** 写入排序列偏好（服务端权威，阶段 D 动作包调用） */
    public static void setSortColumn(ItemStack stack, String column) {
        ensureNBT(stack).setString(NBT_SORT_COLUMN, column);
    }

    /** 读取排序方向偏好（非法 / 缺省回退 DESC） */
    public static String getSortDirection(ItemStack stack) {
        if (stack.stackTagCompound == null) {
            return DIR_DESC;
        }
        String value = stack.stackTagCompound.getString(NBT_SORT_DIR);
        return DIR_ASC.equals(value) ? DIR_ASC : DIR_DESC;
    }

    /** 写入排序方向偏好（服务端权威，阶段 D 动作包调用） */
    public static void setSortDirection(ItemStack stack, String direction) {
        ensureNBT(stack).setString(NBT_SORT_DIR, direction);
    }

    /** 读取计数法偏好（非法 / 缺省回退 NORMAL） */
    public static String getCountMode(ItemStack stack) {
        if (stack.stackTagCompound == null) {
            return NUM_NORMAL;
        }
        String value = stack.stackTagCompound.getString(NBT_NUM_FORMAT);
        if (NUM_NORMAL.equals(value) || NUM_SCIENTIFIC.equals(value)
            || NUM_THOUSANDS.equals(value)
            || NUM_VOLTAGE.equals(value)) {
            return value;
        }
        return NUM_NORMAL;
    }

    /** 写入计数法偏好（服务端权威，阶段 D 动作包调用） */
    public static void setCountMode(ItemStack stack, String mode) {
        ensureNBT(stack).setString(NBT_NUM_FORMAT, mode);
    }

    private static NBTTagCompound ensureNBT(ItemStack stack) {
        return ensureStackTag(stack);
    }

    /** 服务端显式同步手持槽的终端 NBT 到客户端（首用生成 UUID / 偏好写回后调用）。 */
    private static void syncHeldSlot(EntityPlayerMP player, ItemStack stack) {
        player.playerNetServerHandler.sendPacket(new S2FPacketSetSlot(0, 36 + player.inventory.currentItem, stack));
    }

    /** Profile recovery updates only the actual server-held item. */
    public static void syncHeldTerminalSlot(EntityPlayerMP player) {
        syncHeldSlot(player, player.getHeldItem());
    }

    /** Reusing unchanged NBT must not replace the client's held stack/re-equip the terminal on each right-click. */
    public static UUID ensureTerminalIdSynced(EntityPlayer player, ItemStack stack) {
        UUID before = readTerminalId(stack);
        if (before != null) return before;
        if (stack.stackTagCompound != null) stack.stackTagCompound.removeTag(NBT_UUID);
        UUID created = getOrCreateTerminalId(stack);
        if (player instanceof EntityPlayerMP playerMP) syncHeldSlot(playerMP, stack);
        return created;
    }

    private static void sendMessage(EntityPlayer player, String key, Object... args) {
        player.addChatMessage(new ChatComponentTranslation(key, args));
    }
}
