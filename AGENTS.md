# GT-Simple-Wireless-Network (GTSWN) 约定与能力活地图

## 核心边界
1. 版本与依赖以 `gradle.properties`、`dependencies.gradle` 与 `GTSimpleWirelessNetwork.java` 的 `@Mod` 为准，不硬编码旧版本号。
2. 主类保持 `required-before:gregtech` 与 `required-after:appliedenergistics2`；`BetterQuesting`/`Baubles` 为可选排序依赖。
3. 复用 `MIAOKATZE-Core`，不在 GTSWN 另造轮子：`QuestDefinitionPreflight`/`QuestPackPreflight`/`QuestProgressRecovery`、`Camera*`/`OrthographicProjection`/`HeightSlice`、`AtomicFilePublisher`、`TooltipPages`/`NativeTooltip*`。
4. 门禁：`python -B -X utf8 tools/verify_gtswn_boundaries.py`（单仓独立检出；CodeGT 全仓加 `--with-mod-lint`）、`python -B -X utf8 -m unittest tools/tests/test_verify_gtswn_boundaries.py`；实机见 `plan/测试维度指南.md`。

## 内部主入口
- 主入口：`com.miaokatze.gtswn.main.GTSimpleWirelessNetwork`
- 业务与桥接：`common/*`、`client/*`、`crossmod/*`
