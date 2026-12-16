# 机器清单（脱敏）

本审查在本机离线执行，只读 JAR 与字节码，未安装、未启动游戏。下表只保留可复现所需指纹与工具版本，不含本机绝对路径、账号或凭据。原件位置可用环境变量覆盖（见 `audit-enigmatic-loot.cjs` 头部注释），换机按 `DEPENDENCIES.md` 指定路径放置。

## 锁定原件（SHA-256，小写）

| 名称 | 文件 | SHA-256 |
| --- | --- | --- |
| Enigmatic Legacy 2.30.1 | `EnigmaticLegacy-2.30.1.jar` | `cf8488350ccb03fdc5e1f3508a30137234b6dc85ea258b9ee37ceaa485f34024` |
| When Dungeons Arise 2.1.58 | `DungeonsArise-1.20.x-2.1.58-release.jar` | `f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90` |
| DimDoors 5.4.4 | `dimdoors-5.4.4-1.20.1-forge.jar` | `ee8193a36d07827e52d540a81d07460e3b47a0bda6366adef1873d9b02a83b52` |
| Minecraft 1.20.1 client | `client.jar` | `56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f` |
| Forge 1.20.1-47.4.10（SRG） | `forge-1.20.1-47.4.10-srg.jar` | `957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f` |

## 工具链

| 项 | 版本 |
| --- | --- |
| JDK（javap） | 17.0.20.1 |
| Node.js | 26.13.1 |
| 环境变量 | `JAVA_HOME` 指向 JDK 17；`MOZU_EL_JAR` / `MOZU_WDA_JAR` / `MOZU_DD_JAR` 必填，`MOZU_MC_JAR` / `MOZU_FORGE_SRG_JAR` / `MOZU_EL_CONFIG` 可选 |

## 本机核对

原整合包实例已安装 Enigmatic Legacy，`config/enigmaticlegacy-common.omniconf` 中 `CustomDungeonLootEnabled=true`、`CustomLootEarthHeartChance=0.03`，对照注册注解的 29 个物品配置键均为 true。该配置只代表本次读取的实例。本轮未安装新包、未启动游戏，未收录整份配置或日志。

## 复算

在仓库根目录执行，先指定上表中的三份模组文件。脚本还会读取桥接源文件中的替换规则、地牢目录和金门引用。缺原件、摘要不符或受检指令变更均会报错。

```text
node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs
node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs --check-config
node --test work/l13/enigmatic-loot-review/audit-enigmatic-loot.test.cjs work/l13/wda-loot-repair.test.cjs
```

原版 client 与 Forge SRG 默认取本地 ForgeGradle 缓存。仅在明确重建脱敏清单时传 `--write`。
