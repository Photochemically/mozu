# B4 · Enigmatic Legacy 2.30.1 战利品来源审查

2026-12-16，基线 `ff99e6b`。本轮只读核对模组字节码、锁定 JAR 与实例配置，未改代码、未改战利品、未安装、未启动游戏。详见[逐项证据](enigmatic-loot-review.json)、[复算脚本](audit-enigmatic-loot.cjs)与[定向测试](audit-enigmatic-loot.test.cjs)。

## 结论一句话

Enigmatic Legacy（下称 EL）**只把自定义地牢战利品注入到原版箱表**（`minecraft:chests/*` 等 25 张），不直接写 `dungeons_arise:`（WDA）或 `dimdoors:`（维度门）表；但 WDA 与维度门原生房间里有大量箱子引用这些原版表，因此 EL 奖励会**传递性**流入 WDA 箱与维度门房间，其中若干是越级风险。

## 三条入口路径（字节码核实）

| 路径 | 实现 | 门控 | 命中范围 |
| --- | --- | --- | --- |
| 箱表注入 | `EnigmaticEventHandler.onLootTablesLoaded`（`LootTableLoadEvent`） | `CustomDungeonLootEnabled=true` | 仅 25 张原版 `BuiltInLootTables` |
| 全局修改器 | `SpecialLootModifier`（唯一 GLM 条目，`replace=false`） | 逐项 | `minecraft:chests/` 前缀与 6 张考古表 |
| 掉落/起始/进度 | `onLivingDrops`、`grantStarterGear`、`onAdvancement` | 各开关 | 实体掉落、首次生成、进度（非箱表） |

EL 2.30.1 **不自带任何 `data/enigmaticlegacy/loot_tables/`**，也不通过箱表 JSON 定义注入；全部在运行时用反射/字节码构造 LootPool 追加。

### 箱表注入：25 张原版表

[脚本](audit-enigmatic-loot.cjs)从 `SuperpositionHandler` 的 10 个清单方法解析出注入目标（原版字段名经 Forge SRG `BuiltInLootTables.<clinit>` 逐项还原为表 ID），去重后 25 张：

- **主世界 epic + 文献**（`getOverworldDungeons`）：`simple_dungeon`、`abandoned_mineshaft`、`stronghold_crossing`、`stronghold_corridor`、`desert_pyramid`、`jungle_temple`、`igloo_chest`、`woodland_mansion`、`underwater_ruin_small`、`underwater_ruin_big`、`shipwreck_supply`、`pillager_outpost`（`shipwreck_supply` 不注入文献）。
- **spellstones 按群组**：`village_armorer`（土）、`village_temple`（风）、`nether_bridge`+4 张 `bastion_*`+`ruined_portal`（下界）、`underwater_ruin_*`+`shipwreck_treasure`+`buried_treasure`（水）、`end_city_treasure`（末地）、`desert_pyramid`/`jungle_temple`（风土混合）、`stronghold_corridor`/`stronghold_crossing`（末土混合）。
- **文献库**（`getLibraries`）：`stronghold_library`、`shipwreck_map`。

`getVillageChests()` 在本版未被 `onLootTablesLoaded` 调用，村庄武器匠/工具匠等表不注入。

### 注入池与概率语义（关键）

`constructLootPool(name, a, b, entries)` 实际调用 `setRolls(UniformGenerator.between(a, b))`：

- **`epic` 池**：`setRolls(1, 2)` → **每箱恒抽 1~2 次**。主世界 17 项、下界 11 项、末地 14 项，多为原版资源/附魔铁金装，混有 EL 物品。
- **`spellstones` / `literature` 池**：`setRolls(负值, 1)` → 负下限使池**极稀成抽**（约 `1/(2-a)` 概率抽 1 次，a=-12→约 1/14，a=-20→约 1/22，a=-24→约 1/26）。命中后按条目权重选 1 件。

主世界 `epic` 池关键 EL 条目（权重/抽）：`iron_ring`(20)、`common_potion(haste)`(20)、`magnet_ring`(8)、`unholy_grail`(1)、`lore_inscriber`(5)、`earth_heart`(7，水类表/`pillager_outpost` 剔除)。spellstones 池按群组给 `golem_heart`/`angel_blessing`/`ichor_bottle`/`eye_of_nebula`/`blazing_core`/`ocean_stone`/`void_pearl`。文献池给 `tattered_tome`/`withered_tome`/`corrupted_tome`。另有 `specialpyramidloot`(insignia)、`darkest_scroll`(bastion_treasure)、`el_special`(thicc_scroll/lore_fragment/三叉戟)。

### 全局修改器（`SpecialLootModifier.doApply`）

仅当 `this_entity` 是 `ServerPlayer`：

- **Enigmatic Eye**：首个 `minecraft:chests/` 前缀箱，一次性（持久标记 `LootedArchitectEye`）。
- **Ichor Bottle**：一次性去重（`LootedIchorBottle`）。
- **Astral Fruit**：首个 `minecraft:chests/end_city_treasure`，仅「被诅咒者」（`isTheCursedOne`），一次性。
- **Earth Heart**：6 张考古表（`minecraft:archaeology/*`），掷值 `<0.03`（`CustomLoot.EarthHeartChance`）时**清空全部掉落**只留 1 个。

## WDA 交叉引用（传递性）

EL 不直接改 WDA 表，但 11 张 WDA 箱表群引用 EL 目标原版表（`source-paths.cjs` 从 131 张 WDA 表递归追踪）：

| 原版表 | 引用 WDA 表数 | 代表 |
| --- | ---: | --- |
| `simple_dungeon` | 14 | infested_temple_*、thornborn_towers_top_treasure、illager_fort_normal、shiraz_palace_towers、small_blimp_treasure 等 |
| `nether_bridge` | 14 | plague_asylum_potions、aviary_*、heavenly_* 等 |
| `desert_pyramid` | 12 | bandit_towers_*、bandit_village_*、ceryneian_hind、shiraz_palace_* |
| `abandoned_mineshaft` | 7 | giant_mushroom_*、mines_*、mining_system、mushroom_mines_* |
| `woodland_mansion` | 5 | illager_fort_treasure、jungle_tree_house_*、plague_asylum_treasure、shiraz_palace_library |
| `bastion_*` | 4 | foundry_* |
| `pillager_outpost` | 2 | illager_campsite_map/tent |
| `jungle_temple`、`village_armorer` | 1+1 | jungle_tree_house_treasure、merchant_campsite_tent |

29 份候选目录里 14 个目标（全部 I~V 级）都有箱子传递命中，见 `wda.crossReference.matchedTemplates`。`end_city_treasure`、`stronghold_library`、`ruined_portal` 等**无 WDA 子表引用**，末地级 epic 未流入 WDA。

## 维度门原生房间

DimDoors 5.4.4 自带 `dimdoors:dungeon_chest`（10 个口袋房间用，自含内容，不含原版子表，**无 EL 注入**）。但以下房间模板直接绑定 EL 目标原版表：

| 房间 | 引用表 | EL 效果 |
| --- | --- | --- |
| `lab_experimentation`（default 口袋） | `minecraft:chests/end_city_treasure` | **末地 epic**（astral_dust/etherium_ore/extradimensional_eye/recall_potion/mending_mixture/lore_inscriber 等）+ 末地 spellstone（eye_of_nebula/void_pearl）+ corrupted_tome |
| `ruins_oh_no`（classic） | `end_city_treasure` | 同上 |
| `small_desert`（classic） | `desert_pyramid` | 风土 spellstone + epic + insignia + tattered_tome |
| `cage_monolithless`（default，**现役原生门**） | `shipwreck_treasure` | 水 spellstone（ocean_stone，稀） |
| `smile_6`、`trap_rib_tunnel`（default） | `buried_treasure` | 水 spellstone（ocean_stone，稀） |

现役两扇原生门 `chain_t` 无箱子（无 EL），`cage_monolithless` 有 1 箱走 `shipwreck_treasure`。

## 越级风险（低级门）

1. **主世界 epic 恒抽**：任何引用 `simple_dungeon`/`desert_pyramid`/`abandoned_mineshaft`/`woodland_mansion`/`pillager_outpost` 的 I/II 级 WDA 箱，每次开箱都追加 1~2 件 epic 池物品，其中 `unholy_grail`（1/231≈0.4%）、`magnet_ring`（8/231≈3.5%）、`lore_inscriber`（5/231≈2.2%）、`earth_heart`（7/231≈3.0%）、`iron_ring`(20/231≈8.7%) 均属中级以上材料/饰品，越过门级门槛。
2. **spellstone 稀有但直给高级材料**：`golem_heart`/`angel_blessing`/`blazing_core`/`ocean_stone`/`void_pearl` 等低概率流入低级门（约 1/14~1/26 成抽，抽中后按权重必得 1 件）。
3. **维度门 `lab_experimentation` 房间直接挂末地箱表**：该房间 6 处箱子走 `end_city_treasure`，可产出末地 epic 全套，属最显著的越级来源；`cage_monolithless` 的低概率 ocean_stone 风险较低。
4. 所有注入均**不区分门级**——EL 只看箱表 ID，WDA 的 I~V 级共用同一组原版子表，故低级门与高级门拿到同一批 EL 收益。

## 已证实 / 推测 / 待实机

- **已证实**（字节码/资源锁定原件）：三条入口、25 张目标表、池名与 rolls 语义、`SpecialLootModifier` 四个行为、全局修改器条目、EL 无自有表、WDA 与 DD 的引用边、实例配置全开关为 true 且 `EarthHeartChance=0.03`。
- **推测**（结构可能性，非实机命中）：任一次开箱是否真拿到某件 EL 物品，还受选房/选片/其他全局修改器/运气/门级权重影响；`epic` 的「每箱 1~2 件」是结构上的恒抽，不代表必出 EL 物品（池内原版物品占多数）。
- **待实机**：共享箱首开与已取不补、重载不刷新、自动化开箱、多人并发、I/II 级实例实际入槽、`lab_experimentation` 房间实际生成与开箱、Earth Heart 考古替换。

## 不在本轮范围

- 12 个 WDA 缺表（`desert_city_*`、`orion_structures:greenwood_towers`、`illager_fortress_small`、`pillager_palace_*`、`house_tower_treasure`、`mushroom_village_*`、`mushroom_house_barrel`）由 Codex 处理，本审查只归档为 `wda.crossReference.unresolved`，**不当作零命中**。
- 未做任何平衡改动，未生成新表，未改桥接、配置或生产目录。

## 复算

```text
export JAVA_HOME=<JDK 17>
export MOZU_EL_JAR=<EnigmaticLegacy-2.30.1.jar>
export MOZU_WDA_JAR=<DungeonsArise-1.20.x-2.1.58-release.jar>
export MOZU_DD_JAR=<dimdoors-5.4.4-1.20.1-forge.jar>
node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs          # 与已提交证据比对
node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs --check-config   # 额外核对实例配置
node --test work/l13/enigmatic-loot-review/audit-enigmatic-loot.test.cjs      # 8 项定向测试
```

缺原件、摘要不符或指令对不上即报错，不得视为通过。
