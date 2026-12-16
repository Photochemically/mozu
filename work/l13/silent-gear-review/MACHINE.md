# 机器清单（脱敏）

本审查在本机离线执行，只读 JAR 与字节码，未安装、未启动游戏。下表只保留可复现所需指纹与工具版本，不含本机绝对路径、账号或凭据。原件位置可用环境变量覆盖（见 `audit-silent-gear.cjs` 头部注释），换机按 `DEPENDENCIES.md` 指定路径放置。

## 锁定原件（SHA-256，小写）

| 名称 | 文件 | SHA-256 |
| --- | --- | --- |
| Silent Gear 3.6.7 | `silent-gear-1.20.1-3.6.7.jar` | `0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a` |
| Silent Lib 8.0.0 | `silent-lib-1.20.1-8.0.0.jar` | `9ca45fb6d723474d145227bed27dd1791cca30ac96fd8f05084417b0779e0e01` |
| When Dungeons Arise 2.1.58 | `DungeonsArise-1.20.x-2.1.58-release.jar` | `f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90` |
| Forge 1.20.1-47.4.10（SRG） | `forge-1.20.1-47.4.10-srg.jar` | `957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f` |

原版 1.20.1 客户端 SHA-256 为 `56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f`，用于查原版子表。可通过 `MOZU_MC_JAR` 指向本地原件。

## 工具链

| 项 | 版本 |
| --- | --- |
| JDK（javap） | 17.0.20.1 |
| Node.js | 26.13.1 |
| 环境变量 | `JAVA_HOME` 指向 JDK 17；`MOZU_SILENT_GEAR_JAR` / `MOZU_SILENT_LIB_JAR` / `MOZU_WDA_JAR` / `MOZU_FORGE_SRG_JAR` 可覆盖原件位置 |

## 本机核对

原整合包实例已安装 Silent Gear，且有 `silentgear-common.toml` 和 `silentgear-client.toml`。通用配置中检出开局图纸和筋的掉落设置。本轮没有安装新包，也没有启动游戏。仅保留脱敏结论，未收录整份配置、JAR 或日志。

## 复算

先将 `JAVA_HOME` 与三个模组 JAR 环境变量指向上述原件。在仓库根目录执行，缺原件、摘要不符或指令变更均会报错。

```text
node work/l13/silent-gear-review/audit-silent-gear.cjs --check-instance
node --test work/l13/silent-gear-review/audit-silent-gear.test.cjs
```

Forge SRG 与原版客户端默认取本地 ForgeGradle 缓存。仅在明确重建脱敏清单时传 `--write`。带 `--check-instance` 时使用 Silent Gear 所在 mods 目录及其同级 config 和 kubejs，验证筋的配置、神化冒险设置、目标表与缺表的顶层资源路径。离线原件复算可以省略此参数。
