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

### 7.1 执行结果：口袋自然补刷正例筛选（41/41 排除，2026-12-11）

逐实体谓词审计已完成（工具 [audit-entity-spawn-predicates.cjs](audit-entity-spawn-predicates.cjs)，证据方式：JAR 内 `data/*/forge/biome_modifier` + 实体类与谓词 procedure 字节码 javap）。结论：**实际安装的模组中没有任何敌怪能在探索口袋（dimdoors:blank 维度、dangerous_black_void 群系）产生 NATURAL 生成尝试，41 个候选全部被实体自身生成谓词排除**。

- **注入层**：BiC 44 个 `forge:add_spawns`（41 forge:any + bone_imp/firelight 限下界群系 + seared_spirit 限平原），全部已注册 `SpawnPlacements`（ON_GROUND / MOTION_BLOCKING_NO_LEAVES），运行时确实写入 dangerous_black_void 的 monster 表（该群系原版表为空，DD 数据包无其它注入）。
- **谓词层（阻挡点）**：41 个实体的生成谓词 lambda 全部委托给 MCreator procedure，字节码逐份确认语义为“要求式”（不满足即 false）：
  - 35 个要求 `Level.OVERWORLD`（含 barrel_zombie，其 procedure 还要求 is_ocean/is_river/is_beach/has_structure/swamp_hut 之一；zombie_lumberjack 另要求 is_forest/is_taiga 之一）；
  - 6 个不检查维度但要求主世界特定群系：corpse_fish（is_river/is_swamp/is_beach/海洋废墟/沉船/更频繁溺尸）、glutton_fish（海洋废墟/沉船/海底神殿）、thornshell_crab（is_river|mangrove_swamp|stony_shore|beach）、zombie_fisherman（is_river/has_structure/swamp_hut/is_beach/is_swamp）、spirit_guide 与 spirit_guide_assistant（sandy|hot|dry|is_savanna|is_nether|has_structure/mineshaft_mesa 之一）。dangerous_black_void 不属于上述任何标签（DD 仅注册 enclosed_* 网关标签）。
  - 所有谓词还要求对应 BiC 自定义 gameRule 为 true（默认 true，SPAWNING 分类，非阻挡因素）。
- **非阻挡因素（已核对）**：光照（口袋 monster 生成方块光 0～7，建筑暗处可满足）、地面（建筑内可站立地面充足）、时段（41 个谓词均无 isDay/dayTime 检查）、游戏规则（默认开启）。
- **其他模组**：Mutant Monsters 的 PuzzlesLib `addSpawn` 只在原版对应怪存在的群系注入突变怪，dangerous_black_void 原版 monster 表为空 → 不注入；Apotheosis 无 add_spawns，boss 自然生成维度表不含 dungeon；DD 原版表为空（limbo 的 monolith 属边狱路径）。

**结论与要求**：按“候选都被排除则记录原因、不修改原模组生成限制”的要求，本批不制造测试正例。口袋自然补刷的“名册放行→实体入场”分支当前**无实机可验证对象**；名册管控链路的 deny 分支可用边狱 monolith 对照（limbo 名册默认 {monolith}）或未来注入的正例验证。正例来源建议并入 B3 正式分级池批次由用户定案：桥接数据驱动为 dangerous_black_void 注入分级候选（整合包侧配置，不改任何原模组），或保留“口袋无自然补刷、遭遇全部来自首次生成与刷怪笼”的现状。

### 7.2 三态可区分记录（本批代码，静态交付）

验收时从记录区分三种情况的机制已落地：

- **计数器**（`SpawnGuardCounters`，会话单调、不持久化）：`overworldNaturalDenied` / `pocketRosterDenied` / `pocketRosterAllowed` / `limboRosterDenied` / `limboRosterAllowed`，随 `/expedition audit snapshot` 的 `spawnGuard` 节输出。
- **日志**：`OverworldSpawnGuard` 与 `InstanceSpawnGuard` 对每次 DENY 记 DEBUG 日志（含实体 ID、tier、坐标）；DEBUG 日志在隔离实例可读（上轮 189 次拒绝的读取路径相同）。
- **三分判定**：无尝试＝相关计数为 0 且无 DENY 日志；尝试被名册拒绝＝`pocketRosterDenied` 为正 + DENY 日志；实体成功入场＝`pocketRosterAllowed` 为正且现场出现实体（allowed 不代表最终入场：光照/地面/谓词仍可能拒绝，两者区分即诊断价值所在）。
- 首次生成的地牢怪与刷怪笼产物不经 NATURAL 管线，不进入这些计数（SPAWNER/STRUCTURE 原因单列观察）。

### 7.3 口袋两组对照（当前无正例时的执行方式）

原计划“同一种正例怪 × 二级名册允许/拒绝”暂无法执行（§7.1 全排除）。可在下轮一次启动中执行的可选变体（不造正例、不改原模组）：

1. **边狱 monolith 名册对照**（验证 deny 链路）：临时名册 `limbo: []` 与 `limbo: ["dimdoors:monolith"]` 各一轮，观察 `limboRosterDenied`/`limboRosterAllowed` 计数与实体出现，确认三态记录可用。monolith 是 DD 自有实体，不是口袋正例，结论不冒充口袋验证。
2. **口袋零尝试基线**：camp_ii/camp_iii 固定门内固定观察窗（同 §7.4 记录格式），确认 `pocketRosterDenied`/`pocketRosterAllowed` 均保持 0——与“41/41 谓词排除”的静态结论互证。
3. 正例定案后（§7.1 备选路径）再按 §7.1 原计划执行真正的两组对照。

### 7.4 下界与末地自然刷怪基线（一次启动步骤）

同一晚主世界步骤不变（§5）。追加两组基线，各 15 分钟固定观察窗，非和平难度，玩家距样区中心 24～32 格，创造旁观记录：

- **下界**：两个样区各 10 分钟——(a) 下界荒地/玄武岩三角洲（bone_imp 注入群系，原版岩浆怪/僵尸猪灵/恶魂/炽足兽）、(b) 绯红森林（firelight 注入群系，原版猪灵/疣猪兽）。记录：原版构成与数量、BiC bone_imp/firelight 出现与否及数量（其谓词另要求对应 gameRule，默认开启）、结构内置（堡垒/要塞方向）与刷怪笼产物单列、`spawnGuard` 计数不受影响（主世界守卫不跨维）。
- **末地**：主岛与外岛各 10 分钟——主岛样区取中央岛平原（原版末影人；末地龙存活状态照实记录）；外岛样区取远离折跃门的连续地面（末影人+潜影贝，潜影贝属结构生成单列）。记录原版构成、神化词缀/精英出现（神化在末地的实际注入待实机核对）、任何模组怪（当前无末地注入的静态证据）。
- **记录格式**：难度/观察时长/样区坐标/距离、实体类型与数量变化、NATURAL 与其他原因区分、spawnGuard 快照值。拿到数据后再决定是否调整维度规则；不预先调密度。
