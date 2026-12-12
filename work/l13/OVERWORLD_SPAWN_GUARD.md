# 主世界环境刷怪守卫：模组敌怪来源盘点与实施

2026-12-11 · 代码端静态交付。规则落地为 `OverworldSpawnPolicy`（domain，纯函数）+ `OverworldSpawnGuard`（portal，Forge `MobSpawnEvent.PositionCheck` 监听），随桥接 0.3.0-dev 下一次构建生效；未安装、未实机。正式候选池与自然入口保持关闭。

## 1. 盘点：实际安装版本中模组敌怪的生成来源

锁定版本 Born in Chaos 1.7.5（SHA-256 9F242F4F…）、Mutant Monsters 8.0.8、Apotheosis 7.4.8、Dimensional Doors 5.4.4、In Control 9.5.1、Lost Cities 7.5.7。证据为 JAR 内 data 资源与类字节码核查（只读，未改任何配置）。

### 1.1 Born in Chaos 1.7.5

| 路径 | 结论 | 证据 |
| --- | --- | --- |
| 群系注入 | **44 个 `forge:add_spawns` biome modifier，其中 41 个 `forge:any`（全部生物群系、全部维度）**，权重 1～30；bone_imp/firelight 限下界、seared_spirit 限平原；另有 2 矿石、2 植物注入 | `data/born_in_chaos_v1/forge/biome_modifier/*`（共 49 文件） |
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

本节记录已完成的主世界与旧苦力怕隔离对照。当轮口袋使用 §7.3 的两份测试包。下次检验正式名册请使用 [§7.5](#formal-roster-preflight)。

1. 在隔离世界选择远离结构和刷怪笼的空旷样区。先记录维度、区间、现有实体 UUID 与注册 ID，保留现场。设置夜晚后观察新增 UUID，记录来源和生成原因；已有实体走入样区需排除。
2. 主世界正例为实际新增的原版自然敌怪，反例为非原版敌怪的 NATURAL 尝试被拒绝。另记结构、特殊事件、神化强化及季节装备。模组敌怪若确有环境事件生成，记录为玩法缺口并追踪来源。观察期无候选尝试只能记“未覆盖”。F3 总数仅供参考。
3. 白天对照观察已有村民、动物及刷怪笼；分开记录自然新增、结构预置与笼内生成。
4. 探索口袋采用 §7.2 的指定实例记录和 §7.3 的同种苦力怕两组对照。
5. 用拒绝组的合格拒绝和允许组的自然入场 UUID 分别判定。无有效尝试时记未覆盖。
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

### 7.1 探索口袋候选

锁定的 BiC 1.7.5 有 44 个群系注入，41 个使用 `forge:any`，这 41 个实体共享 31 个生成条件函数。维度 `dimdoors:dungeon_pockets` 使用生成器 `dimdoors:blank` 及固定群系 `dimdoors:dangerous_black_void`。这些 BiC 怪可以被抽中，但按当前群系和自身谓词均不能自然刷出。桶装僵尸还要求主世界和特定群系。范围仅限这 41 个实体及当前规则，其他模组与新增数据包分别审核。

35 个候选的谓词引用主世界，部分另有接受具体群系的独立分支，其余 6 个受群系条件限制。复核时运行 `node work/l13/audit-entity-spawn-predicates.cjs <BiC-JAR> --ids phantom_creeper,bonescaller --branches` 查看实体实际调用的生成条件。仅搜索维度常量或群系名称会漏掉分支方向。

### 7.2 读取指定口袋的观察记录

标记过的隔离世界中，4 级管理员站在就绪的受管探索口袋内执行 `/expedition test respawn start minecraft:creeper`。记录绑定当前逻辑服务器、实例 UUID、原生口袋、维度边界和实体类型。开始提示显示当前等级名册决定及所在群系对该怪的权重。使用 `/expedition test respawn stop` 停止，再按提示运行 `/expedition audit snapshot <实例UUID>`，在换组或退出前保存。全服数据包重载会结束当前窗口；服务器关闭后窗口释放。

快照的 `pocketSpawnWindow` 记录原版自然刷怪器为指定物种检查候选位置的次数。每次对应一个终点，活动窗口可能还有一条进行中。累计值涵盖整段窗口；最近的尝试和成功 UUID 各保留 32 条，同时保留最后一次合格的名册拒绝。旧 `spawnGuard` 是 JVM 范围的汇总票数。

| 字段或终点 | 解释 |
| --- | --- |
| 有窗口且 `candidateAttempts=0` | 指定类型在本实例边界内没有进入候选位置检查，本组记为未覆盖。缺少窗口是未观测。 |
| `BEFORE_PLACEMENT` / `AFTER_PLACEMENT` | 候选在 Forge 放置检查之前或之后被原版类型/地形/碰撞等条件淘汰。 |
| `NATIVE_PREDICATE` | 实体放置谓词返回 false，Forge 采用该结果。 |
| `ROSTER` / `OTHER_PLACEMENT_DENIAL` | 桥接名册投了拒绝票并最终拒绝，或其他 Forge 放置监听拒绝。样本保留 `nativePredicate`、`voteBeforeRoster`、名册决策和最终事件票，可识别重叠拒绝。 |
| `BEFORE_POSITION` / `POSITION_RULES` / `OTHER_POSITION_DENIAL` | 分别为尚未进入实体位置检查便终止、实体位置/阻挡检查失败、其他 Forge 位置监听拒绝。公共事件结果不携带第三方监听器的名称。 |
| `FINALIZE_CANCELLED` / `JOIN_CANCELLED` / `ADD_FAILED` / `ADD_UNCONFIRMED` | 分别为实体被标记禁止入场、加入事件取消、服务器写入失败、没有取得写入终点证据。 |
| `SPAWNED` / `ADDED_OUTSIDE` | 服务器对同一候选实体返回写入成功。前者在目标口袋内并记录实际 UUID，后者在范围外。 |

观察涵盖原版自然刷怪管线及其模组候选。结构预置、刷怪笼、召唤、已有存档实体和模组专用生成器各自单列。

### 7.3 苦力怕允许与拒绝（单人隔离对照通过）

2026-12-11，桥接提交 `e199ca7`。以下为两次导出时的累计值。两份快照均在观察窗口开启时导出，导出时进行中的候选均为 0。两组使用同一二级商人营地（原生口袋 7）、同一物种 `minecraft:creeper` 和测试群系权重 1000。

| 名册 | 观察时段（游戏 tick） | 候选尝试 | 合格名册拒绝 | 成功写入口袋 | 留存的不同入场 UUID |
| --- | --- | ---: | ---: | ---: | ---: |
| DENY | 233174–237980 | 273590 | 561 | 0 | 0 |
| ALLOW | 238573–244291 | 135648 | 0 | 293 | 32（采样上限） |

拒绝组最近一次合格样本位于暗室内 `808 63 -282`，原始谓词通过，桥接前的事件票为 DEFAULT，最终票为 DENY。允许组名册拒绝数为 0，服务器确认成功写入的最后一个样本 UUID 为 `e96006aa-50bf-4b52-8dec-9030a2e31465`。293 是这段观察期内的累计入场次数。正式补刷密度、BiC 自然补刷、多人以及下界和末地基线仍待验证。

**复现旧苦力怕对照的步骤**（仅用于复现 §7.3。下次测五级名册请直接用 [§7.5](#formal-roster-preflight)。）

1. 下次启动前将 [pocket-creeper-control](test-packs/pocket-creeper-control) 和 [pocket-creeper-deny](test-packs/pocket-creeper-deny) 两个目录放进隔离存档的 `datapacks/`，保留原有高度包。停用旧 `l13-natural-respawn-test` 名册覆盖。基础包需在载入世界时生效以安装群系修改器。两个包都保持正式池关闭。注入覆盖此测试存档的危险虚空群系。
2. 选同一座 `camp_ii` 和同一处暗室，实心地板、至少两格净空、方块光为 0，遮住天空光。非和平难度，开启自然刷怪，玩家用创造或生存模式距暗室约 32 格。记录等级、实例、位置、距离、亮度与开始/结束 tick，保留原有实体。
3. **先做拒绝组。** 用 `/datapack list enabled` 核对基础包及最高优先级的拒绝覆盖包，必要时停用覆盖包后再 `/datapack enable "file/pocket-creeper-deny" last`。开始观察，核对实例、权重大于 0、名册显示 DENY。停止并导出。通过条件为 `qualifiedRosterDenials > 0` 且 `outcomes.SPAWNED = 0`。合格拒绝要求原始谓词通过、此前没有拒绝票、名册拒绝且最终仍拒绝。
4. **再做允许组。** 执行 `/datapack disable "file/pocket-creeper-deny"`，等加载完成，原地重新开始观察，核对同一正权重和 ALLOW。通过条件为 `outcomes.SPAWNED > 0` 且有自然入场的新 UUID。停止并导出第二份快照。期间可用同一实例的快照看进度，拿到证据即可结束。观察窗结束仍没有候选时，先查实际权重、光照、玩家距离和怪物上限。
5. 边狱另有自然候选 `dimdoors:monolith`，其自然位置检查还要通过 1/32 随机判定。单独记录其维度与来源。

### 7.4 下界与末地基线（采样方案，首批结果见 §7.6）

2026-12-12 修订见[下界与末地审查](NETHER_END_SPAWN_REVIEW.md)。抽取前候选、维度及群系相容性、实测入场分开统计。同日两维度自然刷怪观测系统静态交付（/expedition test natural start/stop/status/export），统计口径、归因限制与下一轮样区方案见 [DIMENSION_SPAWN_OBSERVATION.md](DIMENSION_SPAWN_OBSERVATION.md)。下表沿用原采样方案，首批存档样本与范围见 §7.6。

| 样区 | 需要观察的路径 |
| --- | --- |
| 下界荒地、玄武岩三角洲、绯红森林 | `bone_imp` 注入荒地和三角洲；`firelight` 注入绯红森林和荒地。各有专用刷怪游戏规则。 |
| 诡异森林、灵魂沙峡谷 | `phantom_creeper` 的独立分支接受 `minecraft:warped_forest`；例如 `bonescaller` 的共享谓词另接受 `minecraft:soul_sand_valley`。 |
| 末地主岛、外岛中型岛屿 | 主岛记录末影人和龙状态。外岛须核实实际群系为 `minecraft:end_midlands`，`phantom_creeper` 的独立分支接受它。末地城潜影贝单列结构来源。 |

每个选中样区统一观察 10 分钟，记录群系 ID、环境、规则、玩家距离、已有/新增实体与来源。可先配对抽查诡异森林与末地中型岛屿。表内为群系注入和谓词路径，实际出怪仍受后续条件约束。口袋观察窗口的计数不用于下界或末地。

<a id="formal-roster-preflight"></a>

### 7.5 隔离小测步骤 · 五级名册

1. 使用装有本批桥接的隔离实例和存档 `L13小测-2`。先执行 `/datapack list enabled`。上次离开时 `file/pocket-creeper-control` 仍启用。对启用列表中实际存在的旧包，分别执行 `/datapack disable "file/pocket-creeper-deny"`、`/datapack disable "file/pocket-creeper-control"`。若更早的 `file/l13-natural-respawn-test` 也在列表，同样停用。保留原有维度高度配置。
2. 等数据包加载完成，保存并退回主菜单，再进同一存档，让 Forge 重新加载群系修改器。再次运行 `/datapack list enabled`，确认上述旧包都已停用。
3. 在同一座 READY 二级商人营地，依次执行 `/expedition test respawn start minecraft:creeper` 和 `/expedition test respawn start minecraft:zombie`。每次开始后记下实例、实体、名册和权重，用 `/expedition test respawn stop` 结束当前窗口，再开下一项。苦力怕须为 **DENY / 12**，僵尸须为 **ALLOW / 100**。任何一项不符就先排查残留覆盖包或桥接版本，暂缓采样。
4. 用 §7.3 的暗室和距离条件正式观察二级僵尸。开始窗口后等待，停止并执行 `/expedition audit snapshot <实例UUID>` 导出。按 §7.2 判读候选、拒绝和实际入场。零次尝试记为未覆盖。之后可在同一次游戏启动中接做 §7.4 的下界、末地基线。

<a id="roster-field-batch"></a>

### 7.6 单人实测 · 二级营地与两个维度样区（2026-12-11）

本轮在隔离存档使用提交 `6da4d10` 对应的桥接，安装文件 SHA-256 与构建回执一致。普通难度、创造模式，自然刷怪开启。正式候选池与自然入口均关闭。

**营地。** 两个旧对照包均已停用并重新载入存档。二级营地显示苦力怕 DENY / 12、僵尸 ALLOW / 100。僵尸观察窗从游戏刻 250373 到 254708，正常停止，72,105 次候选检查最终有 83 次在目标口袋内成功写入，最近 32 个入场 UUID 均不同。该项通过。12 是正式群系权重，旧版 §7.3 的 1000 为对照包权重。本轮未单独观测正式名册的骷髅入场。

**两维度基线。** 按 96 格球形范围读取自动存档的实体，按 UUID 识别不同个体，并单列 Forge 保存的生成来源。同一实体可连续出现在多份存档中。下表统计 `born_in_chaos_v1:phantom_creeper`。只有来源标记为 NATURAL 才计入自然来源；归属群系采用采样时的实体位置，八个相邻群系采样格均一致才归入单一群系。

| 样区与样本 | 保存时的实际结果 |
| --- | --- |
| 下界诡异森林，玩家站位附近。游戏刻 267840、273247、273840、279840 | 范围内依次为 0、2、1、0 只。共 2 个不同个体，两只均为 NATURAL，采样位置均在诡异森林。邻近下界荒地与玄武岩三角洲另有 BiC 生物。 |
| 末地外岛，以定位点 (1432.5, 64, 32.5) 为球心。游戏刻 285840、291840、297840 | 整个范围依次为 8、11、3 只，均为 NATURAL。其中位置可明确归入中型岛屿的依次为 6、7、3 只。末份 3 只的 UUID 均未出现在首份范围内。三个样本均观察到原版末影人。 |

末地玩家保存位置在紧邻中型岛屿的高地。玩家报告看到 `L13_END_START`，本地日志未检得该标记。收到确认后按当地时间 18:07:47 至 18:17:47 计时。可配对的自动存档为 18:05:47、18:10:47、18:15:47，首末相隔 12,000 个游戏刻，首份作为计时前参考。这里记录的是存档中的在场数和来源，无法由 UUID 首次出现反推出具体出生坐标或每分钟出生数。

本轮确认两个样区均可遇到自然来源的幻影苦力怕。后续平衡审查优先对照末地中型岛屿的原版与模组怪构成、普通玩家实际遇敌强度，以及灵魂沙峡谷等尚未取样的区域。
