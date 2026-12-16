# 正式五级池与 NPC 难度规则：设计提案与实现批次

## 三维度探索入口与来源锚点（2026-12-12 修订）

[单人隔离实测](CROSS_DIMENSION_ENTRIES.md#field-20261212)已覆盖下界与外岛固定门往返、主岛拒放和重载。自然分布与专属门尚未实机验证。

主世界、下界、末地的日常遇敌以各维度原版构成、密度和强度为基线。主世界保留已确认的神化强化。下界和末地先实测再调模组生成来源。

下表为成功放置入口中的目标门型占比。只调整门型分布，沿用 12×12 区块、每区域等概率尝试 1～2 扇、水平间距至少 48 格的基线。不能为凑数放宽地形和安全限制。

| 来源 | 樱花 I | 橡木 II | 深色橡木 III | 诡异 IV | 绯红 V | 金门 | 竹制不稳定门 | 余烬 | 回响 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 主世界 | 15% | 30% | 30% | 15% | 5% | 2.5% | 2.5% | 0 | 0 |
| 下界 | 0 | 15% | 30% | 25% | 10% | 2.5% | 2.5% | 15% | 0 |
| 末地外岛 | 0 | 5% | 25% | 35% | 15% | 2.5% | 2.5% | 0 | 15% |

普通 IV、V 级门合计占比为 20%、35%、50%，不含特殊门。实现见 [DimensionDoorProfile](bridge/src/main/java/dev/expedition/bridge/domain/DimensionDoorProfile.java)。逐维度穷举全部 1000 个抽样值，主世界继续读取原配置与已存策略，七个槽位顺序和抽样边界不变。三维度分别保存和使用权重。余烬和回响已注册，权重槽 0 分别对应下界余烬、末地回响。旧版已消耗的候选不重放。正式地牢池和自然生成保持关闭。

### 专属门美术与地牢定位

[场景试稿](art/doors-preview.png) · [状态对照](art/doors-states.png) · [桥接贴图目录](bridge/src/main/resources/assets/expedition_bridge/textures/block/expedition_doors)

- 余烬之门（`ember`）偏 III～IV 难度，堡垒与锻造遗址，火山岩浮岛。以重装、防御和火焰压力为主，奖励偏工业材料、稀有金属与锻造资源。黑石门体、铜环和炉膛沿状态 0→3 增亮，首版按距离渐亮，附带火星和开门声。
- 回响之门（`echo`）偏 IV～V 难度，高塔、分岔与垂直遗迹，虚空群岛。以位移、空间变化和远程威胁为主，奖励偏神秘材料、空间资源和装备强化。末地石与紫珀门体的眼睛沿状态 0→3 睁开。首版按距离睁眼和闭合，附带汇聚粒子和开门声。
- 资源采用 `<门名>_<0..3>_<top|bottom>.png`，每张 16×16 RGBA，共 16 张。两半要同步切换，沿用 1×2 门体，入口和背面均须能区分门型。场景图仅供美术参考。已接入 DD 原生门和裂隙。构建时由 `bridge/src/door-models.gradle` 生成上下半门与铰链组合，实体传送面仍需实机检查。
- 首批自然候选按种子等概率在余烬 III/IV、回响 IV/V 间取级，再从 [settings.json](bridge/src/main/resources/data/expedition_bridge/expedition_dungeons/settings.json) 的 `exclusive_pools` 按地图原有等级权重抽取。余烬暂用 illager_fort 与 scorched_mines，回响暂用 bandit_towers 与 thornborn_towers。复用原图环境和奖励，上述专属环境、战斗与奖励仍是设计方向。两者首次进入生成、实例永久保存、奖励不刷新。普通五级池继续允许各图出现。

末地仅外岛可放置，校验连续地面并排除岛缘及折跃门附近的危险落点。下界检查门体、支撑、进出站位、熔岩净距及通往大片安全地面的路径；熔岩内、熔岩附近孤块、细柱和孤立小平台不得放门。净距与地面阈值待样例调校。

探索实例的正常返回按玩家保存来源维度和入口位置，在该入口周围 3×3 区块搜索安全落点；失败时在来源维度安全回退。旧档中已知仅来自主世界的旧锚点按主世界解释。验收覆盖两名玩家分别绑定、跨重启、熔岩和虚空回退，以及旧实例。边狱抽取、金门关闭和玩家自建空间按既有特殊规则处理。普通门单人跨维度往返及 schema 7 重载已有实测，专属门与 schema 8 待验。见[批次记录](CROSS_DIMENSION_ENTRIES.md)。

### 实施前审查：主世界硬编码改动点（2026-12-11 静态梳理，2026-12-12 实施情况见批次说明）

以下 17 项是实施前调查记录，保留原排查位置供复查。当前行为、实测入口和待验证事项以[批次说明](CROSS_DIMENSION_ENTRIES.md)为准。

**A. 入口分配与放置**
1. `NaturalEntryEvents`（worldgen）：`ChunkEvent.Load` 只接受 `Level.OVERWORLD`，`observed/queues/initialized` 以 server 为键——改为按维度监听与分队列；`tick` 用 `server.overworld()` 取等级与种子。
2. `NaturalEntryPlan`（domain）：候选网格/间距/数量（每 12×12 区块 1～2 扇、水平间距 48）以主世界种子推导——下界/末地各需 per-dimension 计划（末地仅外岛、连续地面并排除岛缘/折跃门）。
3. `NaturalEntranceSite.find/safe`（worldgen）：地形规则是主世界保守版（无水/无岩浆块/无结构引用）——下界需门体、支撑、进出站位、熔岩净距与大片安全地面规则；末地需连续地面与危险落点排除（FORMAL_TIERS 已定案，阈值待样例调校）。
4. `NaturalEntranceFactory.place`（portal）：固定写入 `minecraft:overworld` site——改为按目标维度构造 site。
5. `NaturalEntryConfig`（worldgen，COMMON 配置）：现有持久化配置仅供主世界。其他维度待接入独立保存的策略，使用 DimensionDoorProfile 对应默认值，不能覆写主世界旧策略。
6. `ManagedEntrancePlacement`（portal）：拒绝非 OVERWORLD 写入且校验 overworld site——专属门放置许可按维度扩展（写许可与保护登记复用）。
7. `NaturalGenerationRules`（domain）：`dimension.equals("minecraft:overworld")`——按维度白名单。金门保留独立奖励房与全员离开后关闭机制，新增两维度的金门须先验证来源维度返回。

**B. 每位玩家的来源锚点与返回**
8. `PortalRecord.bindReturnAnchor`/`returnAnchor`（domain，:134 校验 "Invalid overworld anchor"）：允许任意来源维度（site 已带 dimension 字段，序列化无需变更）；旧档锚点缺字段/主世界按主世界解释。
9. `TravelOperation` 构造校验（"Exploration anchor must be overworld"）与 `validateLanding`（返回落点硬编码 "minecraft:overworld"）：按来源维度校验返回落点。
10. `ManagedTransit.leave`：`SafeLanding.overworld(...)` 固定主世界落点——改为按锚点维度调对应落点搜索（下界熔岩规避/末地虚空规避）；主世界出生点回退是主世界特有，下界/末地回退=来源维度安全点。
11. `ManagedTransit.divert`：`setOverworldRift(server.overworld(),...)` 边狱返回裂隙——按来源维度写。
12. `SafeLanding`（portal）：新增 nether/end 落点搜索或泛化（现有 `hazardous` 已覆盖岩浆块/仙人掌/火/折跃门等，需叠加熔岩净距、岛缘与虚空检查）。
13. `StateAuditSnapshot`：participant 字段名 "overworldAnchor"——改 "sourceAnchor" 并保留旧字段名兼容（只读诊断，reportSchema 可升）。

**C. 旧档读取**
14. `ExpeditionSavedData`/`PortalNbt`/`TravelNbt`（storage）：schema 6 不校验维度；`Site` 已存 dimension 字符串，旧档主世界锚点按主世界解释（已定案），新锚点按存值解释；`TravelOperation` 构造与落点校验放宽后旧旅行账本记录照常恢复。

**D. 安全返回与实例分配**
15. `WdaBuildQueue`（content.wda，:73-74 "Exploration anchor must be overworld" + `VirtualLocation.fromLocation(server.overworld())`）：口袋虚拟网格 origin 固定主世界——需核对 DD VirtualLocation 跨维度语义（同网格不同维度还是各维度独立），确定下界/末地门分配口袋的虚拟位置基准。
16. `ManagedBlockWrites`（portal）：门写入许可只认主世界（`!level.dimension().equals(Level.OVERWORLD)`）——下界/末地门放置/关闭写许可扩展。
17. 诊断与验收：`AcceptanceCommands`/`AcceptanceFixtures` 测试门限主世界（可扩展 per-dimension 测试门，可选）；`StateAuditCommands` 取游戏时间用 `server.overworld().getGameTime()`（主世界时间即服务器时间，保持）。

实施顺序建议：先 C（旧档兼容与锚点维度化，含 8/9/13/14），再 B（返回链路 10/11/12），最后 A（入口 1～7 与 D 的 15/16），每步先静态+定向测试，实机验证旧档回退与两名玩家分别绑定。**该顺序已按此执行完毕（2026-12-12），静态与定向测试通过，实机待验。**

2026-11-29 用户恢复隔离实验，条件成熟可提出合并测试，无需等待另一次总开关授权。当前收尾：正式配置 31 条（29 WDA + 2 原生：chain_t、cage_monolithless），重算档内均权且精确保持各级 S/M/L/X 概率，目录测试校验两个提供者。20 项定向测试、编译及打包通过。JAR SHA-256 2A79C9C5AF302204E4C9375952B9B98AC0BB8392AFC8CD17E89D18CEA43FD9D2，未安装未实机，正式池和自然入口关闭。四图当前只过滤 NPC，敌对替代仍待实现。

下方 29 图档内权重表为原 WDA 单来源快照；以当前 JSON 为准，S 档现为 13 图，M/L/X 仍 13/3/2。

## 2026-11-29 参数基线（用户委托 Codex 定案）

以下是正式配置的首版调校基线，实测后可调。档位是同级抽取概率目标，不是每张图直接使用该档数字作为权重。

| 难度 | S | M | L | X |
| --- | ---: | ---: | ---: | ---: |
| I | 55% | 30% | 12% | 3% |
| II | 45% | 34% | 16% | 5% |
| III | 35% | 35% | 22% | 8% |
| IV | 27% | 36% | 26% | 11% |
| V | 20% | 35% | 30% | 15% |

在各档内先按可交付地图均分，再换算正整数权重，并用抽样检查档位总概率。若某档没有可交付地图，按剩余档权重比例重新归一。每图各级保持正权重，尚未通过空间、机关或容量验证的地图先留候选清单。正式目录和自然入口保持关闭。竹制不稳定门先按 I～V = 15/25/30/20/10 抽等级，再使用相应档位概率。主世界七种门原定概率继续使用。

同图难度以遭遇配置为主。I 级保留适用的原友好／中立 NPC；II～V 对明确可替换的位置使用敌对遭遇。II 级优先普通近战，III 级加入少量远程或小队组合，IV 级增加有明确反制的精英，V 级仅在适配地图加入高威胁精英或首领。优先用原版怪作对照，再选 Born in Chaos 和 Mutant Monsters 的代表实体，核对其破坏、复活及强化机制。宝箱按既有全局平衡路线处理。这里的规则是参数基线，正式逐图名册、精英概率、战斗上限与例外需要结合模板适配，不能以当前仅过滤 NPC 的接口冒充替代已完成。

## 2026-11-29 实现批次：首版基线写入候选配置（静态交付）

按上一节基线把五级权重写入正式候选配置（`bridge/src/main/resources/data/expedition_bridge/expedition_dungeons/`），正式池与自然入口保持关闭（settings `enabled=false`）。

### 可交付地图与候选清单

- 分档表内的 **29 座地图** 进入加权池配置：S 11、M 13、L 3、X 2（见上表）。
- 以下 **10 座留候选清单**（未进入池配置，理由单列）：`aviary`、`heavenly_challenger`、`heavenly_conqueror`、`heavenly_rider`（空中图完整平台连通与坠落待验）；`illager_corsair`、`illager_galley`、`undead_pirate_ship`（登船随机附属件与船舱待验）；`foundry`、`mining_system`（完整矿道、机关与分散出口待验）；`keep_kayra`（需 512 格高口袋试验包与整座拼装验收）。候选清单不删除、不锁权重；验证通过后再按当时基线补入。

### 每图权重（档内均分换算正整数，比例精确）

各档内先均分：每图权重 = 档概率 ÷ 档内图数，乘最小公分母 858 后约分。结果（S/M/L/X）：

| 等级 | S(11) | M(13) | L(3) | X(2) | 总量与比例校验 |
| --- | ---: | ---: | ---: | ---: | --- |
| I | 130 | 60 | 104 | 39 | 档总额 1430/780/312/78 = 55/30/12/3% ✓ |
| II | 3510 | 2244 | 4576 | 2145 | 45/34/16/5% ✓ |
| III | 1365 | 1155 | 3146 | 1716 | 35/35/22/8% ✓ |
| IV | 2106 | 2376 | 7436 | 4719 | 27/36/26/11% ✓ |
| V | 104 | 154 | 572 | 429 | 20/35/30/15% ✓ |

每张可交付地图在 I～V 各级均为正权重；`FormalTierBaselineTest` 以强制 enabled 构造逐图逐级校验，并对每级档总额做整数比例精确断言。

### 竹门等级权重与主世界门

- `settings.json` 写入 `unstable_tier_weights: [15, 25, 30, 20, 10]`（I～V，Codex 基线）；目录 `enabled` 仍为 false，该数组仅供开启时使用。
- 主世界七种门原定概率（15/30/30/15/5/2.5/2.5）不变。

### 环境与出口（开发基线，实测后可调）

- 地表建筑统一 grass、perimeter、first_free_y=96、padding=8、rim=6、foundation_depth=16；`illager_windmill` foundation_depth=24（既有开发案例值）。
- 专项模式按各入口文档：`small_blimp` start_ladder（grass）、`mushroom_mines` start_mine（grass）、`scorched_mines` start_well（rock）、`plague_asylum` start_room（rock）、`mechanical_nest` void+start_deck、`typhon` water+shore_dive（water_depth=12，4～64 范围内）。
- 出口数：S=2、M=2（`illager_fort`=3）、L=3（`ceryneian_hind`=2，两段露头各一侧）、X=4。
- 这些数值是首版调校基线，不是实机验收结论；随合并批次实测后按结果调整。

### 敌对替代名册（继续拟定，当前状态）

- `EncounterPolicy.NON_HOSTILE` 保守清单为当前名册基线：村民、流浪商人、铁傀儡、雪傀儡、海龟及猫/狐/马/牛/羊等友好/中立/被动原版实体在 `hostile_only` 档位被移除；未知实体 ID 一律保留（模组怪以敌对为主，名册过期不误删原内容）；非生物对象（盔甲架、画、效果云）不在过滤范围。
- 已挂接 hostile_only 的图（II～V）：`merchant_campsite`、`greenwood_pub`、`mushroom_village`、`monastery`；I 级保留原 NPC。遗骸和宫殿只在 IV/V 声明 hostile_only 并使用独立站位，原始主体模板未记录待替换 NPC。敌对建筑（掠夺者营地/山贼村庄/堡垒等）未配置名册，遭遇不受影响。
- **涉及通关或关键机关的 NPC 例外：当前四图的模板 NPC（村民/流浪商人/铁傀儡/海龟）均不参与通路或机关**——通路为原门/台阶/半砖，机关为红石与刷怪设施，移除这些 NPC 不阻断通关。因此例外清单暂为空；若后续地图出现依赖 NPC 的机制（如商人开门、村民拉杆），该实体列入例外并改回保留，同时在本文件登记。刷怪笼数据与后续补刷不随名册过滤。
- 已实现部分替代和预算队伍，见[五图预算](#production-costs)。其他建筑继续按模板与实际站位逐图评估。

## 口袋自然补刷名册：候选审查与首批配置（2026-12-11 静态交付）

实测链路已通：二级营地苦力怕同实例对照（拒绝组 561 次满足自身条件的尝试被名册拦、入场 0；允许组累计入场 293 次；观察窗口/逐尝试证据见 PocketSpawnWatch/PocketSpawnTrace，隔离包权重 1000 仅用于取样）。正式配置见下表。二级营地僵尸已在隔离实例验证，正式池与自然入口保持关闭。

### 候选审查（实际安装版本，字节码级）

- **进表方式**：桥接自带 `forge:add_spawns` biome modifier 注入 `dimdoors:dangerous_black_void`（唯一可加载、不改任何原模组的正例来源）。`public_pockets` 用 black_void、私人口袋在个人维度，均不受影响。
- **原版怪谓词**（工具 [audit-spawn-placement-map.cjs](audit-spawn-placement-map.cjs)，joined 字节码）：zombie/skeleton/creeper/spider/cave_spider/witch/enderman 共用 `Monster.checkMonsterSpawnRules`。此谓词要求非和平难度，先将天空光与 0～31 的一次随机值比较，再按维度类型检查方块光上限和局部亮度。锁定的口袋维度与隔离高度包均要求方块光为 0，局部亮度须小于或等于另一次均匀抽取的 0～7 阈值。七种候选共用该判定，实际入场还受地面、实体净空和后续刷怪检查影响；creeper 已有实机证据，其余六种为静态通过。
- **排除**（不进自然补刷）：drowned/guardian（要求水）、slime（同时有沼泽分支和 Y<40 的史莱姆区块分支，首批不引入地形特化刷怪）、husk（canSeeSky）、stray（自然生成检查天空可见性，向上探测时会穿过细雪）、phantom（PhantomSpawner 独立驱动不经表）、silverfish（注册了 checkSilverfishSpawnRules，检查非和平难度、通用落点条件与五格内玩家；本批将其保留给原有刷怪笼和虫蚀方块遭遇）、evoker/vindicator/ravager/vex/pillager（保留其原有结构、袭击、巡逻或召唤来源）、wither_skeleton/blaze（保留下界要塞来源）、ghast/magma_cube/hoglin/piglin/zombified_piglin/strider（下界语义或谓词未全确认，首批不纳入）。
- **BiC 41 个全群系候选**：自身谓词全部拒绝口袋（OVERWORLD_SPAWN_GUARD.md §7.1）→ 不进自然补刷，适合的进首次生成预算遭遇，**保留原维度限制**。

### 首批配置（已写入可加载）

注入表（weight 为全局基线，双人探索待实测调校；minCount/maxCount 为每生成组大小）：

| 实体 ID | 等级 | 战斗定位 | 候选来源 | 建议权重 | 每组数量 |
| --- | --- | --- | --- | --- | --- |
| minecraft:zombie | II～V | 近战基线 | 桥接注入（谓词静态通过） | 100 | 1～2 |
| minecraft:skeleton | II～V | 远程基线 | 桥接注入（谓词静态通过） | 70 | 1～2 |
| minecraft:spider | III～V | 机动/攀爬 | 桥接注入（谓词静态通过） | 40 | 1 |
| minecraft:cave_spider | III～V | 小型/毒 | 桥接注入（谓词静态通过） | 25 | 1～2 |
| minecraft:witch | IV～V | 控制/远程精英 | 桥接注入（谓词静态通过） | 8 | 1 |
| minecraft:creeper | IV～V | 近战爆发（口袋内地形破坏被环境保护拦截） | 桥接注入（**实机已验证**） | 12 | 1 |
| minecraft:enderman | V | 高威胁精英 | 桥接注入（谓词静态通过） | 4 | 1 |

名册（settings `respawn_roster.pocket_by_tier`）：**0=[], 1=[], 2=[zombie,skeleton], 3=[zombie,skeleton,spider,cave_spider], 4=[+witch,creeper], 5=[+enderman]**。tier 0 = 无归属空间（DD 原生地牢口袋/金门奖励房）空名册，保持原生无自然补刷；一级安静（保留 NPC 图不受补刷干扰）；高级靠组合与少量精英提高难度。预置怪、刷怪笼与首次遭遇不经自然名册筛选，已加载的敌人占用后续补刷额度；重预置图（掠夺者堡垒、斗兽场等）实机观察后再议。

### 生态复审（2026-12-12）

1. 群系已按候选权重抽取。按目标权重与群系票数的比值归一化放行，未配置目标时保持原节奏。普通门默认不重复压低稀有怪。
2. 活跃实例内按已加载存活敌人统计，并发限制按实例、等级、单类和受控召唤物分别检查。余烬、回响只覆盖显式字段。上限约束新增自然补刷和两种受控召唤，不删除已有实体。单图调节仍待设计。
3. 本批复核 13 种 BiC，7 种可参与预算，6 种隔离，MM 突变四怪继续待验。见[行为证据](audit/monster-ecosystem-review.json)及[首领和补刷验证方案](DUNGEON_MONSTER_ECOSYSTEM.md)。现有三座生产样板见[正式预算](#production-costs)。

### 验证状态

静态审查 + 定向测试 + 编译通过：全量 **540 项测试 0 失败**（116 类；新增 PocketRespawnConfigTest 3 项、InstanceRespawnRosterTest tier 0 语义；tier 解析放宽到 0..5）。JAR 940741 字节，SHA-256 `c0cba20caabdfd81ce6873ede28ef0f35324fa48dbf2121a1030696bdb63c7a4`。本版已安装至隔离实例，二级营地僵尸与两个维度的首批样区结果见[实测记录](OVERWORLD_SPAWN_GUARD.md#roster-field-batch)。其他等级与正式数值继续待验。

## B3 后续规划：怪物点数预算与候选池（2026-12-12 生态批次已接入扩展）

角色扩展为 melee/ranged/mobile/control/elite/boss，支持环境适配（default/water/void/interior）、首领唯一上限与完成持久化、分级审查（13 种 BiC 中 7 种允许、6 种暂缓）。详见 [DUNGEON_MONSTER_ECOSYSTEM.md](DUNGEON_MONSTER_ECOSYSTEM.md)。

已纳入开发规划，具体点数、怪物名册和权重通过样例验证后再定。首个试点为 III 级商人营地。

- 按地牢或战斗区域配置点数预算，同一预算允许组成不同的敌对小队。候选池按地图和等级配置，条目包含点数成本、抽取权重和战斗角色。近战、远程、精英等角色可设置独立数量上限。
- 建立初始遭遇前先区分模板自带敌怪、刷怪笼与桥接替代怪，将原有威胁纳入预算或折减新增预算。持续补刷单独处理，并核对 Born in Chaos、神化和 L12 区域规则是否叠加强度。
- 初次生成固定种子选队，在可用安全位置内整组预检，入场后保持结果与击杀状态。预算不足或安全位置有限时允许少刷，避免为用完点数而越界或堆怪。
- 先验证 III 级商人营地能形成远程与近战配合，同时保留 I 级原 NPC 和 II 级已验收的替代样例。随后选一张模板内有友好或中立实体的地图，验证预算和名册可复用，正式候选池和自然入口保持关闭。
- 验证覆盖同种子结果、预算和角色上限、无可用候选或安全站位时的行为、原有威胁的扣减，以及重进和重载后不重复生成。

<a id="production-costs"></a>

## 2026-12-14 五座样板的首发预算（待实机调校）

下表为首发预算。基础总点数 II～V 分别为 3、18、27、36，叠加地图 S/M/L/X 的 0、2、6、10 点，再给 IV、V 各预留 3、6 点援军费用。I～III 不出援军。五图为每个保留敌人预扣 1 点。单价、权重、上限分列在下表中，细节见[生态报告](ECOSYSTEM_EXTENSION.md)。正式候选池与自然入口保持关闭，旧门不重抽。

| 档位 | 预算 | 角色顺序 | 单价 | 权重 | 上限 |
| --- | ---: | --- | --- | --- | --- |
| 酒馆 II | 5 | 僵尸 | 1 | 1 | 5 |
| 修道院 III | 20 | 僵尸、骷髅、蜘蛛 | 1/2/2 | 3/2/1 | 6/4/2 |
| 酒馆 III | 20 | 僵尸、骷髅、蜘蛛 | 1/2/2 | 3/2/1 | 7/4/2 |
| 营地 IV | 24 | 僵尸、骷髅、重装骷髅 | 1/2/4 | 2/1/2 | 4/2/2 |
| 修道院 IV | 26 | 僵尸、骷髅、僵尸劫徒 | 1/2/3 | 2/2/2 | 5/3/2 |
| 酒馆 IV | 26 | 僵尸、骷髅、僵尸劫徒 | 1/2/3 | 2/2/2 | 5/4/2 |
| 营地 V | 30 | 召骨首领、重装骷髅、骷髅、僵尸 | 10/4/2/1 | 1/3/2/1 | 1/2/2/2 |
| 修道院、酒馆 V | 32 | 召骨首领、僵尸劫徒、骷髅、僵尸 | 12/3/2/1 | 1/3/2/1 | 1/2/2/2 |

遗骸与宫殿先保留近战、远程、双精英及 V 首领的费用，最后按 3:1 权重尝试追加一名普通近战或远程。遗骸近战/远程上限 6/4，宫殿为 8/5。遗骸精英重装骷髅每只 4 点，宫殿精英僵尸劫徒每只 3 点。V 召骨首领 12 点。完整人数见[大地图分配](ECOSYSTEM_EXTENSION.md)。

2026-12-14 第二批：感染神殿与瘟疫收容所（L）接遗骸同级架构（近战/远程/机动/精英），开局分别 28/34 与 27/33 点，低于遗骸以对应原生刷怪笼密度；荆棘塔（X）接宫殿同级架构，远程权重提高，开局 34/40 点。三图机动池为蜘蛛/洞穴蜘蛛，无机制权重 5。详见[三图投放](ECOSYSTEM_EXTENSION.md#感染神殿瘟疫收容所与荆棘塔2026-12-14-第二批)。

IV 先选精英，V 先付首领费用。护卫使用其余预算，首领自己不额外抽机制。角色许可与保留实体仍按 EncounterPolicy.ROLE_ELIGIBILITY 审核。营地 I～III 和修道院 I～II 未调整。

- **复审结论**：六种 BiC 暂缓实体继续隔离并补全证据（爆破工炸弹无主源爆炸、萤火直写火焰、孪生骷髅分裂子体额度冲突、幻影苦力怕父体丢弃、夜魇/游魂自移除）；MM 四种突变怪继续延后实机（震波直写、多部件、变异爆炸与仆从、末影人劫持）。见 [monster-candidate-review-20261213.json](audit/monster-candidate-review-20261213.json)。
- 召唤按实例分开记录决策、最终添加结果和未确认次数，详见[生态文档](DUNGEON_MONSTER_ECOSYSTEM.md)。[预算验收门](DUNGEON_MONSTER_ECOSYSTEM.md#budget-gates)固定读取随包发布的地图条目，原测试门继续作为对照。旧首领身份兼容、致命事件取消及拒绝后重试已补离线回归。服务器上的实际事件顺序仍需下轮小测。

## 2026-12-14 地牢生态复核

- [逐图权重与优先级](ECOSYSTEM_EXTENSION.md)覆盖 9 张图的 25 张权重表。专属门的 8 种地图与等级组合保留独立权重，补刷、人口快照和观测共用经校验的最终规则。
- [规划扫描](audit/ecosystem-sweep-20261214.json)有 3 组可比的相邻普通预算档，首领过渡与缺少预算的地图单列。共生、适应只作候选分析。29 张正式 WDA 地图中 17 张列有刷怪笼类型。
- 浴场和机械巢穴保留水生动物，蘑菇村庄 II～V 过滤海龟，三图均未追加预算小队。未根据模板清单推断实际可用落点。
- 酒馆验收门覆盖 II～V。参见[最新构建](audit/ecosystem-rebalance-build.json)，尚未安装和实测。此前 `a41297b` 的[初版构建](audit/ecosystem-extension-build.json)为 1,262,544 字节。

## 2026-12-13 地牢战斗机制与怪物协同系统（历史初版，现行配置见上表）

机制框架与首批五种机制已落地，机制与怪物共用同一份生成预算，选队阶段共同结算。正式候选池与自然入口继续关闭。详见 [DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics](DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics)。

- **注册表**：`mechanics.json` 定义守护（4 点/精英）、狂乱（3 点/近战+精英）、护甲（2 点/近战+远程+精英）、坚韧（2 点/近战+精英）、稀有坚韧（4 点/近战+精英）、强壮（3 点/精英）；护甲/坚韧/稀有坚韧/强壮互斥，守护与狂乱互斥，强壮+狂乱同怪加收 1 点协同费；实体原生能力计数（重装骷髅 1、僵尸劫徒 1、门骑士 2、混沌堕骑 2、召骨首领 2）纳入机制数量上限。
- **数量上限**　普通角色最多分配一项，精英最多两项。原生能力占名额，受护也占一项，合计不得超过两项。当前精英均有原生能力，强壮与狂乱不能同时抽给同一只。五级首领没有付费机制。
- **运行时**　同一首发小队的守护者仅保护一至两名有空位的队友。守护半径 8 格，减伤 50%。强壮在预警后增强一次直接近战。狂乱一击跨两线也先预警。详见[结算顺序和反馈](DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics)。
- **配置**　营地 IV 抽护甲、坚韧、狂乱，修道院 III 抽护甲、坚韧，IV 再加狂乱、守护。局部无机制权重 6，省略时沿用选定时的全局权重。两图 V 保持无机制。强壮只在[专用工程对照](DUNGEON_MONSTER_ECOSYSTEM.md#mechanic-gates)内试验。
- **诊断**　`encounterBudget` 分计划和实放记录机制数与费用。实放按安全位置重算，守护没有合格队友就退费。核对 `placedMechanicPoints`、`guardedMembers` 及含预扣和机制费的 `usedPoints`。

## 2026-12-04 实现批次：点数预算与候选池机制（静态交付）

B3 点数预算机制落地（机制先行，正式数值待样例验证后定）：

- **预算与角色池**：`encounter_budget` 可选字段按等级配置点数预算与角色池——当前角色为 {melee, ranged, mobile, control, elite, boss}，每条角色含点数成本、抽取权重、数量上限与实体选择（仅允许已审查替代类型）；预算与普通 1:1 名册同层互斥，且必须与 hostile_only 同层成对。目录加载时校验角色实体已注册。
- **确定性选队**：`EncounterBudget.select` 纯函数——同种子/同输入选同一小队；角色带权抽取、逐角色上限、位置数裁剪；预算余量买不起任何可抽角色或全部角色到上限时允许少刷（under-fill），绝不为用完点数越界或堆怪。
- **原有威胁折减**：放置阶段统计被保留的敌对模板实体，选队前每只按 melee 角色成本折减预算；无 melee 角色时按最便宜角色的点数折减。已有威胁达到预算时，剩余点数归零。刷怪笼产物与自然补刷仍不进入预算（来源分离见 SPAWN_SCALING_REVIEW.md）。
- **管线接入**：WdaBuildJob 在预算路径下把过滤位置按 (x,y,z) 确定性排序，小队按序落位；沿用整组落点预检、失败回滚与骷髅补弓。预算路径对不安全站位按固定顺序跳过并顺序尝试其余候选点（候选耗尽允许少刷），普通名册路径仍保持不安全站位确定性隔离（已实机验收语义）。重进/重载不重抽（小队只用于首次生成，实体持久存活）。
- **生产状态**：正式目录条目继续保持已实机验收的普通名册，暂不写预算数值（FormalTierBaselineTest 锁定“生产无预算”）；初版样例预算在测试夹具 `expedition_dungeons_test/merchant_campsite.json` III 级（预算 10：melee 僵尸 成本1/权重3/上限6，ranged 骷髅 成本2/权重2/上限2），并新增独立对照门 `camp_budget`（工程案例 `expedition_bridge:acceptance/camp_budget`，同种子 20261104、同目标建筑）供隔离小测对照，camp_iii 普通名册样例保持不变。正式点数、角色构成与权重待实机样例验证后再写入生产条目。
- **刷怪笼威胁核对（只读）**：两个试点图可达模板刷怪笼数量均为 0（content-catalog-audit.json：merchant_campsite / monastery spawners=0、spawnerTypes=[]、naturalSpawnOverrides={}），同区域不存在刷怪笼附加威胁；仅存威胁为替代小队与自然补刷（BiC 注入，见 SPAWN_SCALING_REVIEW.md）。
- **验证**：预算机制批次新增 EncounterBudgetTest 11 项、TierPoolSelectionTest +1、EncounterSelectionPersistenceTest +1（全量 513 项）；审查修正批次新增威胁折减/长整型权重测试 1 项（全量 514 项，提交 9a49893）；本批新增 AcceptanceFixturesTest camp_budget 铆定 1 项（全量 515 项）。全量 515 项通过（0 失败 0 错误 0 跳过），编译、jar、reobfJar 成功。JAR 913686 字节，SHA-256 `A4F94FF7B53FD986450BDEBC9F1EA05A5CC801B44213B19590A9951101896E69`。未安装、未实机。回执 [b3-budget-gate-build.json](audit/b3-budget-gate-build.json)。

## 2026-12-04 实现批次：III 级营地遭遇与修道院复用（静态交付）

B3 小批扩展第一步落地（不建点数预算，预算池为后续批次）：在同一营地补 III 级遭遇，并把已验证的替代规则复用到第二张带友好/中立实体的图。正式候选池与自然入口继续关闭。

### 商人营地 III 级：远程与近战小队配合

- 配置：`merchant_campsite` III 级 encounters 增加 `hostile_replace`，`encounter_replacements.3 = [minecraft:zombie, minecraft:skeleton]`；II 级名册不变（纯近战僵尸，已实机验收），I 级继续保留原 NPC，IV～V 保持 hostile_only 只过滤。
- 名册语义：每位置仍 1:1 生成一只，用现有 `种子⊕坐标` 确定性从名册抽怪——营地内自然形成近战+远程混合小队；精确的远程占比与角色上限属点数预算批次，不在本批锁定。
- 骷髅位置审查（白名单扩展依据）：骷髅与僵尸同体积（0.6×1.99），在已实机验收的营地 NPC 站位（两格空气+稳固支撑）同样成立；无地形破坏行为；口袋无直射天光（僵尸持久性已实机验证，日晒条件同样不适用）；远程 AI 在开阔营地可用；不参与通路或机关。据此 `EncounterPolicy.REVIEWED_REPLACEMENTS` 扩展为 {zombie, skeleton}；其余未审核类型（苦力怕、尸壳、猪灵等）继续在目录加载时拒绝。
- 沿用全部既有护栏：整组落点预检（边界/脚下支撑/两格空气/无流体/实际碰撞体/互不重叠）、中途失败回滚、不安全站位确定性隔离、替代只在首次生成执行、重进/重载不重复。

### 修道院 II 级：替代规则复用验证

- 选图依据：`monastery` 同时含友好村民与中立铁傀儡两类模板实体（NON_HOSTILE 覆盖两类的过滤），且 WdaBuildJob 已有 keepType 感知的 `matchesEntities` 精确核对，是最强的复用验证对象；其他候选（绿林酒馆无实体核对、蘑菇村庄仅海龟）留待后续扩展。
- 配置：`monastery` II 级 = hostile_only+hostile_replace，名册 `[minecraft:zombie]`（镜像已实机验收的营地 II 级规则）；I 级保留原 NPC，III～V 保持 hostile_only。
- 复用证明：替代管线（WdaBuildJob.spawnReplacements）与策略函数（EncounterPolicy）为全图通用，修道院无需任何新代码路径；同目录校验、白名单、整组预检与回滚自动适用。铁傀儡位（2.7 高实体）替换 1.99 高僵尸空间富余，村民位与营地 NPC 位同构。

### 验收夹具与测试

- 新增 `camp_iii`（III 级深色橡木门）与 `monastery_ii`（II 级橡木门）两个固定对照门，均铆定生产候选条目与默认结构种子 20261104：camp_i/ii/iii 同种子同图仅遭遇处理不同；monastery_ii 与营地门同种子验证规则可移植。
- 测试：EncounterPolicyTest 更新白名单决策表并新增 III 级混合名册两项；EncounterSelectionPersistenceTest 新增混合名册 JSON/存档往返；FormalTierBaselineTest 更新四图遭遇断言（营地 II/III 替代、修道院 II 替代）；AcceptanceFixturesTest 扩展三营地门对照与修道院复用断言。
- 全量 500 项测试通过、0 失败 0 错误 0 跳过（原 496 + 本批 4），编译、jar、reobfJar 成功。JAR 902643 字节，SHA-256 `48E13BE5EA5B2B17EF2EEE9B937DA1C96D1C257D705A24F557A03CD290BE4B64`。未安装、未实机。回执 [b3-tier3-monastery-build.json](audit/b3-tier3-monastery-build.json)。

### 实机安排（并入下一轮合并小测，不在本批执行）

- `camp_iii`：同种子 III 级营地，替代数量 = 过滤模板实体数；僵尸与骷髅混合且位置确定；骷髅能远程攻击且不穿墙；I/II 级门结果不受影响；重进不刷新、跨重启保留。步骤与成功条件见 [B1 小测](WDA_RUNTIME_BATCH1.md#商人营地-iii-级与修道院-ii-级替代扩展2026-12-04-新增案例待合并实测)。
- `monastery_ii`：村民与铁傀儡位全部被替代为僵尸，建筑/农园水位/通路/容器保留，`matchesEntities` 核对通过；I 级门保留原 NPC。
- 同步核对实体来源、落点、精英数量与神化叠加（静态结论见 [SPAWN_SCALING_REVIEW.md](SPAWN_SCALING_REVIEW.md) 2026-12-04 条目与 [b3-replacement-spawn-audit.json](audit/b3-replacement-spawn-audit.json)）。

后续审查修正。预算模式按固定顺序跳过不安全站位，候选耗尽时允许少刷。保留敌对模板实体按 Enemy 分类计数，扣点上限为总预算。刷怪笼尚未接入预算，地图启用预算前仍需核查笼内威胁。

## 2026-11-29 实现批次：商人营地敌对替代样例（静态交付）

首个替代样例落地（先验一张图，再扩展）：商人营地 II 级在原友好/中立 NPC 位置 1:1 生成敌对怪，替代普通近战基线。

- 配置：`merchant_campsite` II 级 encounters 增加 `hostile_replace` 令牌，`encounter_replacements.2 = [minecraft:zombie]`；III～V 保持 hostile_only 只过滤不替代。I 级保留原 NPC。
- 规则：`hostile_replace` 必须与同层 `hostile_only` 成对、且必须有名册（读配置时拒绝单边配置）；名册实体必须已注册（目录加载时校验）；生成时必须是 Mob。
- 位置：被过滤的模板实体原位（原 NPC 站立处，模板自证可站立）；生成前核对两格空气与无流体，阻塞则隔离实例而非静默换位。
- 确定性：每位置用 `种子 ⊕ 坐标` 从名册取怪与朝向，重进/重载/复审计不重抽；替代怪 persistent，不会自然消失。
- 重进语义：替代只在首次生成（放置阶段）执行一次；重进加载既有实体，不会重复生成，建筑、地图箱与通路不受影响（通路检查基于方块，怪物不占方块）。
- 验证：EncounterPolicyTest 5 项新决策表（原 4 项过滤表保留）、EncounterSelectionPersistenceTest 4 项（快照往返/旧档回退/非法组合拒绝）、FormalTierBaselineTest 更新断言；全量 494 项通过、0 失败 0 错误，编译与打包成功。JAR SHA-256 1f564d250d8359341d0c03c160ba940bde34ec63a202636adc1e347eff073f86。未安装未实机。
- 实机对照（并入下轮合并小测）：I 级门与原 NPC 对照、II 级门替代数量与位置、建筑/地图箱/通路保留、返回后重进不重复生成、跨重启替代怪仍在。
- 扩展路径：同一机制按图扩展时只需在条目中加令牌与名册；名册按 FORMAL_TIERS 逐级敌对组成逐步扩为 II 近战、III 远程/小队、IV 精英、V 高威胁精英/首领，精英概率与上限属 B3 后续。

## 2026-11-29 收尾批次：替代样例加固（静态交付）

按用户复核意见收口三处：

1. **名册校验前移**：目录加载阶段拒绝未经审核的替代类型——`EncounterPolicy.reviewedReplacement` 白名单首版只含 `minecraft:zombie`；未审核 ID（含友好生物与模组怪）在 `DungeonCatalogLoader` 直接拒绝，到不了施工。生成阶段保留已注册与 Mob 的防御性校验。
2. **整组落点预检**：生成任何替代怪之前，先对全部位置预检——口袋边界（reservation）、脚下支撑（face-sturdy）、两格空气与无流体、实际碰撞体（AABB × 方块碰撞形状，AND 相交即拒绝）、替代实体之间的重叠。任何一处不安全→整批不写世界、实例隔离（同种子同位置可复现）。注册中途失败→回滚本批已放出的替代怪（discard）并记录失败原因。
3. **I/II 固定对照门**：新增 `camp_i`（I 级樱花）与 `camp_ii`（II 级橡木），均铆定本轮生产候选条目 `expedition_bridge:merchant_campsite` 与同一默认结构种子 `20261104`——同一结构图、只有等级遭遇处理不同。验收命令与成功条件（I 保留原 NPC、II 替代数量与位置、地图箱与通路、重进不刷新、跨重启保留）写入 [B1 小测](WDA_RUNTIME_BATCH1.md)。旧 `oak_camp` 是旧测试配置，不能代替。

验证：AcceptanceFixturesTest 新增对照门断言（同种子/同条目/I 无覆盖/II 替代名册/白名单），EncounterPolicyTest 新增白名单决策表；全量测试与打包通过，正式池与自然入口关闭，未安装未实机。



## 2026-11-29 正式方向：全整合包宝箱奖励平衡

覆盖受管地牢和外部世界的生成宝箱，包括 WDA、原版、失落城市及其他模组箱子。统一按实际收益平衡，分别核对单箱概率、每处总箱数和单位时间可重复获得的收益。高稀有度和高强度奖励更少出现，且对应更高的获取难度；同档来源的预期收益相近，保留各结构的主题与特色物品。

保留普通补给、原地图和通关所需物品的用途。把强装备、词缀、宝石和成长材料纳入同一预算。按装备实际强度评估 Apotheosis 词缀装备，避免只看稀有度名称或按基础物品重复计算。对可认定的受管实例使用实际等级；外部来源按结构危险、前置门槛、箱子数量和重复获取速度评档。金门保留专用奖励定位，既有 III+／金门成长限制仍适用。外部箱子是否也可产出受限成长材料，留待另行确认。

先审计基础战利品表和附加注入，再用代表性低、中、高风险箱子验证概率和总收益。优先在数据包／配置中按来源调整，只有需要读取实例难度或现有数据入口不足时再由桥接处理。已开箱库存保持原样，现有未开箱容器是否采用新表需在测试说明明确。只覆盖系统生成奖励，不处理玩家自建存储。正式权重、品类和完整来源清单仍待核定。

2026-12-16 [科技补给试点](tech-loot/REPORT.md)仅对开发存档启用独立数据包之后新建的三图签发，既有未开箱容器也不回填。整座建筑先限制总份数，再限制高价值组最多一次。实际收入按首开后的入槽结果计，试点材料在这部分池内的最低级别不限制其原有合成和外部来源。

2026-12-16 [Silent Gear 来源复核](silent-gear-review/REPORT.md)将装载时注入的下界要塞子表与原箱装备、神化全局修饰器分别核算。药水箱低级越级风险待实测，暂未将下界材料列作受限成长材料。未解析表名不计为零收益。

[WDA 旧表名处理](WDA_LOOT_REPAIR.md)仅让 9 个可达的模板位置按同图普通箱、补给或木桶表回退。统计实际产出时按最终绑定表名及具体门级记录，不能把 9 处当成每座建筑固定新增的箱数。未调整五级权重。

[EL 来源核对](enigmatic-loot-review/REPORT.md)区分父表抽中子表、子表抽到物品、全局修改器与实际入槽。强盗塔相关箱的 1/38 只适用于抽到沙漠神殿子表。估值时按每座实际生成的箱数统计，避免把子表路径与原箱收益重复计入。

2026-12-16 [神化注入专项](loot-injection-review/REPORT.md)完成原件复核。样本覆盖商人营地、修道院、荆棘塔、神化塔和原版对照。原表及子表、预装内容、原物品转换、额外装备与宝石、独立展示框分开入账。口袋维度没有匹配的原生额外装备定义，现有装备栈仍可参与转换。不要把规则阈值相加。后续按生成来源与门级控制，同一维度的稀有度配置不能表达五级差异。

2026-11-28 · 实现批次（B3 测试配置阶段）：可配置候选池与遭遇选择逻辑已落地，数值均为测试配置，未启用正式池；正式参数仍待用户定案。实现细节见 [候选池与遭遇选择实现](#候选池与遭遇选择实现批次)。

2026-11-28 · 设计草案，待用户定案，当前未实施。依据 2026-11-28 玩法决定：所有可交付地图可在五级探索门中抽到，各级保留非零候选权重；高难度提高大型地图的相对权重，并调整同图内部遭遇、陷阱和奖励。本文件只提提案，不锁定任何正式参数。

## 规模分级提案（依据既有审计证据，待定）

39 座建筑按主体尺寸、模板数与拼装复杂度分为四档；规模不与战斗等级硬绑定，只影响同等级内的相对权重与遭遇密度。

| 档 | 建筑（提案） | 依据摘要 |
|---|---|---|
| S 小型 | merchant_campsite、illager_campsite、fishing_hut、wishing_well、草原/蘑菇小屋、giant_mushroom、illager_windmill、lighthouse、jungle_tree_house、small_blimp | 单/双主体、低模板数；oak_camp 已实机 READY |
| M 中型 | bathhouse、abandoned_temple、greenwood_pub、mushroom_village、bandit_village、illager_fort、bandit_towers、coliseum、monastery、mushroom_mine、scorched_well、typhon、mechanical nest | 多件主体或完整村庄/塔群；单次生成负载中等 |
| L 大型 | infested_temple（12 层 46 模板）、plague_asylum（地下 33 模板）、ceryneian_hind（三件 48³ 骨架） | 完整图规模大、内部通行长 |
| X 巨构 | shiraz_palace（144×96×144）、thornborn_towers（34 资源、绝对根 129） | 首件负载最高，保留完整尺寸 |

## 五级权重提案（待定，未实施）

- 每级对全部可交付候选保持**非零权重**。现有模型的每级非空检查不足；正式目录须逐项校验每张可交付地图在 I～V 各级均有正权重。
- 高等级提高大型地图相对权重。示例方向（数值仅为示意，正式值待用户确认）：I 级 S/M/L/X ≈ 55/30/12/3，III 级 ≈ 35/35/22/8，V 级 ≈ 20/35/30/15。
- 同图内部遭遇、陷阱与奖励按等级调整：等级越高，同一地图使用更多/更强遭遇件、更少友好件，宝箱奖励按本页 2026-11-29 全局平衡方向处理，首领/精英附加池随等级扩展。
- 不稳定门先抽等级再抽内容，等级权重继续沿用 settings.json 的 `unstable_tier_weights`（五级非负、合计大于 0），本批不提供内置默认值。

## NPC 与遭遇池规则（提案，待定）

- **友好/中立 NPC 保留仅在 I 级樱花木门**：merchant_campsite、greenwood_pub、mushroom_village、monastery 的村民/流浪商人/铁傀儡/海龟等原 NPC 仅在 I 级保留；II 级及以上默认改用仅含敌对怪物的遭遇池（具体名册与例外待定）。敌对建筑（illager_campsite、bandit_village、illager_fort 等）不受此条限制。
- 无友好 NPC 的建筑（hind、coliseum 等）保持原遭遇，不擅自增删。
- 机关保留：各等级均保留原建筑关键机关、刷怪设施与探索路线，已生成实例不做改动。

## 生成来源区分（设计原则）

- **首次生成实体**：原模板自带的实体放置（如海龟、村民、骷髅附件）——按上节 NPC 规则在 I 级保留、其他等级由遭遇池覆盖。
- **刷怪笼**：原模板刷怪笼数据保持原样，不随等级换池；刷怪笼是既有实例的一部分，重进不刷新。
- **后续补刷**：实例维度的自然补刷与神化/In Control 强化叠加按 L12/L13 分区规则另行处理（B3 批次），不在本文件定案。
- 奖励：WDA 保留主题与关键物品，奖励概率可重新平衡；III+ 与金门成长材料、一次性首领奖励仍属 B4 批次。

## 数据挂钩提案（已实现测试配置版本）

- 候选格式 v1 已支持每项 `tiers` + `weight`；新增可选 `tier_weights`（五级正值数组，缺省沿用单 weight）与可选 `encounters`（按等级名册，默认空 = 保留原遭遇；token 目前仅 `hostile_only`，未知 token 配置期拒绝）。
- 已落地：enabled 目录逐图逐级校验（每张可交付地图覆盖 1..5 且每级正权重）；选择按 per-tier 权重；遭遇名册随选择快照持久化，重进/重载不重新抽取；首次生成实体按名册在放置时过滤，刷怪笼数据与后续补刷不动，原模板文件不修改。
- 正式实现前必须先在隔离实例验证：选择确定性不受新字段影响、旧快照仍可解码、资源重载不重置已选实例（静态层已由 456 项测试覆盖，实机留待下一轮小测）。
- 开启正式目录不代表自然入口、战斗、奖励与保护系统完成；不单独作为发布开关。

## 候选池与遭遇选择实现批次

2026-11-28 静态交付（未安装、未实机），全量 456 项测试与打包通过。测试配置夹具在 `bridge/src/test/resources/expedition_dungeons_test/`；主资源 `expedition_dungeons/settings.json` 保持 enabled=false，正式候选池与自然入口继续关闭。

### 商人营地对照样例（hostile_only 例外影响清单）

| 来源 | I 级（樱花木门） | II～V 级 | 说明 |
| --- | --- | --- | --- |
| 模板自带实体（首次生成） | 保留全部原遭遇（村民、流浪商人、海龟等） | 仅保留敌对实体；友好/中立/被动（村民、流浪商人、铁傀儡、海龟、猫、家畜等）移除 | 过滤在放置时于内存执行，不修改原模板文件 |
| 刷怪笼 | 原样 | 原样 | 刷怪笼是既有实例的一部分，重进不刷新；不随等级换池 |
| 后续补刷 | 不改 | 不改 | 实例维度自然补刷与神化/In Control 叠加属 L12/B3 后续，不在本批定案 |
| 机关与通关 | 原样 | 原样 | 商人营地无关键通关机关；帐篷/营火/地图箱方块不删改 |
| 战利品 | 地图箱保留 | 地图箱保留 | 保留地图箱的用途，普通奖励按全局规则平衡；III+ 成长材料与首领奖励属 B4 |

影响与替代方案：II+ 商人营地失去村民/流浪商人交易与海龟——交易保留于 I 级门；II+ 营地为纯敌对战斗遭遇。若后续需要 II+ 保留交易，可新增名册 token（如 `keep_traders`）再评估，不在本批实施。敌对建筑（掠夺者营地、山贼村庄、掠夺者堡垒等）未配置名册，遭遇不受影响。

### 保守原则

未知实体 ID 一律保留：模组怪以敌对为主，名册过期不得误删原内容；非生物对象（盔甲架、展示框、画、效果云等）不在过滤范围。未知名册 token 在配置读取时直接拒绝，绝不静默降级。


## 已定案与仍待后续

2026-11-29 更新：Codex 首版基线已采纳并写入候选配置（见上方实现批次），用户明确不必再逐项确认。已定：规模分档、五级档概率、竹门等级权重、档内均分方式、候选清单边界、NPC 过滤四图与例外原则。仍待后续（不阻塞本批）：逐图逐级敌对组成与精英概率、战斗上限、B4 奖励与首领、实机调校（合并批次）。以下为历史待定记录，不覆盖新基线。

## 历史待用户定案（2026-11-28，已被 2026-11-29 基线取代）

1. 规模分档与五级权重具体数值；不稳定门等级权重（当前实现为每图 `tier_weights` 数组，正式值待确认；测试配置：S 型 12→4 递减、X 型 4→12 递增、原生均权）。
2. 友好/中立 NPC 保留于 I 级的建筑名单与例外；II+ 敌对遭遇池的具体名册（当前测试名册仅 hostile_only + 保守清单）。
3. 同图按等级调整遭遇/陷阱/奖励的方式（换池已落地；精英件、密度与奖励扩展属 B3 后续与 B4）。
4. 测试配置夹具中的数值是否作为正式值起点，或按提案的档位乘数另行生成。
