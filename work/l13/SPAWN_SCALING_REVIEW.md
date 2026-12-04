# 刷怪来源与强化叠加审查（SM-03 / SM-04 与 B3 输入）

2026-12-04 · 只读补充：替代怪来源与精英/神化叠加核对（B3 小批扩展）。逐路径结论与代码引用见 [b3-replacement-spawn-audit.json](audit/b3-replacement-spawn-audit.json)。

- **模板实体（首次生成）**：过滤只在放置期于内存执行（IslandPlacementRegion 实体入口 + EncounterPolicy），原模板文件与刷怪笼方块实体数据不碰。替代怪在整座建筑完成后按被过滤位置 1:1 生成，每位置用 种子⊕坐标 确定性抽怪，整批预检（边界/脚下支撑/实际碰撞/无流体/互不重叠）全部通过才写世界，中途注册失败回滚本批。
- **刷怪笼**：EncounterPolicy 不读写刷怪笼 NBT；刷怪笼产物不进入替代预算。神化 rogue spawner 无法在口袋内生成（blank 生成器不放置 feature，既有证据）。两个试点图（merchant_campsite / monastery）可达模板内刷怪笼数量为 0（content-catalog-audit.json：spawners=0、spawnerTypes=[]、naturalSpawnOverrides={}）——同区域无刷怪笼威胁；仅存威胁为替代小队与自然补刷（BiC 注入，既有结论）。
- **自然补刷**：替代怪不加入任何自然生成表；实例补刷表仍含 BiC 43 种 forge:any 注入（既有结论）。respawn_roster 只过滤 NATURAL 候选，与替代管线互不干涉。
- **精英数量**：替代怪走 `EntityType.create` + `Level.addFreshEntity` 直写路径，不经自然生成管线（无 NATURAL finalize/special spawn）→ 神化精英/首领转换与词缀掷不作用于替代怪，替代怪为无词缀普通怪，精英贡献为 0。替代数量 1:1 受模板实体数约束，无桥接侧点数预算（点数预算属 B3 后续）。
- **神化叠加**：静态结论为替代怪不与神化强化叠加；口袋内神化精英的唯一潜在来源是自然补刷（当前无证据：boss 自然生成维度表不含 dungeon_pockets，精英结构不在口袋放置）。字节码级“任意 EntityJoinLevelEvent 强化监听”与实机观察留待合并小测。
- 未改配置、未启动游戏、不锁定正式参数。

2026-11-29 自然补刷守卫复核：respawn_roster 仅过滤明确列出的口袋等级或边狱，缺省维持原行为，显式空名单禁止该范围自然补刷。加载时拒绝未知实体；口袋需匹配当前实例的原生口袋编号与边界，金门与无归属空间不套用等级名单。仅过滤 NATURAL 已有候选，不新增刷怪条目。边狱保留 monolith 的候选配置待实际配置与验收。20 项定向测试、编译及打包通过。JAR SHA-256 0B0157ACF9694325BF450FF4220083C6658EF2D3BD08BB897C69B5D3768E115E，未安装未实机。

2026-11-29 · 只读审查。来源：work/mod-audit 提取缓存（锁定版本 JAR 内数据文件）与隔离实例 config 目录实际配置。未启动游戏、未改配置、不锁定任何正式参数。代码内部机制（召唤 AI、实体替换条件等）以配置表面与已知行为为准，标注为待核对项。

版本：Born in Chaos 1.7.5、Mutant Monsters 8.0.8、Apotheosis 7.4.8、In Control 9.5.1、Lost Cities 7.5.7、Dimensional Doors 5.4.4。证据见 [spawn-sources-review.json](audit/spawn-sources-review.json)。

## 1. 四个维度的刷怪来源清单

### 1.1 主世界（minecraft:overworld）

| 来源 | 机制 | 证据 |
| --- | --- | --- |
| 原版刷怪表 | 生物群系自然生成，地区难度（停留时间/人数）叠加 | 原版机制 |
| Born in Chaos | 43 个 `forge:add_spawns`，其中 40 个 `forge:any`（全部生物群系），权重 1～30；bone_imp/firelight 限下界、seared_spirit 限平原 | JAR data/forge/biome_modifier/* |
| Apotheosis 精英结构 | `boss_dungeon` 每区域 6 次尝试（地表）、`boss_dungeon_2_deep` 8 次（深层）、`rogue_spawner` 65 次（地表）/ 85 次（深层）；按生物群系 blacklist（仅海洋/deep_dark 排除）应用 | JAR placed_feature + biome_modifier |
| Apotheosis boss 自然生成 | overworld 1.8%（NEEDS_SKY）、the_nether 2.5%、the_end 1.8% | 实例 config/apotheosis/adventure.cfg |
| Apotheosis 词缀怪 | 自然生成怪 7.5% 概率带词缀装备（Random Affix Chance） | 同上 |
| Mutant Monsters | 突变怪以原版对应怪生成权重的 0.05% 稀释进入（突变僵尸/骷髅/苦力怕/末影人） | 实例 config/mutantmonsters-common.toml |
| Dimensional Doors | 裂隙旁末影人（endermanSpawnChance 5e-5，激进概率 50%） | 实例 config/dimdoors-config.json5 |
| 原版事件 | 袭击、巡逻队、僵尸增援 | 原版机制 |
| In Control | 实例规则文件全为空数组 → 无任何覆盖 | 实例 config/incontrol/*.json |

SM-03（主世界入口附近怪物太难）的构成：原版 + BiC 43 种注入 + Apotheosis 精英结构/词缀 + 突变怪稀释 + 地区难度，全部叠加在同一区域。

### 1.2 城市维度（lostcities:lostcity）

- 维度定义使用 `minecraft:noise` + `multi_noise` 主世界预设 → 城市建在**原版主世界生物群系**上（实例配置：biosphere 风格）。
- 因此城市维度的刷怪 = 原版生物群系刷怪 + BiC 的 `forge:any` 注入 + Apotheosis 精英结构（生物群系匹配即应用）+ 突变怪稀释 + 地区难度。
- Lost Cities 自身无独立刷怪表（citystyle_config 只控制建筑），建筑自带 dungeon/刷怪内容待查（标注为待核对项）。
- 实例配置 `dimensionsWithProfiles = ["lostcities:lostcity=biosphere", ...]`：主世界无城市覆盖。

### 1.3 探索实例（dungeon_pockets 内的桥接口袋）

- 口袋生物群系 `dimdoors:dangerous_black_void`：原版 spawners **全空**（monster: []）。
- **关键发现：BiC 的 `forge:any` 注入对全部注册生物群系生效，包括 dangerous_black_void → 43 种 BiC 怪进入探索实例的自然补刷表。** 实例"后续补刷"不是空的；是否实际刷出取决于光照（monster_spawn_block_light_limit 0、light 0~7）、可刷怪方块与玩家距离。
- Mutant 替换：突变权重挂在原版僵尸/骷髅/苦力怕/末影人的生成权重上；dangerous_black_void 原版权重为空，BiC 注入的是自有实体 → 实例内突变替换基本不触发（待字节码核对替换条件）。
- Apotheosis：boss 自然生成维度表不含 dungeon_pockets；精英结构因口袋维度 `dimdoors:blank` 生成器不放置 feature → 不生成。
- SM-04 解释（证据级）：地牢实例"未见怪物"不等于"没有生成表"——生成表已被 BiC 注入；未见可能与生成周期、建筑内光照、玩家距离及观察时长有关。边狱解释见下。

### 1.4 边狱（limbo）

- 原版唯一自然怪物：`dimdoors:monolith`（weight 100，1～10 只；实例配置 dangerousLimboMonoliths=false，monolith 为特殊行为实体）。
- **BiC 注入同样进入 limbo 生物群系** → 边狱不再只有 monolith。
- **Apotheosis 精英结构无维度限制**：placed_feature 仅 count/in_square/height_range/biome 条件，limbo 生物群系不在 blacklist → boss_dungeon/rogue_spawner 会沿 limbo 噪声生成器尝试放置。**这是边狱出现超强精英刷怪笼结构的风险点，待实机核对。**
- SM-04 解释：未见怪可能与生成条件/时机有关；不能据此认定边狱无怪物或擅自补充新怪物池。

## 2. 强化叠加机制（与"避免人数/地区/神化多重强化"的直接关系）

| 叠加层 | 作用对象 | 实例实际配置 |
| --- | --- | --- |
| Apotheosis 词缀装备 | 自然生成怪 7.5% 带词缀；boss 额外属性（+20～40 血、移速、伤害乘区） | 全模块启用 |
| Apotheosis 战利品注入 | `Affix Item Loot Rules`（`.*chests.*|0.3`）、`Gem Loot Rules`（`.*chests.*|0.20`）、`Affix Convert`（`.*|0.35`） | 默认值 |
| 地区难度 | 原版，随停留时间与在线人数上升 | 原版 |
| BiC 注入密度 | 全生物群系 43 种（含 boss 级：supreme_bonescaller、fallen_chaos_knight、nightmare_stalker、krampus 等低权重精英） | 数据驱动，无配置开关 |
| 突变怪 | 原版怪 0.05% 稀释替换 | 默认值 |

**战利品风险（B3/B4 输入）**：`.*chests.*` 与 `.*` 规则匹配 WDA 原战利品表 → **探索实例内的原宝箱会被注入词缀装备（30%+35% 转换）与宝石（20%）**。Apotheosis 的维度稀有度表未列出 dungeon_pockets → 地牢内装备使用**全部稀有度（common～mythic）**，存在低级门开出神话装备、绕过成长门槛的风险，与"保留 WDA 原战利品、III+ 才产中期成长材料"的既定边界直接相关，需在 B4 前决定处置方式。

## 3. B3 参数建议（只提方向，不锁数值）

1. **探索实例补刷**：实例补刷表已被 BiC 注入。按 2026-11-28 决定（区分首次生成实体/刷怪笼/后续补刷），建议对"后续补刷"单独定案：选项含(a)保留 BiC 注入并纳入等级名册管控、(b)在桥接层过滤实例生物群系生成表（数据包覆盖 dangerous_black_void spawners）、(c)暂不改动仅记录。桥接侧已有 EncounterPolicy 挂接点（首次生成实体），补刷管控需要新挂接。
2. **边狱**：monolith 保留；BiC 注入与 Apotheosis 结构在边狱是否保留/禁用需定案（边狱定位是惩罚中转，不是刷怪场）。
3. **主世界/城市**：Apotheosis 精英结构密度（每区域 6/8/65/85 次尝试）与"城市危险区域与生活区域分开"直接相关，建议纳入 L12-A/B 分区规则，而非全局关闭。
4. **词缀战利品**：WDA 原箱子词缀/宝石注入与"保留原战利品、成长门槛"冲突，建议 B4 前定案（保留原表不受 affix 注入 / 限定稀有度 / 接受现状三选一）。

## 4. 待实机/待字节码核对项

- limbo 是否实际生成 Apotheosis boss_dungeon/rogue_spawner（启动后边狱地形抽查）。
- 探索实例内 BiC 补刷的实际发生率（光照/距离条件满足时的补刷观察）。
- Mutant Monsters 替换是否可能作用于 BiC 实体或 DD 末影人。
- Apotheosis 词缀/宝石注入对 WDA 箱子的实际效果（开箱对照）。
- Lost Cities 建筑自带刷怪内容的实际构成。
- 地区难度在双人场景的量化影响（B5 多人验收时记录）。
