# 主世界环境刷怪守卫：模组敌怪来源盘点与实施

2026-12-11 · 代码端静态交付。规则落地为 `OverworldSpawnPolicy`（domain，纯函数）+ `OverworldSpawnGuard`（portal，Forge `MobSpawnEvent.PositionCheck` 监听），随桥接 0.3.0-dev 下一次构建生效；未安装、未实机。正式候选池与自然入口保持关闭。

## 1. 盘点：实际安装版本中模组敌怪的生成来源

锁定版本 Born in Chaos 1.7.5（SHA-256 9F242F4F…）、Mutant Monsters 8.0.8、Apotheosis 7.4.8、Dimensional Doors 5.4.4、In Control 9.5.1、Lost Cities 7.5.7。证据为 JAR 内 data 资源与类字节码核查（只读，未改任何配置）。

### 1.1 Born in Chaos 1.7.5

| 路径 | 结论 | 证据 |
| --- | --- | --- |
| 群系注入 | **44 个 `forge:add_spawns` biome modifier，其中 40 个 `forge:any`（全部生物群系、全部维度）**，权重 1～30；bone_imp/firelight 限下界、seared_spirit 限平原；另有 2 矿石、2 植物注入 | `data/born_in_chaos_v1/forge/biome_modifier/*`（共 49 文件） |
| 注入实体分类 | 抽查 nightmare_stalker / zombie_lumberjack / spirit_guide / missioner 均 `extends net.minecraft.world.entity.monster.Monster`（MCreator 生成，含其"向导魂"也注册为怪物层级）→ 全部可被 MONSTER 类别 + 非原版命名空间判定覆盖 | 字节码 javap 核查 |
| 结构内置 | 27 份结构 NBT：**12 个刷怪笼**（dark_tower：baby_skeleton/decrepit_skeleton/原版僵尸蜘蛛等；lookout_tower：restless_spirit/蜘蛛；mound_of_hounds：dread_hound）+ **32 个预置实体**（clown_caravan 僵尸小丑/僵尸马/熊猫、firewell 火光、mini_ferma 南瓜魂+村民、墓碑装饰动物等）→ STRUCTURE/SPAWNER 原因生成，本规则不拦截，建筑迁移批次逐结构定案 | audit-lib NBT 扫描（27 份结构全量） |
| 夜间事件 | **未检出**：主类 `BornInChaosV1Mod` 仅含 MCreator 通用 workQueue 调度器（ServerTickEvent 只跑队列任务），无夜间时段直接召唤；抽查实体类无 isNight 条件 | 字节码核查 |
| 直接生成 | 未检出服务器 tick 直接 addFreshEntity 的夜间接入；战斗内召唤（bonescaller 等）属实体 AI，与自然刷怪无关 | 字节码核查 |

### 1.2 其他模组

| 模组 | 结论 |
| --- | --- |
| Mutant Monsters 8.0.8 | 无 biome modifier；用 PuzzlesLib `MobSpawnSettingsContext.addSpawn` **程序化**把突变怪按原版对应怪 0.05% 稀释注入刷怪表 → 走 NATURAL 管线，被本规则拦截（突变怪均 `extends Monster`）。另有 `SpawningPreventionHandler` 只做数量上限，不是旁路 |
| Apotheosis 7.4.8 | **不注入新实体类型**；精英结构（boss_dungeon/rogue_spawner placed_feature，每区域 6～85 次尝试）与 boss 自然生成（原版类型转换）+ 词缀怪（7.5%）→ 原版怪受到神化强化，属"单独记录"项，见 §4 |
| Dimensional Doors 5.4.4 | 裂隙旁末影人（endermanSpawnChance 5e-5）为原版实体且走 DD 自有路径，不进入本规则范围 |
| In Control 9.5.1 | 实例规则文件全为空数组，无覆盖 |
| Lost Cities 7.5.7 | 城市维度沿用原版生物群系刷怪表 + BiC 注入；本规则**不覆盖 lostcity 维度**，其分区刷怪规则属 L12 工作包（旧 L12"主世界城市主动补入模组敌怪"方向已被本规则取代，见路线图） |

### 1.3 既有四维来源审查的衔接

[SPAWN_SCALING_REVIEW.md](SPAWN_SCALING_REVIEW.md)（2026-11-29/12-04）的四维清单继续有效。本批在其基础上新增：BiC 结构刷怪笼/预置实体全量扫描、BiC 类继承与夜间事件字节码核查、MM 程序化注入方式确认。探索口袋与边狱的 BiC 注入保持既有结论，本批不处理。

## 2. 实施：规则定义

**主世界环境刷怪只出原版敌怪。** 决策表（`OverworldSpawnPolicy.denyOverworldEnvironmentalSpawn`）：

| 维度 | 生成原因 | 分类 | 命名空间 | 结果 |
| --- | --- | --- | --- | --- |
| 主世界 | NATURAL | 敌对（MONSTER 类别或 Monster 子类） | 非 minecraft | **拒绝** |
| 主世界 | NATURAL | 敌对 | minecraft | 放行（原版怪保留） |
| 主世界 | NATURAL | 非敌对（村民/动物/环境生物，原版或模组） | 任意 | 放行 |
| 主世界 | 非 NATURAL（结构/刷怪笼/袭击/巡逻/转化/增援/命令/刷怪蛋/召唤等） | 任意 | 任意 | 放行（结构内容保留，单独记录） |
| 探索口袋 / 边狱 / 下界 / 末地 / lostcity | 任意 | 任意 | 任意 | 放行（各自规则不变） |

挂接点：Forge `MobSpawnEvent.PositionCheck`（canEntitySpawn 全路径钩子，HasResult），优先级 LOWEST，按 `getSpawnType()==NATURAL` + `Level.OVERWORLD` + 分类 + `BuiltInRegistries.ENTITY_TYPE` 命名空间判定，DENY 时记 DEBUG 日志。守卫只读实体注册表与维度，不读口袋状态/目录名册/DD 注册表（契约测试锁定）。

边界说明：

- **探索口袋继续按分级池出怪**：本规则只作用于主世界；口袋自然补刷表仍含 BiC 注入（既有结论），分级名册管控（respawn_roster / B3 后续）不受影响。替代怪（camp 系列门）走直写路径，与本规则无交互。
- **友好 NPC、动物、存档已有实体**：非敌对分类一律放行；PositionCheck 只拦截"尚未生成的生成尝试"，已存在实体不受任何影响。
- **分类语义**：BiC 把向导魂等也注册为 Monster 层级并注入自然生成表，因此按"非原版命名空间 + 敌对分类"统一拒绝；若后续有模组友好生物误注册 MONSTER 类别，可单列白名单（当前实例无此需求）。

## 3. 单独记录：判断夜间密度是否仍然过高

以下路径**不在本规则范围**，实机对照时单独记录，不据此判本批失败：

1. **神化强化原版怪**：Apotheosis 词缀怪（7.5% 带词缀装备）与 boss 自然生成（原版类型转换）在主世界继续出现——若夜间原版怪密度/强度仍过高，输入 L12 分区与 B4 参数。
2. **原版事件大量生成**：袭击、巡逻队、僵尸增援（原版机制，原版实体），记录数量峰值。
3. **BiC 结构内置怪与刷怪笼**：dark_tower/lookout_tower/mound_of_hounds 等结构附近仍出模组怪（结构内容），建筑迁移批次按结构逐一定案。
4. **非 NATURAL 直接生成**：模组直接 addFreshEntity（未经 canEntitySpawn）或 NATURAL 之外的召唤/转化/跨维传送/旧存档加载——本批字节码核查未发现 BiC 夜间直接生成，实机继续观察。
5. **突变怪**：若 MM 在 FinalizeSpawn/JoinLevel 阶段替换原版怪（绕过 PositionCheck），实机观察突变怪是否仍出现并记录。

## 4. 验证

- 全量 Gradle 构建通过：**112 个测试类、524 项测试，0 失败、0 错误、0 跳过**（原 515 + 本批 9）。
- 本批新增：`OverworldSpawnPolicyTest` 6 项决策表（拒绝非原版敌对 / 保留原版敌对 / 非敌对放行 / 非 NATURAL 放行 / 仅主世界 / 三条件缺一不可）；`OverworldSpawnGuardContractTest` 3 项契约（Forge PositionCheck HasResult+getSpawnType 事件面、监听器分类路径与策略委托、守卫与口袋状态零耦合）。
- JAR `expedition-dimdoors-bridge-0.3.0-dev.jar`：916099 字节，SHA-256 `e3107eeed243dbb3a560f85ca622589b6bd35c911b399fbe91dc1b87f7bef50d`。未安装、未实机。回执 [overworld-spawn-guard-build.json](audit/overworld-spawn-guard-build.json)。

## 5. 隔离对照步骤：同一晚主世界 + 探索口袋

前提：隔离开发世界、非和平难度、桥接已更新为上述指纹（先核对已装版本再替换）、正式候选池与自然入口关闭。一次启动完成以下观察，预计 10～15 分钟。

1. **主世界夜晚自然刷怪**：`/time set night`，在平原/森林开阔地选一个安全观察点（离刷怪边界 24～32 格），先 `/kill @e[type=!minecraft:player]` 清场，等待 3～5 分钟（数个刷怪周期）。
2. **成功条件**：观察期间与 F3 实体计数中**不出现** BiC 怪（木工僵尸、南瓜头、骨嚎者、暗影行者等）与突变怪（mutant_ 前缀）；**仍出现**原版僵尸/骷髅/苦力怕/蜘蛛/末影人。
3. **友好实体保留**：白天村庄或动物群对照——村民、流浪商人、铁傀儡、动物数量与行为正常。
4. **刷怪笼与结构对照**：找一个原版地牢刷怪笼，确认照常出怪（SPAWNER 原因不受限）；若附近有 BiC 结构（暗塔/瞭望塔），记录其刷怪笼与预置怪仍在（结构内容保留，属建筑迁移批次）。
5. **单独记录项**：出现的带词缀装备原版怪（神化）、袭击/巡逻队数量、任何"未走 NATURAL 管线"的模组怪，照实记录，不算本批失败。
6. **探索口袋对照**：`/expedition test entrance camp_ii <x y z>`（或 camp_iii）走一扇已验收固定门，确认替代僵尸/骷髅照常生成、通路与返回正常；口袋内自然补刷出现的 BiC 怪照实记录（既有结论，属 B3 后续分级名册，不是本批回归）。
7. 结束导出一次 `/expedition audit snapshot`，记录观察与失败复现（保留现场 UUID，不换种子覆盖）。

通过后：主世界环境刷怪规则实机成立；随后接路线图第 2、3 项（非 WDA 建筑入池、简中补译）。

## 6. 未覆盖与风险

- 本规则是**生成时拦截**：不能消除神化强化、结构内置怪与任何模组直接生成路径对夜间密度的贡献（§3 单独记录）。
- `PositionCheck` 不覆盖绕过 canEntitySpawn 的直接写入（addFreshEntity）；本批字节码核查未发现 BiC/MM 夜间直接生成，实机观察确认。
- lostcity 维度不受影响；城市分区刷怪属 L12。
- 守卫无配置开关：按用户定案作为固定玩法边界生效；如需按维度/命名空间调整，改 `OverworldSpawnPolicy` 决策表与对应测试即可。
