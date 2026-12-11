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
| 时段与季节事件 | 玩家刻 WarningSoundProcedure 在指定世界时间给予 BAD_FEELING；效果处理包含声音和警告文本。三种季节事件监听 EntityJoinLevelEvent，可给入场实体换装备。已查链路尚无夜间直接生成敌怪的证据；出现警告或持模组物品不等于新增模组实体。 | BiC 1.7.5 本地字节码 |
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

1. 在隔离世界选择远离结构和刷怪笼的空旷样区。先记录维度、区间、现有实体 UUID 与注册 ID，保留现场。设置夜晚后观察新增 UUID，记录来源和生成原因；已有实体走入样区需排除。
2. 主世界正例为实际新增的原版自然敌怪，反例为非原版敌怪的 NATURAL 尝试被拒绝。另记结构、特殊事件、神化强化及季节装备。模组敌怪若确有环境事件生成，记录为玩法缺口并追踪来源。观察期无候选尝试只能记“未覆盖”。F3 总数仅供参考。
3. 白天对照观察已有村民、动物及刷怪笼；分开记录自然新增、结构预置与笼内生成。
4. 探索口袋先核对实例 UUID、等级、边界及实际加载的 respawn_roster。首次入场替代怪单列。选名册中允许且在当地刷怪表可被选中的模组敌怪作正例，另选同表但未列入该等级名册的敌怪作反例。若当前无有效名册，在隔离世界准备测试名册，保留正式开关关闭。保持非和平难度、自然刷怪开启，并提供黑暗、可站立、距玩家适当的刷怪区。
5. 对照口袋内实际 NATURAL 尝试。正例需观察到允许类型的新实体，反例需观察到对应类型被口袋规则拒绝。按维度、位置、注册 ID、生成原因和守卫结果核对；缺少尝试证据时用隔离调试器观察两个监听器，或留待补测。召唤命令、刷怪蛋、首次模板替代和单纯等待未见怪均不能替代此项。若缺少可选候选或只触发一侧，分别标记未覆盖。
6. 导出实例快照，保存观察区间和复现信息。快照作为实例佐证。主世界自然刷怪、特殊环境事件与口袋自然补刷各自记录结论。
## 6. 未覆盖与风险

- 本规则是**生成时拦截**：不能消除神化强化、结构内置怪与任何模组直接生成路径对夜间密度的贡献（§3 单独记录）。
- `PositionCheck` 不覆盖绕过 canEntitySpawn 的直接写入（addFreshEntity）；本批字节码核查未发现 BiC/MM 夜间直接生成，实机观察确认。
- lostcity 维度不受影响；城市分区刷怪属 L12。
- 守卫无配置开关：按用户定案作为固定玩法边界生效；如需按维度/命名空间调整，改 `OverworldSpawnPolicy` 决策表与对应测试即可。

## 7. 逐实体、逐维度审核计划（2026-12-11）

主世界日志已记录 189 次模组敌怪自然生成尝试被拒绝。神化强化的原版怪按玩家决定保留。二级营地使用 barrel_zombie 作正例的对照无效：门内约 15 分钟未见该实体，四次区域计数均为零（其中一次在门外）。Born in Chaos 1.7.5 的 forge:any 群系注入之后，还有 ZombiesinaBarrelNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure 检查主世界、群系、光照和游戏规则。该实体从口袋自然补刷正例中剔除。此次临时数据包仅供隔离实例使用，下轮开始前替换其名册。其他实体的可生成比例仍未知。

1. 按实际模组版本枚举计划入池的敌怪。每个注册 ID 记录群系注入或代码注册来源、允许或排除的维度、群系标签、实体生成谓词、地面、天空光与方块光、时段、难度和专用游戏规则，并标出证据位置。分别标记已确认可尝试、明确排除、条件未知和实机成功；统计时列出已审数量及候选总数。
2. 对明确限制主世界的实体，另评估一次性预算遭遇的落点、AI 和掉落；保留原模组全局生成约束。首次结构放置、事件或刷怪笼生成单列，不能用作自然补刷证据。
3. 口袋复测先选通过维度、群系及实体谓词审查的候选，在相同环境对照名册允许与拒绝。记录实际尝试、维度、实体类型、放行或拒绝结果及新增 UUID。检查固定时间、天空光、地面和玩家距离。无有效尝试记未覆盖。
4. 下界与末地均待独立基线测试。先核对各自原版刷怪来源及模组的实际注入与限制；分别选代表性群系和可刷地面，记录难度、玩家距离、观察时长、原版与模组怪构成及新增数量，区分自然生成、结构、刷怪笼和事件。末地分别取主岛和外岛样区。检查主世界守卫未跨维拦截，同时排查模组额外注入带来的密度或强度异常。先测现状，再依据结果决定是否调整维度规则。
