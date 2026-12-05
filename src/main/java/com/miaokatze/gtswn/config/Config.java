// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.config;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;

import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

/**
 * 模组配置管理类
 * <p>
 * 负责读取和保存模组的配置文件。配置统一放在 {@code config/gtswn/} 目录下：
 * <ul>
 * <li>{@code gtswn.cfg}：仅含 MTE ID 偏移等基础配置</li>
 * <li>{@code gtswn_network.cfg}：无线网络上下行损耗系数 + HUD 显示参数</li>
 * </ul>
 * <p>
 * gtswn_network.cfg 结构：
 * 
 * <pre>
 * general {
 *     DownlinkLossEU / UplinkLossEU   // 上下行损耗
 *     InteractionRateTicks            // 链路节点交互间隔（基础值）
 *     BufferRedundancyTicks           // 链路节点缓冲冗余（与基础值共同决定缓存量）
 *     AllowCopyPasteTool              // 链路节点是否允许配置复制粘贴工具（默认 false）
 * }
 * hud {
 *     HudXOffset / HudYOffset / HudScale  // HUD 偏移与缩放
 * }
 * </pre>
 */
public class Config {

    /** Monitoring payload budgets are independent of gameplay EU transfer losses. */
    public static int monitorPlayerBytesPerSecond = 65536;
    public static int monitorGlobalBytesPerSecond = 262144;
    public static int monitorPendingPerPlayer = 16;
    public static boolean monitorWebEnabled = false;
    public static String monitorWebBindAddress = "127.0.0.1";
    public static int monitorWebPort = 8765;
    public static int monitorWebMaxDashboards = 1;
    public static String monitorWebTokenHashEnvironment = "GTSWN_WEB_TOKEN_SHA256";
    public static int monitorWebBytesPerSecond = 131072;

    public static void synchronizeMonitoringConfiguration(Configuration c) {
        String category = "monitoring";
        monitorPlayerBytesPerSecond = c.getInt(
            "PlayerBytesPerSecond",
            category,
            65536,
            1024,
            16777216,
            "Per-player GTSWN telemetry application-byte rate; not a limit on vanilla traffic.");
        monitorGlobalBytesPerSecond = c.getInt(
            "GlobalBytesPerSecond",
            category,
            262144,
            1024,
            67108864,
            "Server-wide GTSWN telemetry application-byte rate; burst and control traffic are separate.");
        monitorPendingPerPlayer = c.getInt(
            "PendingPerPlayer",
            category,
            16,
            1,
            64,
            "Bounded replaceable telemetry states per player; does not drop ordered gameplay actions.");
        monitorWebEnabled = c.getBoolean(
            "WebEnabled",
            category,
            false,
            "Enable the optional read-only loopback web listener; default off.");
        monitorWebBindAddress = c.getString(
            "WebBindAddress",
            category,
            "127.0.0.1",
            "Loopback only; use an explicitly configured HTTPS reverse proxy for remote access.");
        monitorWebPort = c
            .getInt("WebPort", category, 8765, 1024, 65535, "Independent read-only HTTP port, not the Minecraft port.");
        monitorWebMaxDashboards = c.getInt(
            "WebMaxDashboards",
            category,
            1,
            1,
            16,
            "Maximum globally published dashboards, not the viewer count.");
        monitorWebTokenHashEnvironment = c.getString(
            "WebTokenHashEnvironment",
            category,
            "GTSWN_WEB_TOKEN_SHA256",
            "Name of operator-provisioned environment variable containing the viewer token SHA-256; never put the token here.");
        monitorWebBytesPerSecond = c.getInt(
            "WebBytesPerSecond",
            category,
            131072,
            1024,
            16777216,
            "Shared HTTP response-byte budget; web and Minecraft still share physical uplink.");
    }

    /** gtswn_network.cfg 中 HUD 参数的独立类目名（与 general 平级） */
    private static final String CATEGORY_HUD = "hud";

    private static final String CATEGORY_CLIENT = "client";
    public static boolean tapParticlesEnabled = true;
    public static boolean quantumParticlesEnabled = true;
    public static int tapParticleDensityPercent = 100;
    public static int quantumParticleDensityPercent = 100;
    public static int tapParticleSizePercent = 100;
    public static int quantumParticleSizePercent = 100;
    public static int tapRenderDistance = 64;
    public static int quantumRenderDistance = 64;
    public static String tapMaterial = "high";
    /** high/medium 可调内圈及联动粒子半径使用机器 GT 电压等级色；关闭恢复能源/动力色。 */
    public static boolean tapVoltageColorsEnabled = true;
    /** 配色比例为 25/50/75/100%；25% 对应一层，默认 75% 对应三层；粒子半径按同一比例联动。 */
    public static int tapVoltageColorPercent = 75;
    public static float linkNodeOpacity = .48F;
    public static double linkNodeDepth = 1 / 8D;
    public static double linkNodeRelief = .65D;

    public static double tapParticleDensity() {
        return tapParticlesEnabled ? tapParticleDensityPercent / 100D : 0D;
    }

    public static double quantumParticleDensity() {
        return quantumParticlesEnabled ? quantumParticleDensityPercent / 100D : 0D;
    }

    /** GUI distance stops are 1, 16, 32, ... 256; manual values join the nearest next stop. */
    public static int adjustRenderDistance(int value, boolean decrease) {
        int current = Math.max(1, Math.min(256, value));
        if (decrease) return current <= 16 ? 1 : (current - 1) / 16 * 16;
        return current >= 256 ? 1 : (current / 16 + 1) * 16;
    }

    public static boolean validTapMaterial(String material) {
        return Arrays.asList("old", "oldplus", "low", "medium", "high")
            .contains(material);
    }

    /** Save all independent visual options while retaining unrelated categories and properties. */
    public static boolean saveParticleConfiguration() {
        if (networkConfigFile == null) return false;
        try {
            Configuration configuration = new Configuration(networkConfigFile);
            writeParticleConfiguration(configuration);
            configuration.save();
            return true;
        } catch (RuntimeException e) {
            GTSimpleWirelessNetwork.LOG.error("Could not save client particle settings", e);
            return false;
        }
    }

    private static void writeParticleConfiguration(Configuration configuration) {
        configuration.get(CATEGORY_CLIENT, "TapParticlesEnabled", true)
            .set(tapParticlesEnabled);
        configuration.get(CATEGORY_CLIENT, "QuantumParticlesEnabled", true)
            .set(quantumParticlesEnabled);
        configuration.get(CATEGORY_CLIENT, "TapParticleDensityPercent", 100)
            .set(tapParticleDensityPercent);
        configuration.get(CATEGORY_CLIENT, "QuantumParticleDensityPercent", 100)
            .set(quantumParticleDensityPercent);
        configuration.get(CATEGORY_CLIENT, "TapParticleSizePercent", 100)
            .set(tapParticleSizePercent);
        configuration.get(CATEGORY_CLIENT, "QuantumParticleSizePercent", 100)
            .set(quantumParticleSizePercent);
        configuration.get(CATEGORY_CLIENT, "TapRenderDistance", 64)
            .set(tapRenderDistance);
        configuration.get(CATEGORY_CLIENT, "QuantumRenderDistance", 64)
            .set(quantumRenderDistance);
        configuration.get(CATEGORY_CLIENT, "TapMaterial", "high")
            .set(tapMaterial);
        configuration.get(CATEGORY_CLIENT, "TapVoltageColorsEnabled", true)
            .set(tapVoltageColorsEnabled);
        configuration.get(CATEGORY_CLIENT, "TapVoltageColorPercent", 75)
            .set(tapVoltageColorPercent);
    }

    public static boolean resetParticleConfiguration(boolean tap) {
        if (tap) {
            tapParticlesEnabled = true;
            tapParticleDensityPercent = 100;
            tapParticleSizePercent = 100;
            tapRenderDistance = 64;
            tapMaterial = "high";
            tapVoltageColorsEnabled = true;
            tapVoltageColorPercent = 75;
        } else {
            quantumParticlesEnabled = true;
            quantumParticleDensityPercent = 100;
            quantumParticleSizePercent = 100;
            quantumRenderDistance = 64;
        }
        return saveParticleConfiguration();
    }

    private static void readParticleConfiguration(Configuration configuration) {
        // Legacy properties are read only as defaults for missing new properties: migration happens once.
        boolean legacyEnabled = !configuration.hasKey(CATEGORY_CLIENT, "ParticlesEnabled")
            || configuration.get(CATEGORY_CLIENT, "ParticlesEnabled", true)
                .getBoolean();
        String quality = configuration.hasKey(CATEGORY_CLIENT, "QuantumParticleQuality")
            ? configuration.get(CATEGORY_CLIENT, "QuantumParticleQuality", "high")
                .getString()
                .toLowerCase(java.util.Locale.ROOT)
            : "high";
        if (!Arrays.asList("low", "medium", "high")
            .contains(quality)) quality = "high";
        int density = "low".equals(quality) ? 0 : "medium".equals(quality) ? 50 : 100;
        tapParticlesEnabled = configuration
            .getBoolean("TapParticlesEnabled", CATEGORY_CLIENT, legacyEnabled, "Enable link node decorative particles");
        quantumParticlesEnabled = configuration.getBoolean(
            "QuantumParticlesEnabled",
            CATEGORY_CLIENT,
            legacyEnabled,
            "Enable quantum decorative particles");
        tapParticleDensityPercent = configuration
            .getInt("TapParticleDensityPercent", CATEGORY_CLIENT, density, 0, 200, "Link node particle density (%)");
        quantumParticleDensityPercent = configuration
            .getInt("QuantumParticleDensityPercent", CATEGORY_CLIENT, density, 0, 200, "Quantum particle density (%)");
        tapParticleSizePercent = configuration.getInt(
            "TapParticleSizePercent",
            CATEGORY_CLIENT,
            100,
            10,
            400,
            "Link node particle size (%), 100 = 1.5 times original size");
        quantumParticleSizePercent = configuration.getInt(
            "QuantumParticleSizePercent",
            CATEGORY_CLIENT,
            100,
            10,
            400,
            "Quantum particle size (%), 100 = 1.5 times original size");
        tapRenderDistance = configuration
            .getInt("TapRenderDistance", CATEGORY_CLIENT, 64, 1, 256, "Link node effect render distance (blocks)");
        quantumRenderDistance = configuration
            .getInt("QuantumRenderDistance", CATEGORY_CLIENT, 64, 1, 256, "Quantum particle render distance (blocks)");
        tapMaterial = configuration.get(CATEGORY_CLIENT, "TapMaterial", quality)
            .getString()
            .toLowerCase(java.util.Locale.ROOT);
        if (!validTapMaterial(tapMaterial)) tapMaterial = "high";
        tapVoltageColorsEnabled = configuration.getBoolean(
            "TapVoltageColorsEnabled",
            CATEGORY_CLIENT,
            true,
            "high/medium 材质及中心粒子按识别机器的 GT 电压等级着色；配色比例可选 25/50/75/100%，粒子半径按同一比例联动；关闭恢复能源/动力色。\n"
                + "Color high/medium materials and central particles by the recognized machine's GT voltage tier; choose 25/50/75/100% coverage with the same particle radius ratio; disable to restore energy/dynamo colors.");
        tapVoltageColorPercent = configuration.getInt(
            "TapVoltageColorPercent",
            CATEGORY_CLIENT,
            75,
            25,
            100,
            "电压配色比例 25/50/75/100%，25% 对应一层，默认 75% 对应三层；粒子半径按同一比例联动。先限幅再向上取 25% 档。\n"
                + "Voltage color coverage 25/50/75/100%; 25% is one layer, default 75% is three layers; particle radius follows the same ratio. Clamp, then round up to a 25% step.");
        tapVoltageColorPercent = (tapVoltageColorPercent + 24) / 25 * 25;
        writeParticleConfiguration(configuration);
    }

    /** AE2 网络监视配置类目名 */
    private static final String CATEGORY_AE2 = "ae2";

    /** 网络信息屏历史数据保留配置类目名（v1.5.15 新增） */
    private static final String CATEGORY_NETWORK_INFO = "network_info";

    /** gtswn_network.cfg 的启动时路径，供客户端命令运行时写回使用。 */
    private static File networkConfigFile;
    private static File mainConfigFile;
    private static File aeConfigFile;

    // GregTech 元机器实体 (MTE) ID 分配的偏移量。
    // 注意：基准值 (BASE) 已在 MetaTileEntityID.java 中硬编码为 14600，以便按类型分段管理 ID。
    // 此配置仅用于在基准值基础上进行微调。
    public static int metaIdOffset = 0;

    /** Explicit administrator-only laboratory; its ID must remain stable for existing saves. */
    public static boolean testDimensionEnabled = false;
    public static int testDimensionId = 19871;

    // 下行损耗系数 / Downlink loss ratio
    // 能源覆盖板从无线网络取电时，机器收到的 EU 不变，电网按 (1 + 此值) 倍率扣除。
    // When energy cover draws EU from wireless network, machine receives full amount;
    // network deducts (1 + this value) × EU.
    // 默认 0.15 = 电网扣 1.15 倍 / Default 0.15 = network deducts 1.15×
    public static float downlinkLossEU = 0.15f;

    // 上行损耗系数 / Uplink loss ratio
    // 动力覆盖板向无线网络送电时，机器扣减的 EU 不变，电网实际增加量按 (1 - 此值) 倍率计算。
    // When dynamo cover outputs EU to wireless network, machine deducts full amount;
    // network receives (1 - this value) × EU.
    // 默认 0.0 = 无损耗；1.0 = 电网净增加为 0（上传不了任何 EU）
    // Default 0.0 = no loss; 1.0 = network receives nothing (cannot upload any EU)
    public static float uplinkLossEU = 0.0f;

    public static float secondaryUplinkLossEU = 0.10f;
    public static float secondaryDownlinkLossEU = 0.10f;
    public static int wirelessLinkDynamoSyncIntervalTicks = 1600;
    public static int wirelessLinkEnergyCellSyncIntervalTicks = 500;
    public static int wirelessLinkDenseEnergyCellSyncIntervalTicks = 500;
    public static int wirelessLinkCapacitorBankSyncIntervalTicks = 500;
    public static int wirelessLinkVibrantCapacitorBankSyncIntervalTicks = 500;

    // 链路节点交互间隔（tick）/ Link node interaction interval (ticks)
    // 基础值决定交互频率：能源链路节点每该值 tick 从无线电网补满一次缓冲，
    // 动力链路节点每该值 tick 向电网上送一次缓冲。
    // The base value decides interaction frequency: energy link nodes refill their buffer from
    // the wireless network every this many ticks, dynamo link nodes upload their buffer to the
    // network every this many ticks.
    // 公式：交互间隔 = 此值 tick / Formula: interaction interval = this value in ticks
    // 警告：过小的值会导致交互过于频繁，引发性能问题（大量覆盖板高频读写电网）。
    // Warning: too small a value causes overly frequent interactions and performance issues
    // (many covers reading/writing the network at high frequency).
    // 默认 600 = 30 秒 / Default 600 = 30 seconds
    public static int interactionRateTicks = 600;

    // 缓冲冗余时长（tick）/ Buffer redundancy ticks
    // 冗余值决定单次缓存量。公式：能源链路节点缓冲容量 = 电压 × 安培 ×（基础值 + 冗余值）EU
    // （tick 当量，默认 600+200=800）。
    // The redundancy value decides the per-interaction buffer size. Formula: energy link node
    // buffer capacity = voltage × amperage × (base + redundancy) EU (tick-equivalent,
    // default 600+200=800).
    // 警告：过小的值会导致两次交互之间缓存量不足，机器可能断电。
    // Warning: too small a value leaves insufficient buffer between interactions; machines may lose power.
    // 默认 200 / Default 200
    public static int bufferRedundancyTicks = 200;

    // Retained for source compatibility. Copying is always enabled since v1.8.63.
    // Legacy AllowCopyPasteTool values are ignored; tools guard stored EU separately.
    @Deprecated
    public static boolean allowCopyPasteTool = true;

    // 便携无线网络监测终端 HUD 检测间隔（tick）/ Portable wireless network monitor HUD detection interval (ticks)
    // 数值越小检测与发包越频繁 / Smaller value = more frequent detection and packet sending
    // 仅影响便携终端 HUD，不影响无线能量监视器（MTE）与网络信息屏（它们固定 100t）
    // Only affects the portable terminal HUD; the wireless energy monitor (MTE) and network
    // info panel are unaffected (fixed 100t).
    // 警告：过小的值会高频向服务端发包并触发服务端持有校验背包扫描，增加负担。
    // Warning: too small a value sends packets to the server at high frequency and triggers
    // server-side held-item validation inventory scans, increasing load.
    // 默认 50 ticks = 2.5 秒 / Default 50 ticks = 2.5 seconds
    // 需重启生效 / Requires restart
    public static int hudUpdateInterval = 50;

    // HUD 水平偏移 / HUD horizontal offset
    // 正值 = HUD 向右移动，负值 = HUD 向左移动 / positive = shift right, negative = shift left
    // 默认 0 = 无偏移 / Default 0 = no offset
    public static int hudXOffset = 0;

    // HUD 垂直偏移 / HUD vertical offset
    // 正值 = HUD 向上移动，负值 = HUD 向下移动 / positive = shift up, negative = shift down
    // 注意：屏幕坐标系 Y 向下为正，此处正值语义为"上移"，与屏幕坐标相反，
    // 渲染时将通过减去该值反转坐标（hudY = baseY - hudYOffset）。
    // Note: screen Y axis points downward; positive here means "up" (opposite to screen coords),
    // renderer inverts it by subtraction (hudY = baseY - hudYOffset).
    // 默认 0 = 无偏移 / Default 0 = no offset
    public static int hudYOffset = 0;

    // HUD 缩放比例 / HUD scale ratio
    // 1.0 = 默认大小，>1.0 放大，<1.0 缩小 / 1.0 = default size, >1.0 enlarge, <1.0 shrink
    // 渲染时以 HUD 基准点为缩放原点，避免缩放后位置漂移。
    // Renderer uses HUD base point as scale origin to prevent position drift.
    // 默认 1.0 = 默认大小 / Default 1.0 = default size
    public static float hudScale = 1.0f;

    public static boolean hudChargeEnabled = true;
    public static boolean hudEUEnabled = true;
    public static boolean hudInstantEnabled = true;
    public static boolean hudAverageEnabled = true;
    public static int hudPanelWidth = 220;
    public static int hudPinnedRows = 4;
    public static int hudRotationSeconds = 5;
    public static int hudRenderMode = 0;
    public static boolean hudCompact = false;
    public static boolean hudTierEnabled = true;
    public static boolean hudAEAmountEnabled = true;
    public static boolean hudAERateEnabled = true;
    public static String[] hudPinnedEntries = new String[0];

    // AE2 监控采样间隔（tick）/ AE2 monitor sample interval (ticks)
    // 数值越小采样越频繁，但会增加服务器负担 / Smaller value = more frequent sampling, higher server load
    // 默认 100 ticks = 5 秒 / Default 100 ticks = 5 seconds
    public static int aeSampleInterval = 100;

    // AE2 实时监控最大监视项数 / AE2 real-time monitor max items
    // 限制单个信息屏可同时监视的物品与流体总数 / Limits total items + fluids per panel
    // 默认 64 / Default 64
    public static int aeMaxMonitoredItems = 64;

    // 是否启用 AE2 走势图 / Enable AE2 chart
    // 关闭后不再采集 AE 监控数据 / Disables AE monitoring data sampling when false
    // 默认 true / Default true
    public static boolean aeChartEnabled = true;

    // 每个已桥接量子节点实际扣能（AE/t），不受 AE 全局功耗倍率影响；重启应用。
    // Actual stored AE consumed per bridged quantum node per tick, independent of AE's power multiplier.
    // 默认 10；重启应用 / Default 10; restart required
    public static double quantumNodeIdlePowerUsage = 10.0D;

    /** Server authority; false temporarily bypasses quantum security without deleting pairing metadata. */
    public static boolean quantumSafetyEnabled = true;

    // 每个有效量子并入方块额外实际扣能（AE/t），不受 AE 倍率影响，与原设备原生功耗独立叠加。
    // Actual additional stored AE consumed per incorporated block per tick, independent of AE's multiplier.
    // 默认 50；重启应用 / Default 50; restart required
    public static double quantumIncorporationIdlePowerUsage = 50.0D;

    /** Server-wide charge and completion messages can be configured independently. */
    public static boolean quantumMigrationStartAnnouncement = true;
    public static boolean quantumMigrationSuccessAnnouncement = true;

    // 量子终端装配端是否枚举全量字段（O2-18）
    // GUI（v1.6.9 紧凑化 + O2-17 短回包）只消费 9 个字段；能量四项/存储字节/设备列表枚举
    // 为死负载，每 100t 每锚点执行一次。默认 false 跳过（代码保留不删，审计模式仍可开启）。
    public static boolean quantumTerminalAssembleFullData = false;

    // 性能审计开关 / Performance audit switch (v1.6.19 新增)
    // 默认 false：完全静默；开启后按 performanceAuditIntervalMinutes（默认 10 分钟）向日志输出 TPS/本mod每tick耗时/交互计数报告
    // Default false: fully silent; when enabled, reports TPS/mod mspt/interaction counts per
    // performanceAuditIntervalMinutes (default 10 minutes)
    // 需重启生效 / Requires restart
    public static boolean performanceAuditEnabled = false;

    // 性能审计报告周期（分钟）/ Performance audit report interval in minutes (v1.6.20 新增)
    // 默认 10 分钟，范围 1~60，需重启生效 / Default 10 minutes, range 1-60, requires restart
    public static int performanceAuditIntervalMinutes = 10;

    // 网络信息屏历史数据保留天数 / Network info panel history retention days (v1.5.15 新增)
    // 超过此天数未采样的玩家数据集将在服务器启动时被清理，释放内存。
    // 0 = 永不清理（不推荐，长期运行会内存泄漏）。
    // Network info panel history retention days. Datasets not sampled within this many days
    // will be cleaned up at server startup to release memory. 0 = never clean (not recommended).
    // 默认 7 天 / Default 7 days
    public static int keepHistoryDays = 7;

    // 设备信息终端采样间隔（秒）/ Device info terminal sample interval (seconds)
    // 每台绑定机器的 EU/t FIFO 采样节奏（60 点 FIFO 计算平均）。值越小数据越实时，服务器负担越大。
    // Sample cadence of the EU/t FIFO (60 points) per bound machine. Smaller = more real-time, higher server load.
    // 默认 10 秒，范围 1~3600，需重启生效 / Default 10, range 1-3600, requires restart
    public static int deviceSampleIntervalSeconds = 10;

    // 设备信息终端传送经验等级消耗 / Device info terminal teleport XP level cost
    // 从终端列表传送到机器位置时扣除的经验等级。0 = 传送免费，GUI 传送按钮只显示图标不显示数字。
    // XP levels deducted when teleporting to a machine from the terminal list. 0 = free,
    // the GUI teleport button then shows the icon only, without the number.
    // 默认 3，范围 0~1000 / Default 3, range 0-1000
    public static int deviceTeleportXPCost = 1;

    // 单台设备信息终端最大绑定机器数 / Max bound machines per device info terminal
    // 右击绑定 / 放置自动绑定 / 扫描录入共用此上限，超限拒绝并聊天提示。
    // Hard cap shared by manual bind / auto bind on place / scan import; exceeding rejects with a chat message.
    // 默认 1024，范围 16~65536 / Default 1024, range 16-65536
    public static int deviceTerminalMaxMachines = 1024;

    /**
     * 同步主配置文件 (gtswn.cfg)
     * <p>
     * 仅处理 MTE ID 偏移等基础配置项。从磁盘读取配置并更新静态变量，如果配置有变动则自动保存。
     *
     * @param configFile 配置文件对象 (config/gtswn/gtswn.cfg)
     */
    public static void synchronizeConfiguration(File configFile) {
        mainConfigFile = configFile;
        Configuration configuration = new Configuration(configFile);

        Property testHarnessOptIn = configuration.get(
            "testworld",
            "enableAgentTestHarness",
            false,
            "Explicitly opt in to the agent-only test harness. Default false: no test dimension, listeners, probes or report worker. Edit this key manually and restart Minecraft/server. Legacy testworld.enabled is ignored.");
        testHarnessOptIn.setRequiresMcRestart(true);
        testDimensionEnabled = testHarnessOptIn.getBoolean(false);
        if (configuration.hasKey("testworld", "enabled")) configuration.get(
            "testworld",
            "enabled",
            false).comment = "Deprecated and ignored. Only enableAgentTestHarness grants explicit opt-in after restart.";
        testDimensionId = configuration.getInt(
            "dimensionId",
            "testworld",
            19871,
            1024,
            Integer.MAX_VALUE,
            "Stable debug dimension ID. Conflicts disable the laboratory; no automatic remapping (requires restart).");

        metaIdOffset = configuration.getInt(
            "metaIdOffset",
            Configuration.CATEGORY_GENERAL,
            metaIdOffset,
            -5000,
            5000,
            "应用于 MTE ID 基准值的偏移量 (用于预留 ID 区间)");

        // 性能审计开关 / Performance audit switch
        performanceAuditEnabled = configuration.getBoolean(
            "performanceAuditEnabled",
            Configuration.CATEGORY_GENERAL,
            performanceAuditEnabled,
            "性能审计开关 / Performance audit switch\n"
                + "默认 false：完全静默；开启后按 performanceAuditIntervalMinutes（默认 10 分钟）向日志输出 TPS/本mod每tick耗时/交互计数报告，需重启生效 / Default false: fully silent; when enabled, reports TPS/mod mspt/interaction counts per performanceAuditIntervalMinutes (default 10 minutes, requires restart)");

        // 性能审计报告周期 / Performance audit report interval
        performanceAuditIntervalMinutes = configuration.getInt(
            "performanceAuditIntervalMinutes",
            Configuration.CATEGORY_GENERAL,
            performanceAuditIntervalMinutes,
            1,
            60,
            "性能审计报告周期（分钟）/ Performance audit report interval (minutes)");

        // 设备信息终端采样间隔（秒）/ Device info terminal sample interval (seconds)
        deviceSampleIntervalSeconds = configuration.getInt(
            "deviceSampleIntervalSeconds",
            Configuration.CATEGORY_GENERAL,
            deviceSampleIntervalSeconds,
            1,
            3600,
            "设备信息终端采样间隔（秒），每台绑定机器的 EU/t FIFO 采样节奏 / Device info terminal sample "
                + "interval in seconds (EU/t FIFO cadence per bound machine)\n"
                + "默认 10 秒，范围 1~3600，需重启生效 / Default 10, range 1-3600, requires restart");

        // 设备信息终端传送经验等级消耗 / Device info terminal teleport XP level cost
        deviceTeleportXPCost = configuration.getInt(
            "deviceTeleportXPCost",
            Configuration.CATEGORY_GENERAL,
            deviceTeleportXPCost,
            0,
            1000000,
            "设备信息终端传送经验等级消耗 / Device info terminal teleport XP level cost\n"
                + "默认 1，范围 0~1000000；0 = 传送免费且 GUI 按钮只显示图标 / Default 1, range 0-1000000; "
                + "0 = free, icon-only button");

        // 单台设备信息终端最大绑定机器数 / Max bound machines per device info terminal
        deviceTerminalMaxMachines = configuration.getInt(
            "deviceTerminalMaxMachines",
            Configuration.CATEGORY_GENERAL,
            deviceTerminalMaxMachines,
            16,
            65536,
            "单台设备信息终端最大绑定机器数（右击绑定/放置自动绑定/扫描录入共用上限） / Max bound "
                + "machines per device info terminal (shared cap for manual bind / auto bind / scan)\n"
                + "默认 1024，范围 16~65536 / Default 1024, range 16-65536");

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }

    /** Saves the authoritative cost to this process's gtswn.cfg, preserving unrelated settings. */
    public static boolean saveDeviceTeleportCost(int value) {
        if (mainConfigFile == null || value < 0 || value > 1000000) return false;
        try {
            Configuration configuration = new Configuration(mainConfigFile);
            configuration.get(Configuration.CATEGORY_GENERAL, "deviceTeleportXPCost", 1)
                .set(value);
            configuration.save();
            Configuration persisted = new Configuration(mainConfigFile);
            if (persisted.get(Configuration.CATEGORY_GENERAL, "deviceTeleportXPCost", -1)
                .getInt() != value) return false;
            deviceTeleportXPCost = value;
            return true;
        } catch (RuntimeException e) {
            GTSimpleWirelessNetwork.LOG.error("Could not save device terminal teleport cost", e);
            return false;
        }
    }

    /**
     * 同步无线网络配置文件 (gtswn_network.cfg)
     * <p>
     * 处理无线覆盖板的上下行损耗系数。从磁盘读取配置并更新静态变量，如果配置有变动则自动保存。
     *
     * @param configFile 配置文件对象 (config/gtswn/gtswn_network.cfg)
     */
    public static void synchronizeNetworkConfiguration(File configFile) {
        networkConfigFile = configFile;
        Configuration configuration = new Configuration(configFile);
        synchronizeMonitoringConfiguration(configuration);
        readParticleConfiguration(configuration);
        linkNodeOpacity = configuration
            .getFloat("LinkNodeOpacity", CATEGORY_CLIENT, .48F, .05F, 1F, "Transparent link node shell opacity");
        double configuredDepth = configuration
            .get(CATEGORY_CLIENT, "LinkNodeDepth", 1 / 8D, "Visual thickness: 0.0625 or 0.125 blocks")
            .getDouble();
        linkNodeDepth = configuredDepth == 1 / 16D ? 1 / 16D : 1 / 8D;
        linkNodeRelief = configuration.getFloat(
            "LinkNodeRelief",
            CATEGORY_CLIENT,
            .65F,
            -1F,
            1F,
            "Honeycomb relief: negative=concave, positive=convex");

        // 下行损耗系数 / Downlink loss ratio
        // 能源覆盖板从无线网络取电时，机器收到的 EU 不变，电网按 (1 + 此值) 倍率扣除。
        // When energy cover draws EU from wireless network, machine receives full amount;
        // network deducts (1 + this value) × EU.
        // 默认 0.15 = 电网扣 1.15 倍 / Default 0.15 = network deducts 1.15×
        downlinkLossEU = configuration.getFloat(
            "DownlinkLossEU",
            Configuration.CATEGORY_GENERAL,
            downlinkLossEU,
            0.0f,
            10.0f,
            "下行损耗系数 / Downlink loss ratio\n" + "能源覆盖板从无线网络取电时，机器收到的 EU 不变，电网按 (1 + 此值) 倍率扣除。\n"
                + "When energy cover draws EU from wireless network, machine receives full amount; network deducts (1 + this value) × EU.\n"
                + "范围 0.0-10.0，默认 0.15 = 电网扣 1.15 倍 / Range 0.0-10.0, Default 0.15 = network deducts 1.15×");

        // 上行损耗系数 / Uplink loss ratio
        // 动力覆盖板向无线网络送电时，机器扣减的 EU 不变，电网实际增加量按 (1 - 此值) 倍率计算。
        // When dynamo cover outputs EU to wireless network, machine deducts full amount;
        // network receives (1 - this value) × EU.
        // 默认 0.0 = 无损耗；1.0 = 电网净增加为 0（上传不了任何 EU）
        // Default 0.0 = no loss; 1.0 = network receives nothing (cannot upload any EU)
        uplinkLossEU = configuration.getFloat(
            "UplinkLossEU",
            Configuration.CATEGORY_GENERAL,
            uplinkLossEU,
            0.0f,
            1.0f,
            "上行损耗系数 / Uplink loss ratio\n" + "动力覆盖板向无线网络送电时，机器扣减的 EU 不变，电网实际增加量按 (1 - 此值) 倍率计算。\n"
                + "When dynamo cover outputs EU to wireless network, machine deducts full amount; network receives (1 - this value) × EU.\n"
                + "默认 0.0 = 无损耗；1.0 = 电网净增加为 0（上传不了任何 EU） / Default 0.0 = no loss; 1.0 = network receives nothing");

        secondaryUplinkLossEU = configuration.getFloat(
            "SecondaryUplinkLossEU",
            Configuration.CATEGORY_GENERAL,
            0.10f,
            0.0f,
            1.0f,
            "特殊仓室上行损耗 / Uplink loss for secondary devices (0.10 = 10%).");
        secondaryDownlinkLossEU = configuration.getFloat(
            "SecondaryDownlinkLossEU",
            Configuration.CATEGORY_GENERAL,
            0.10f,
            0.0f,
            10.0f,
            "特殊仓室下行损耗 / Downlink surcharge for secondary devices (0.10 = 10%).");
        wirelessLinkDynamoSyncIntervalTicks = configuration.getInt(
            "WirelessLinkDynamoSyncIntervalTicks",
            Configuration.CATEGORY_GENERAL,
            1600,
            1,
            Integer.MAX_VALUE,
            "无线链路动力仓上传间隔（tick） / Wireless Link Dynamo Hatch upload interval in ticks.");
        wirelessLinkEnergyCellSyncIntervalTicks = configuration.getInt(
            "WirelessLinkEnergyCellSyncIntervalTicks",
            Configuration.CATEGORY_GENERAL,
            500,
            1,
            Integer.MAX_VALUE,
            "无线链路能量元件补电间隔（tick） / Wireless Link Energy Cell refill interval in ticks.");
        wirelessLinkDenseEnergyCellSyncIntervalTicks = configuration.getInt(
            "WirelessLinkDenseEnergyCellSyncIntervalTicks",
            Configuration.CATEGORY_GENERAL,
            500,
            1,
            Integer.MAX_VALUE,
            "无线链路致密能量元件补电间隔（tick） / Wireless Link Dense Energy Cell refill interval in ticks.");
        wirelessLinkCapacitorBankSyncIntervalTicks = configuration.getInt(
            "WirelessLinkCapacitorBankSyncIntervalTicks",
            Configuration.CATEGORY_GENERAL,
            500,
            1,
            Integer.MAX_VALUE,
            "无线链路电容库补电间隔（tick） / Wireless Link Capacitor Bank refill interval in ticks.");
        wirelessLinkVibrantCapacitorBankSyncIntervalTicks = configuration.getInt(
            "WirelessLinkVibrantCapacitorBankSyncIntervalTicks",
            Configuration.CATEGORY_GENERAL,
            500,
            1,
            Integer.MAX_VALUE,
            "无线链路谐振电容库补电间隔（tick） / Wireless Link Vibrant Capacitor Bank refill interval in ticks.");

        // 链路节点交互间隔（tick）/ Link node interaction interval (ticks)
        // 基础值决定交互频率：能源链路节点每该值 tick 从无线电网补满一次、
        // 动力链路节点每该值 tick 向电网上送一次。
        // The base value decides interaction frequency: energy link nodes refill from the wireless
        // network every this many ticks, dynamo link nodes upload to the network every this many ticks.
        interactionRateTicks = configuration.getInt(
            "InteractionRateTicks",
            Configuration.CATEGORY_GENERAL,
            interactionRateTicks,
            20,
            60000,
            "链路节点交互间隔（tick）/ Link node interaction interval (ticks)\n"
                + "基础值决定交互频率——能源链路节点每该值 tick 从无线电网补满一次、动力链路节点每该值 tick 向电网上送一次。\n"
                + "公式：交互间隔 = 此值 tick。\n"
                + "警告：过小的值会导致交互过于频繁，引发性能问题（大量覆盖板高频读写电网）。\n"
                + "The base value decides interaction frequency: energy link nodes refill their buffer from the wireless network every\n"
                + "this many ticks, dynamo link nodes upload their buffer to the network every this many ticks.\n"
                + "Formula: interaction interval = this value in ticks.\n"
                + "Warning: too small a value causes overly frequent interactions and performance issues (many covers reading/writing the network at high frequency).\n"
                + "默认 600 = 30 秒 / Default 600 = 30 seconds, range 20-60000");

        // 缓冲冗余时长（tick）/ Buffer redundancy ticks
        // 冗余值决定单次缓存量：能源链路节点缓冲容量 = 电压 × 安培 ×（基础值 + 冗余值）EU。
        // The redundancy value decides the per-interaction buffer size: energy link node buffer
        // capacity = voltage × amperage × (base + redundancy) EU.
        bufferRedundancyTicks = configuration.getInt(
            "BufferRedundancyTicks",
            Configuration.CATEGORY_GENERAL,
            bufferRedundancyTicks,
            0,
            60000,
            "缓冲冗余时长（tick）/ Buffer redundancy ticks\n"
                + "冗余值决定单次缓存量。公式：能源链路节点缓冲容量 = 电压 × 安培 ×（基础值 + 冗余值）EU（tick 当量，默认 600+200=800）。\n"
                + "警告：过小的值会导致两次交互之间缓存量不足，机器可能断电。\n"
                + "The redundancy value decides the per-interaction buffer size. Formula: energy link node buffer capacity =\n"
                + "voltage × amperage × (base + redundancy) EU (tick-equivalent, default 600+200=800).\n"
                + "Warning: too small a value leaves insufficient buffer between interactions; machines may lose power.\n"
                + "默认 200 / Default 200, range 0-60000");

        // Retire the old key explicitly, including existing false values.
        configuration.getBoolean(
            "AllowCopyPasteTool",
            Configuration.CATEGORY_GENERAL,
            true,
            "Deprecated and ignored since v1.8.63: link-node configuration copying is always enabled.\n"
                + "Copied stored EU is guarded separately by tool integration.");
        allowCopyPasteTool = true;

        // 便携无线网络监测终端 HUD 检测间隔（tick）/ Portable wireless network monitor HUD detection interval (ticks)
        hudUpdateInterval = configuration.getInt(
            "HudUpdateInterval",
            Configuration.CATEGORY_GENERAL,
            hudUpdateInterval,
            1,
            600,
            "便携无线网络监测终端 HUD 检测间隔（tick）/ Portable wireless network monitor HUD detection interval (ticks)\n"
                + "数值越小检测与发包越频繁；仅影响便携终端 HUD，不影响无线能量监视器（MTE）与网络信息屏（它们固定 100t）。\n"
                + "警告：过小的值会高频向服务端发包并触发服务端持有校验背包扫描，增加负担。\n"
                + "Smaller value = more frequent detection and packet sending. Only affects the portable terminal HUD;\n"
                + "the wireless energy monitor (MTE) and network info panel stay fixed at 100t.\n"
                + "Warning: too small a value sends packets to the server at high frequency and triggers server-side\n"
                + "held-item validation inventory scans, increasing load.\n"
                + "默认 50 ticks = 2.5 秒，范围 1-600，需重启生效 / Default 50 ticks = 2.5 seconds, range 1-600, requires restart");

        // === HUD 显示参数类目（独立顶层 hud 类目，与 general 平级） ===
        // 配置项：HudXOffset / HudYOffset / HudScale
        // 设置类目注释，说明本类目用途
        configuration.setCategoryComment(CATEGORY_HUD, "HUD 显示参数（偏移与缩放）\nHUD display parameters (offset & scale)");

        // HUD 水平偏移 / HUD horizontal offset
        // 正值 = HUD 向右移动，负值 = HUD 向左移动 / positive = shift right, negative = shift left
        hudXOffset = configuration.getInt(
            "HudXOffset",
            CATEGORY_HUD,
            hudXOffset,
            -500,
            500,
            "HUD 水平偏移（像素）/ HUD horizontal offset (pixels)\n"
                + "正值 = HUD 向右移动，负值 = HUD 向左移动 / positive = shift right, negative = shift left\n"
                + "默认 0 = 无偏移 / Default 0 = no offset");

        // HUD 垂直偏移 / HUD vertical offset
        // 正值 = HUD 向上移动，负值 = HUD 向下移动 / positive = shift up, negative = shift down
        // 注意：屏幕坐标 Y 向下为正，此处正值语义为"上移"，渲染时以减法反转（hudY = baseY - hudYOffset）。
        hudYOffset = configuration.getInt(
            "HudYOffset",
            CATEGORY_HUD,
            hudYOffset,
            -500,
            500,
            "HUD 垂直偏移（像素）/ HUD vertical offset (pixels)\n"
                + "正值 = HUD 向上移动，负值 = HUD 向下移动 / positive = shift up, negative = shift down\n"
                + "注意：屏幕坐标 Y 向下为正，此处正值语义为上移（与屏幕坐标相反），渲染时以减法反转。\n"
                + "Note: screen Y points down; positive here means up (inverted at render via subtraction).\n"
                + "默认 0 = 无偏移 / Default 0 = no offset");

        // HUD 缩放比例 / HUD scale ratio
        // 1.0 = 默认大小，>1.0 放大，<1.0 缩小 / 1.0 = default, >1.0 enlarge, <1.0 shrink
        hudScale = configuration.getFloat(
            "HudScale",
            CATEGORY_HUD,
            hudScale,
            0.2f,
            5.0f,
            "HUD 缩放比例 / HUD scale ratio\n"
                + "1.0 = 默认大小，>1.0 放大，<1.0 缩小 / 1.0 = default size, >1.0 enlarge, <1.0 shrink\n"
                + "渲染时以 HUD 基准点为缩放原点，避免位置漂移 / Renderer uses HUD base point as scale origin to prevent drift\n"
                + "范围 0.2-5.0，默认 1.0 / Range 0.2-5.0, Default 1.0");

        // 控制 hud 类目内 key 的显示顺序：X偏移 → Y偏移 → 缩放
        hudChargeEnabled = configuration
            .getBoolean("HudChargeEnabled", CATEGORY_HUD, hudChargeEnabled, "显示充电状态 / Show charging status");
        hudEUEnabled = configuration
            .getBoolean("HudEUEnabled", CATEGORY_HUD, hudEUEnabled, "显示电网电量 / Show network energy");
        hudInstantEnabled = configuration
            .getBoolean("HudInstantEnabled", CATEGORY_HUD, hudInstantEnabled, "显示瞬时功率 / Show instantaneous power");
        hudAverageEnabled = configuration
            .getBoolean("HudAverageEnabled", CATEGORY_HUD, hudAverageEnabled, "显示平均功率 / Show average power");
        hudPanelWidth = configuration.getInt("HudPanelWidth", CATEGORY_HUD, 220, 100, 600, "HUD width");
        hudPinnedRows = configuration.getInt("HudPinnedRows", CATEGORY_HUD, 4, 1, 16, "Pinned row count");
        hudRotationSeconds = configuration
            .getInt("HudRotationSeconds", CATEGORY_HUD, 5, 1, 120, "Pinned page rotation seconds");
        hudRenderMode = configuration.getInt("HudRenderMode", CATEGORY_HUD, 0, 0, 2, "0=text, 1=cards, 2=charts");
        hudCompact = configuration.getBoolean("HudCompact", CATEGORY_HUD, false, "Compact network labels");
        hudTierEnabled = configuration.getBoolean("HudTierEnabled", CATEGORY_HUD, true, "Show voltage tier");
        hudAEAmountEnabled = configuration.getBoolean("HudAEAmountEnabled", CATEGORY_HUD, true, "Show AE amounts");
        hudAERateEnabled = configuration.getBoolean("HudAERateEnabled", CATEGORY_HUD, true, "Show AE rates");
        hudPinnedEntries = configuration.get(CATEGORY_HUD, "HudPinnedEntries", new String[0])
            .getStringList();
        if (hudPinnedEntries.length > 128) hudPinnedEntries = Arrays.copyOf(hudPinnedEntries, 128);
        configuration.setCategoryPropertyOrder(
            CATEGORY_HUD,
            new ArrayList<>(
                Arrays.asList(
                    "HudXOffset",
                    "HudYOffset",
                    "HudScale",
                    "HudChargeEnabled",
                    "HudEUEnabled",
                    "HudInstantEnabled",
                    "HudAverageEnabled")));

        // v1.8.15 及更早版本 saveHudConfiguration 的 get 参数序 bug 会把 HUD 值写进垃圾类目，
        // 此处加载时一次性迁移回 [hud] 并清理垃圾类目（详见 migrateLegacyHudCategories）。
        migrateLegacyHudCategories(configuration);

        // === 网络信息屏历史数据保留配置类目（v1.5.15 新增，独立顶层 network_info 类目） ===
        configuration.setCategoryComment(
            CATEGORY_NETWORK_INFO,
            "网络信息屏历史数据保留配置 / Network info panel history retention configuration\n"
                + "控制长期未活跃玩家数据集的清理策略 / Controls cleanup of inactive player datasets");

        // 网络信息屏历史数据保留天数 / Network info panel history retention days
        // 0 = 永不清理；超过此天数未采样的玩家数据将在服务器启动时清理
        keepHistoryDays = configuration.getInt(
            "keepHistoryDays",
            CATEGORY_NETWORK_INFO,
            keepHistoryDays,
            0,
            365,
            "网络信息屏历史数据保留天数 / Network info panel history retention days\n"
                + "超过此天数未采样的玩家数据将在服务器启动时清理 / Datasets not sampled within this many days will be cleaned at server startup\n"
                + "0=永不清理（默认7天）/ 0=never clean (Default 7 days)");

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }

    /**
     * 持久化客户端运行时 HUD 参数。
     *
     * @return 保存成功返回 true；配置文件路径未初始化或保存失败返回 false
     */
    public static boolean saveHudConfiguration() {
        if (networkConfigFile == null) {
            return false;
        }
        try {
            Configuration configuration = new Configuration(networkConfigFile);
            configuration.get("general", "HudUpdateInterval", hudUpdateInterval)
                .set(hudUpdateInterval);
            configuration.get(CATEGORY_HUD, "HudPanelWidth", hudPanelWidth)
                .set(hudPanelWidth);
            configuration.get(CATEGORY_HUD, "HudPinnedRows", hudPinnedRows)
                .set(hudPinnedRows);
            configuration.get(CATEGORY_HUD, "HudRotationSeconds", hudRotationSeconds)
                .set(hudRotationSeconds);
            configuration.get(CATEGORY_HUD, "HudRenderMode", hudRenderMode)
                .set(hudRenderMode);
            configuration.get(CATEGORY_HUD, "HudCompact", hudCompact)
                .set(hudCompact);
            configuration.get(CATEGORY_HUD, "HudTierEnabled", hudTierEnabled)
                .set(hudTierEnabled);
            configuration.get(CATEGORY_HUD, "HudAEAmountEnabled", hudAEAmountEnabled)
                .set(hudAEAmountEnabled);
            configuration.get(CATEGORY_HUD, "HudAERateEnabled", hudAERateEnabled)
                .set(hudAERateEnabled);
            configuration.get(CATEGORY_HUD, "HudPinnedEntries", hudPinnedEntries)
                .set(hudPinnedEntries);
            configuration.setCategoryComment(CATEGORY_HUD, "HUD 显示参数（偏移与缩放）\nHUD display parameters (offset & scale)");
            // 注意：Configuration.get 的参数序是 (category, key, ...)，与 getInt(name, category, ...) 相反；
            // v1.8.15 及更早版本此处两个参数颠倒，值被写进垃圾类目而非 [hud]（迁移清理见 migrateLegacyHudCategories）。
            configuration
                .get(CATEGORY_HUD, "HudXOffset", hudXOffset, "HUD 水平偏移（像素）/ HUD horizontal offset (pixels)", -500, 500)
                .set(hudXOffset);
            configuration
                .get(CATEGORY_HUD, "HudYOffset", hudYOffset, "HUD 垂直偏移（像素）/ HUD vertical offset (pixels)", -500, 500)
                .set(hudYOffset);
            configuration.get(CATEGORY_HUD, "HudScale", (double) hudScale, "HUD 缩放比例 / HUD scale ratio", 0.2, 5.0)
                .set((double) hudScale);
            configuration.get(CATEGORY_HUD, "HudChargeEnabled", hudChargeEnabled)
                .set(hudChargeEnabled);
            configuration.get(CATEGORY_HUD, "HudEUEnabled", hudEUEnabled)
                .set(hudEUEnabled);
            configuration.get(CATEGORY_HUD, "HudInstantEnabled", hudInstantEnabled)
                .set(hudInstantEnabled);
            configuration.get(CATEGORY_HUD, "HudAverageEnabled", hudAverageEnabled)
                .set(hudAverageEnabled);
            if (configuration.hasChanged()) {
                configuration.save();
            }
            return true;
        } catch (RuntimeException e) {
            GTSimpleWirelessNetwork.LOG.error("[配置] 保存 HUD 配置失败（配置文件不可写或已损坏，客户端 HUD 参数未持久化）", e);
            return false;
        }
    }

    /**
     * 迁移 v1.8.15 及更早版本 {@link #saveHudConfiguration} 参数序 bug 产生的垃圾类目。
     * <p>
     * 旧实现把 {@link Configuration#get} 的 category 与 key 两个参数颠倒（get 的参数序为
     * {@code (category, key, ...)}，与 {@code getInt(name, category, ...)} 相反），每次保存都把 HUD 值
     * 写进垃圾类目 {@code [HudXOffset]/[HudYOffset]/[HudScale]}（其下属性键名为 hud），而 [hud] 类目
     * 始终停留在首次加载落盘的默认值，客户端重启后 HUD 位置随之归位。此处在加载时把垃圾类目中的值
     * 迁移回 [hud] 类目并删除垃圾类目（一次性，删除后不再触发）。
     */
    private static void migrateLegacyHudCategories(Configuration configuration) {
        String[] legacyCategoryNames = { "HudXOffset", "HudYOffset", "HudScale" };
        for (String legacyName : legacyCategoryNames) {
            if (!configuration.hasCategory(legacyName)) {
                continue;
            }
            ConfigCategory legacyCategory = configuration.getCategory(legacyName);
            Property legacyProperty = legacyCategory.get(CATEGORY_HUD);
            if (legacyProperty != null) {
                try {
                    switch (legacyName) {
                        case "HudXOffset":
                            hudXOffset = Math.max(-500, Math.min(500, legacyProperty.getInt(hudXOffset)));
                            configuration
                                .get(
                                    CATEGORY_HUD,
                                    "HudXOffset",
                                    hudXOffset,
                                    "HUD 水平偏移（像素）/ HUD horizontal offset (pixels)",
                                    -500,
                                    500)
                                .set(hudXOffset);
                            break;
                        case "HudYOffset":
                            hudYOffset = Math.max(-500, Math.min(500, legacyProperty.getInt(hudYOffset)));
                            configuration
                                .get(
                                    CATEGORY_HUD,
                                    "HudYOffset",
                                    hudYOffset,
                                    "HUD 垂直偏移（像素）/ HUD vertical offset (pixels)",
                                    -500,
                                    500)
                                .set(hudYOffset);
                            break;
                        default:
                            hudScale = (float) Math.max(0.2, Math.min(5.0, legacyProperty.getDouble(hudScale)));
                            configuration
                                .get(
                                    CATEGORY_HUD,
                                    "HudScale",
                                    (double) hudScale,
                                    "HUD 缩放比例 / HUD scale ratio",
                                    0.2,
                                    5.0)
                                .set((double) hudScale);
                            break;
                    }
                    GTSimpleWirelessNetwork.LOG
                        .info("[配置] 已把旧版参数序 bug 产生的垃圾类目 [{}] 中的 HUD 值迁移回 [{}] 类目", legacyName, CATEGORY_HUD);
                } catch (RuntimeException e) {
                    GTSimpleWirelessNetwork.LOG.warn("[配置] 旧版垃圾类目 [{}] 中的 HUD 值无法解析，跳过迁移", legacyName, e);
                }
            }
            configuration.removeCategory(legacyCategory);
        }
    }

    /**
     * 同步 AE2 网络监视配置文件
     * <p>
     * 处理 AE2 信息屏的采样间隔、最大监视项数与启用开关（B2-11：移除零消费的 aeMaxSamplePoints 死配置，
     * 实际容量由 {@code WindowChain.CAPACITY} 固定 61，Forge 对配置文件残留键静默忽略）。
     * 从传入的 {@link Configuration} 中读取 {@code [ae2]} 类目，更新静态变量；
     * 如果配置有变动则自动保存。
     *
     * @param configuration 已打开的 AE2 配置 {@link Configuration} 对象
     */
    public static void synchronizeAEConfiguration(Configuration configuration) {
        aeConfigFile = configuration.getConfigFile();
        // 设置 [ae2] 类目注释 / Set [ae2] category comment
        configuration.setCategoryComment(
            CATEGORY_AE2,
            "AE2 网络监视配置 / AE2 network monitoring configuration\n"
                + "AE 信息屏采样与走势图参数 / AE panel sampling and chart parameters");

        // AE2 监控采样间隔（tick）/ AE2 monitor sample interval (ticks)
        aeSampleInterval = configuration.getInt(
            "aeSampleInterval",
            CATEGORY_AE2,
            aeSampleInterval,
            1,
            6000,
            "AE2 监控采样间隔（tick）/ AE2 monitor sample interval (ticks)\n"
                + "数值越小采样越频繁，但会增加服务器负担 / Smaller value = more frequent sampling, higher server load\n"
                + "默认 100 ticks = 5 秒 / Default 100 ticks = 5 seconds");

        // AE2 实时监控最大监视项数 / AE2 real-time monitor max items
        aeMaxMonitoredItems = configuration.getInt(
            "aeMaxMonitoredItems",
            CATEGORY_AE2,
            aeMaxMonitoredItems,
            1,
            256,
            "AE2 实时监控最大监视项数 / AE2 real-time monitor max items\n"
                + "限制单个信息屏可同时监视的物品与流体总数 / Limits total items + fluids per panel\n"
                + "默认 64 / Default 64");

        // 是否启用 AE2 走势图 / Enable AE2 chart
        aeChartEnabled = configuration.getBoolean(
            "aeChartEnabled",
            CATEGORY_AE2,
            aeChartEnabled,
            "是否启用 AE2 走势图 / Enable AE2 chart\n" + "关闭后不再采集 AE 监控数据 / Disables AE monitoring data sampling when false\n"
                + "默认 true / Default true");

        // ME 网络量子节点实际扣能（AE/t）/ Actual stored AE consumed per quantum node per tick
        // getFloat 返回 float， widening 赋值给 double 字段；默认值随字段初值 10.0
        quantumNodeIdlePowerUsage = configuration.getFloat(
            "quantumNodeIdlePowerUsage",
            CATEGORY_AE2,
            (float) quantumNodeIdlePowerUsage,
            0.0F,
            10000.0F,
            "每个已桥接量子节点实际扣能（AE/t）/ Actual stored AE consumed per bridged quantum node per tick\n"
                + "不受 AE 全局功耗倍率影响 / Independent of AE's global power multiplier\n"
                + "默认 10；重启应用 / Default 10; restart required");

        quantumIncorporationIdlePowerUsage = configuration.getFloat(
            "quantumIncorporationIdlePowerUsage",
            CATEGORY_AE2,
            (float) quantumIncorporationIdlePowerUsage,
            0.0F,
            10000.0F,
            "每个有效量子并入方块额外实际扣能（AE/t）/ Actual additional stored AE consumed per connected incorporated block per tick\n"
                + "仅附加费用不受 AE 倍率影响；原设备与频道仍按 AE 原生规则计费 / Only this surcharge ignores AE's multiplier; device and channel draw follow native AE rules\n"
                + "不额外占用频道；默认 50；重启应用 / No extra channels; default 50; restart required");

        quantumMigrationStartAnnouncement = configuration.getBoolean(
            "quantumMigrationStartAnnouncement",
            CATEGORY_AE2,
            true,
            "广播量子网络迁移蓄力开始（每玩家每三分钟最多一次）/ Broadcast quantum migration charge starts (once per player per three minutes)");
        quantumMigrationSuccessAnnouncement = configuration.getBoolean(
            "quantumMigrationSuccessAnnouncement",
            CATEGORY_AE2,
            true,
            "广播量子网络迁移成功 / Broadcast completed quantum network migrations");

        quantumSafetyEnabled = configuration.getBoolean(
            "quantumSafetyEnabled",
            CATEGORY_AE2,
            true,
            "量子网络安全总开关；控制器网络默认 OFF，由终端界面显式开启 / Master quantum security switch; each controller network defaults OFF and is enabled explicitly in its terminal UI\n"
                + "false = 临时恢复访问，不删除网络、配对或安全锁定记录 / false = recovery access without deleting networks, pairings or security latches\n"
                + "默认 true；管理员可用 /gtswn safety on|off 实时修改并保存 / Default true; OP command /gtswn safety on|off applies and saves immediately");

        // 量子终端装配端是否枚举全量字段 / Assemble full quantum terminal data (O2-18)
        quantumTerminalAssembleFullData = configuration.getBoolean(
            "quantumTerminalAssembleFullData",
            CATEGORY_AE2,
            quantumTerminalAssembleFullData,
            "量子终端装配端是否枚举 GUI 已不消费的能量/存储/设备列表字段 / "
                + "Assemble energy/storage/device-list fields no longer consumed by the compact GUI\n"
                + "false = 跳过死负载枚举（默认，推荐）/ false = skip dead-load enumeration (default, recommended)\n"
                + "true = 审计模式保留诊断价值，未来 GUI 回扩时使用 / true = audit mode for diagnostics or future GUI expansion");

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }

    /** Persist first and verify: Forge Configuration.save() logs and swallows IO failures. */
    public static boolean saveQuantumSafetyEnabled(boolean enabled) {
        if (aeConfigFile == null) return false;
        try {
            Configuration configuration = new Configuration(aeConfigFile);
            configuration.get(CATEGORY_AE2, "quantumSafetyEnabled", true)
                .set(enabled);
            configuration.save();
            if (!aeConfigFile.isFile()) return false;
            Configuration persisted = new Configuration(aeConfigFile);
            if (!persisted.hasKey(CATEGORY_AE2, "quantumSafetyEnabled")
                || persisted.get(CATEGORY_AE2, "quantumSafetyEnabled", !enabled)
                    .getBoolean() != enabled)
                return false;
            quantumSafetyEnabled = enabled;
            return true;
        } catch (RuntimeException e) {
            GTSimpleWirelessNetwork.LOG.error("Could not save quantum safety setting", e);
            return false;
        }
    }
}
