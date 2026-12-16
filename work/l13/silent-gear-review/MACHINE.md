# 机器清单（脱敏）

本审查在本机离线执行，只读 JAR 与字节码，未安装、未启动游戏。下表只保留可复现所需指纹与工具版本，不含本机绝对路径、账号或凭据。原件位置可用环境变量覆盖（见 `audit-silent-gear.cjs` 头部注释），换机按 `DEPENDENCIES.md` 指定路径放置。

## 锁定原件（SHA-256，小写）

| 名称 | 文件 | SHA-256 |
| --- | --- | --- |
| Silent Gear 3.6.7 | `silent-gear-1.20.1-3.6.7.jar` | `0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a` |
| Silent Lib 8.0.0 | `silent-lib-1.20.1-8.0.0.jar` | `9ca45fb6d723474d145227bed27dd1791cca30ac96fd8f05084417b0779e0e01` |
| When Dungeons Arise 2.1.58 | `DungeonsArise-1.20.x-2.1.58-release.jar` | `f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90` |
| Forge 1.20.1-47.4.10（SRG） | `forge-1.20.1-47.4.10-srg.jar` | `957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f` |

## 工具链

| 项 | 版本 |
| --- | --- |
| JDK（javap） | 17.0.20.1 |
| Node.js | 26.13.1 |
| 环境变量 | `JAVA_HOME` 指向 JDK 17；`MOZU_SILENT_GEAR_JAR` / `MOZU_SILENT_LIB_JAR` / `MOZU_WDA_JAR` / `MOZU_FORGE_SRG_JAR` 可覆盖原件位置 |

## 本机事实（脱敏摘要）

- 无 `silentgear` 服务器/通用配置文件（实例未安装、未生成），与“未安装未实机”一致；注入无配置门是代码层结论，非配置层。
- Silent Gear 类为非混淆 MCP 名：`net.silentchaos512.gear.setup.SgLoot$Injector[ $Tables]`、`net.silentchaos512.gear.command.RandomGearCommand` 等，可直接 javap。
- 本仓库地牢目录（只读交叉引用）`expedition_dungeons/` 共 29 个 `wda` 条目；`plague_asylum` 目标 `dungeons_arise:plague_asylum`、`tiers [1,2,3,4,5]`。

## 运行方式

```
MOZU_SILENT_GEAR_JAR=<Silent Gear 3.6.7 路径> \
MOZU_SILENT_LIB_JAR=<Silent Lib 8.0.0 路径> \
MOZU_WDA_JAR=<When Dungeons Arise 2.1.58 路径> \
node work/l13/silent-gear-review/audit-silent-gear.cjs            # 与已提交证据逐字段比对
node --test work/l13/silent-gear-review/audit-silent-gear.test.cjs
```

三个模组 JAR 位置必须由环境变量提供（不在仓库内提交本机绝对路径）；Forge SRG 缺省取仓库内 gradle-cache 相对路径。缺原件、指纹不符或指令对不上会报错退出，不得视为通过。
