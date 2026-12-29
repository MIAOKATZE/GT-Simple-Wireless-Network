# GTSWN

- 复用 Core 的任务预检与恢复、相机和切层、原子发布与原生 Tooltip。监控部署见 [DASHBOARD.md](DASHBOARD.md)。
- 用 `python -B -X utf8 tools/verify_gtswn_boundaries.py` 检查边界，完整工作区加 `--with-mod-lint`。单测用 `python -B -X utf8 -m unittest tools/tests/test_verify_gtswn_boundaries.py`。
- 实机见独立 `MiaoTestLab/README.md` 与 `plan/MiaoTestLab.md`。普通业务包与 Core 用独占副本。已有用例核对受信版本锁，新包先重算候选输入锁。脚本可热重载，独立复验后核对恢复。夹具与诊断留在套件，业务源码只保留正常 JVM 测试和玩家监控。
