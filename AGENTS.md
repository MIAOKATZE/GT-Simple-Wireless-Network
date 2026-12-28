# GT-Simple-Wireless-Network (GTSWN) 约定与能力活地图

## 核心边界
1. 版本与依赖以 `gradle.properties`、`dependencies.gradle` 与 `GTSimpleWirelessNetwork.java` 的 `@Mod` 为准，不硬编码旧版本号。
2. 主类保持 `required-before:gregtech` 与 `required-after:appliedenergistics2`；`BetterQuesting`/`Baubles` 为可选排序依赖。
3. 复用 `MIAOKATZE-Core`，不在 GTSWN 另造轮子：`QuestDefinitionPreflight`/`QuestPackPreflight`/`QuestProgressRecovery`、`Camera*`/`OrthographicProjection`/`HeightSlice`、`AtomicFilePublisher`、`TooltipPages`/`NativeTooltip*`。
4. 门禁运行 `python -B -X utf8 tools/verify_gtswn_boundaries.py`（CodeGT 全仓加 `--with-mod-lint`）和 `python -B -X utf8 -m unittest tools/tests/test_verify_gtswn_boundaries.py`。
5. 实机见独立私仓 `MiaoTestLab/README.md` 和 `plan/MiaoTestLab.md`。普通业务包和 Core 用独占副本。脚本支持热重载，无需重启客户端或服务器。独立复验后核对恢复。已有用例按受信版本锁复核，新包须先重算候选输入锁。旧测试维度、命令、开关与替换包均已退役，旧资料只供追溯。场地、夹具和诊断放在独立套件内。业务源码保留正常 JVM 测试和面向玩家的监控，不植入测试观察分支。

## 内部主入口
- 主入口：`com.miaokatze.gtswn.main.GTSimpleWirelessNetwork`
- 业务与桥接：`common/*`、`client/*`、`crossmod/*`
