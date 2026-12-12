# 下界与末地自然刷怪审查

2026-12-12 修订。适用 Minecraft 1.20.1、Forge 47.4.10、Born in Chaos（BiC）1.7.5、Mutant Monsters（MM）8.0.8 和 Apotheosis 7.4.8。修正了 `0ce30a5` 的统计口径与调参建议。此次只修改审查工具、证据与文档，未装包、未启动游戏、未改平衡参数。正式候选池和自然入口仍关闭。

**结论**　末地中型岛屿与下界诡异森林均有幻影苦力怕的自然来源实测证据。现有数据不能给出它在两个群系的成功生成率。下一步先记录候选、拒绝与实际入场，避免全局覆盖 BiC 注入。

## 1. 两种权重和一个实测结果

在锁定 Forge 的 `NaturalSpawner` 中，`getRandomSpawnMobAt` 先经 `mobsAt` 取得表并调用 `WeightedRandomList.getRandom`，随后才由 `isValidSpawnPostitionForType` 检查当前位置的列表、落点和 `SpawnPlacements.checkSpawnRules`。之后仍有局部能量、数量上限、碰撞、其他事件和最终写入等因素。即使某个候选必定过不了自身的群系条件，也可能先被抽到。

1. **抽取前静态权重** `rawMonsterWeight` 合计原版群系敌怪表、作用于该群系的 BiC 敌怪注入和按当前配置推算的 MM 追加。结构专属表、运行时事件和其他数据包可能改变实表。
2. **BiC 空间相容子集** `bicSpatialWeight` 只在上述 BiC 注入中筛选维度和群系分支可通的项。它已经包含在总权重中，不能再次相加。光照、日期、游戏规则等限制尚未施加。
3. **实际入场** 需要服务器确认写入新实体。群体大小、局部密度、生成失败和后续消失均会影响观察。旧字段 `nonVanillaEventShare` 已删除，旧报告中关于事件概率、数量反超及刷怪量翻倍的推断撤回。

| 原版群系 | 原版 | BiC 注入 | MM 推算 | 抽取前静态合计 | 其中 BiC 空间相容 | BiC 空间候选 |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 末地中型岛屿 end_midlands | 10 | 482 | 1 | 493 | 8 | 幻影苦力怕 |
| 末地主岛、高地、荒原、小型岛屿（各自） | 10 | 482 | 1 | 493 | 0 | 无 |
| 诡异森林 warped_forest | 1 | 482 | 1 | 484 | 8 | 幻影苦力怕 |
| 灵魂沙峡谷 soul_sand_valley | 71 | 482 | 2 | 555 | 113 | 下表八种 |
| 绯红森林 crimson_forest | 15 | 497 | 0 | 512 | 15 | 火光 |
| 下界荒地 nether_wastes | 168 | 522 | 1 | 691 | 40 | 骨妖、火光 |
| 玄武岩三角洲 basalt_deltas | 140 | 507 | 0 | 647 | 25 | 骨妖 |

原版群体大小与 `spawn_costs` 从 `client-extra.jar` 读取。诡异森林末影人的 charge 为 1、energy_budget 为 0.12，灵魂沙峡谷原版骷髅、恶魂和末影人分别为 0.7、0.15。这些局部密度约束不应直接套给另一个实体 ID。原版末影人表中每组 4 只也不保证能实际生成 4 只。

## 2. 空间与其他限制

### 2.1 BiC

44 个注入实体使用 34 个生成过程。41 条 `forge:any` 中按注册类别有 38 条 MONSTER，权重合计 482。另有两条 WATER_CREATURE（corpse_fish、glutton_fish）和一条 CREATURE（thornshell_crab），不进入敌怪表。三项显式群系注入是 bone_imp、firelight 和 seared_spirit，后者限平原与向日葵平原。

| 实体 ID（省略 born_in_chaos_v1） | 权重 | 每组 | 空间范围（仅列下界与末地） |
| --- | ---: | --- | --- |
| phantom_creeper | 8 | 1 | 诡异森林、末地中型岛屿 |
| bone_imp | 25 | 1–2 | 玄武岩三角洲、下界荒地 |
| firelight | 15 | 1–3 | 绯红森林、下界荒地 |
| bonescaller | 11 | 1 | 灵魂沙峡谷 |
| supreme_bonescaller | 1 | 1 | 灵魂沙峡谷 |
| baby_skeleton | 25 | 1–2 | 灵魂沙峡谷 |
| siamese_skeletons | 16 | 1 | 灵魂沙峡谷 |
| decrepit_skeleton | 20 | 1 | 灵魂沙峡谷 |
| restless_spirit | 20 | 1 | 灵魂沙峡谷 |
| skeleton_demoman | 12 | 1 | 灵魂沙峡谷 |
| skeleton_thrasher | 8 | 1 | 灵魂沙峡谷 |

- **幻影苦力怕**的 `phantomCreeperSpawn` 默认开启。其过程检查上方一格的 `canSeeSkyFromBelowWater`，再检查落点的 `getMaxLocalRawBrightness`。前者为真时要求亮度 ≤4，为假时要求 ≤0。原版末地与下界维度类型均为 `has_skylight=false`。露天和有顶属于地形描述，不能据此排除末地露天的无光落点。保留方块光、实体位置与后续事件的独立检查。
- 骨妖和火光在本次读取的生成过程内只有游戏规则检查，仍需满足其他阶段的限制。灼灵的过程没有引用该模组游戏规则。部分南瓜怪还引用季节规则。报告逐实体记录规则引用，不据此推断当前存档开关。
- 向导魂的对应分支是 `hot && !is_nether`。锁定原版标签也不含 `minecraft:hot`。工具按照实际跳转解析正反分支，不能把出现过的标签都视为放行条件。
- 桶装僵尸、血虻和伐木僵尸分别有海滩或森林等主世界相容位置。`overworldExample` 仅证明在原版标签下存在空间条件符合的样例，主世界守卫仍可拦截自然入场。模组自定义群系、覆盖后的标签以及口袋群系均未在原版空间模型中模拟。
- 锁定映射中 `Level.f_46428_`、`f_46429_`、`f_46430_` 对应主世界、下界、末地。显式列表与实体条件取交集，裸 ID 与 `minecraft:` 等价，其他命名空间独立。

### 2.2 其他机制

- **MM** 的 `addMutantSpawn` 在对应原版敌怪已入表时按乘数追加，每组 1 只。隔离实例四项乘数均为 0.05。正值取 `max(1, floor(原版权重 × 乘数))`，乘数为零时直接跳过。因此把 0.05 改为 0.02 不能降低本表中这些权重 1 的候选。另核对 `MutantEnderman.canSpawn`，每次该检查先要求 `nextInt(3) == 0`，再通过 `Monster.checkMonsterSpawnRules`。两个候选权重相同也不能推断各生成一半。
- **神化** 的 `BossEvents.naturalBosses` 检查 NATURAL 或 CHUNK_GENERATION、Monster 类型、事件结果、维度冷却、位置、首领池和实际落点等。隔离实例 `adventure.cfg` 下界 0.025 / ANY、末地 0.018 / SURFACE_OUTER_END 是条件参数。每个维度自然首领冷却 3600 游戏刻，20 TPS 时约 3 分钟。词缀装备 0.075 为单独配置。维持现状，记录首领生成与装备强化时分别计数。
- **范围外** 的结构预置、刷怪笼、召唤、巡逻、袭击、转化、玩家命令等不计入本表。In Control 隔离实例规则为空。其他模组的动态生成、维度门裂隙和自定义结构若实际出现，按来源单列。

## 3. 与实测对照

沿用 [2026-12-11 隔离采样 §7.6](OVERWORLD_SPAWN_GUARD.md#roster-field-batch)，本次没有新实测。

| 观察范围 | 三次或四次存档中的幻影苦力怕数量 | 能确认的内容 |
| --- | --- | --- |
| 末地定位点周围 96 格球体 | 8、11、3 | 来源为 NATURAL，玩家保存位置在邻近高地 |
| 其中位置可归入中型岛屿 | 6、7、3 | 上行的子集，不能和上行相加 |
| 下界诡异森林站位附近 | 0、2、1、0 | 共两个不同 UUID，来源为 NATURAL |

首份末地样本为计时前参考。同一个体可以出现在多份存档。采样位置不能证明出生群系，在场数不能换算每分钟生成数，也不足以从中选定削弱幅度。

## 4. 后续实现建议（未实施）

1. **先记录**。在服务端按维度、群系、实体 ID 和 NATURAL 来源分开记录抽中候选、原始放置条件、后续拒绝、成功加入与终止原因。候选未抽到、原始条件不通过、事件拒绝、加入失败和未知分别统计。只有拿到相关证据才归因于具体模组。按独立窗口汇总，避免每刻全图扫描。
2. **限定范围**。保留 BiC 原始全群系注入。全局清空会改变其他维度抽取分母，也会移除三种非 MONSTER 注入。优先评估仅对 `minecraft:the_nether` 和 `minecraft:the_end` 的目标敌怪 NATURAL 做可回退的限制。保留已有主世界守卫，不触及探索口袋、边狱、私人和公共空间、城市、首次遭遇、结构预置与特殊事件。
3. **区分调权与拒绝**。`MobSpawnEvent.PositionCheck` 有生成原因，可对自然来源进行限定，拒绝后可能减少总入场数，不能当作重新分配权重。`LevelEvent.PotentialSpawns` 可修改抽取前列表，但没有生成原因。原版会再经 `canSpawnMobAt` 调取列表并用 `contains` 检查已选项。每次新建替换项可能使身份检查失败。采用它之前必须证明来源隔离和两次列表的一致性，保留结构覆写，不按调用次数重复随机判定。
4. **玩法方向待样本确认**。两维度以接近原版日常危险度为目标。可比较少量保留幻影苦力怕、骨妖和火光、精简灵魂沙峡谷高威胁组合等方案。突变怪是否转向口袋遭遇另评估。保持神化强化，暂不锁定权重或白名单。
5. **合并实测**。先取灵魂沙峡谷、诡异森林、绯红森林、下界荒地、玄武岩三角洲、末地中型岛屿和主岛对照。记录观察时长、游戏刻、玩家距离、地面与光照、难度、现存和新增实体、实际候选表及拒绝阶段。改动后复查同类样区，用已停用旧对照包的二级营地正式名册复查口袋。主岛负例只针对 BiC 幻影苦力怕。已通过的二级僵尸补刷不能代替余下等级、多人或整体平衡验收。

## 5. 复现

[审查工具](audit-dimension-spawn-map.cjs) · [定向测试](audit-dimension-spawn-map.test.cjs) · [证据 schema 2](audit/dimension-spawn-map.json)

在仓库根目录使用 JDK 17 的 `javap`。把 `BIC_AUDIT_JAR` 指向本机对应 JAR。默认沿用 `GRADLE_USER_HOME`，未设置时使用 `work/l13/gradle-cache`，需要已有的 ForgeGradle 1.20.1 客户端数据。可为生成工具单独传 `--vanilla <client-extra.jar>`。

```powershell
node work/l13/audit-dimension-spawn-map.cjs $env:BIC_AUDIT_JAR --write work/l13/audit/dimension-spawn-map.json
node --test work/l13/audit-dimension-spawn-map.test.cjs work/l13/audit-lib.test.cjs work/l13/audit-spawn-placement-map.test.cjs
```

输入按清单校验 BiC SHA-256，原版数据检查版本号。输出省略时间与本地路径，设置上述变量时测试会从真实 JAR 重新生成并逐项对照。MM、神化条件来自锁定版本字节码和隔离实例配置的人工核查，工具不自动读取这两种模组的配置。版本、标签、启用包或配置变化后需要重新核实。
