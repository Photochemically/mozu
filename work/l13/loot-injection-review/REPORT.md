# L13 神化战利品注入专项复核

2026-12-16 · 独立复核（本端代码负责人；Codex 另一工作区开发神化四塔只读快照，双方隔离）

基线 `9779804`，主分支，只读核对锁定 Apotheosis 7.4.8 / Placebo 8.6.3 / DungeonsArise(WDA) 2.1.58 及字节码，唯一写入目录 `work/l13/loot-injection-review/`。未启动 Minecraft、未跑 Gradle、未提交 JAR/配置/日志/绝对私人路径或凭据。

- 复现脚本：[audit-loot-injection.cjs](audit-loot-injection.cjs)（`--write` 仅写本目录 JSON）
- 反例测试：[audit-loot-injection.test.cjs](audit-loot-injection.test.cjs)（14 项全过）
- 证据：[loot-injection-review.json](loot-injection-review.json)（schema 1）
- 上游结论引用：[SPAWN_SCALING_REVIEW.md](../SPAWN_SCALING_REVIEW.md) §2「神化叠加」与 B3 建议 4（2026-11-29 条目）

结论先行：**三条注入路径中，只有「原物品转换」和「宝石」会在口袋维度命中；「额外词缀物品」在 `dimdoors:dungeon_pockets` 命中率为 0（所有 100 条词缀战利品条目均维度限定）。** 因此上游「词缀装备 30% + 35% 转换 + 宝石 20%」的叠加表述偏高——口袋内实际是「转换 35%/件（仅工具武器护甲）+ 宝石 20%/箱」，且两者都吃全稀有度（口袋维度未列入任何维度稀有度表）。单靠 Apotheosis 维度配置无法区分同一口袋维度内的不同门级。

---

## 1. 机制（字节码核实）

### 1.1 应用层级与顺序

`data/forge/loot_modifiers/global_loot_modifiers.json`：`{replace:false, entries:[affix_conversion, affix_loot, gems, affix_hook, warden_tendril]}`。

`ForgeHooks.modifyLoot(tableId, list, ctx)`（Forge 47.4.10）：
1. `ctx.setQueriedLootTableId(tableId)` —— queried 表 ID = **顶层表**。
2. 按注册顺序逐个 `modifier.apply(list, ctx)`。

因此修饰器**每张顶层表只应用一次**，`getQueriedLootTableId()` 取顶层表 ID；被 `minecraft:loot_table` 条目引用的**子表走 `getRandomItemsRaw`（不单独套修饰器、不单独匹配表 ID）**，其物品并入父表清单后统一处理。箱子开箱 `RandomizableContainerBlockEntity.unpackLootTable` 设置 `THIS_ENTITY=玩家`、`withLuck(player.getLuck())`。

### 1.2 三条路径（类名 → 方法 → 行为）

| 路径 | 修饰器类 / 类型 | 规则默认（AdventureConfig.load） | 判定粒度 | 玩家条件 | 运气 | 维度稀有度 |
| --- | --- | --- | --- | --- | --- | --- |
| 原物品转换 | `AffixConvertLootModifier` `apotheosis:affix_conversion` | `.*blocks.*\|0`（先）、`.*\|0.35` | **按物品**（每件 35%） | 不要求 | `context.getLuck()` | `AFFIX_CONVERT_RARITIES.get(dim)` |
| 额外词缀物品 | `AffixLootModifier` `apotheosis:affix_loot` | `minecraft:chests.*\|0.35`、`.*chests.*\|0.3`、`twilightforest:structures.*\|0.3` | **按表**（每箱 1 次） | **要求**（`findPlayer≠null`） | `player.getLuck()` | 条目自身 min/max |
| 宝石 | `GemLootModifier` `apotheosis:gems` | `minecraft:chests.*\|0.25`、`.*chests.*\|0.20`、`twilightforest:structures.*\|0.20` | **按表**（每箱 1 次） | **要求** | `context.getLuck()` | `GEM_DIM_RARITIES.get(dim)` |

另有 `affix_hook`（仅当 LootContext 含 `TOOL`，挖掘/击杀工具的词缀/宝石改掉落；**开箱无 TOOL，不生效**）与 `warden_tendril`（仅监守者掉落，与箱无关）。

### 1.3 关键细节

- **首个匹配规则优先**：三条路径都是遍历规则、取第一个匹配的规则并 `break`。因此原版箱（`minecraft:chests/*`）吃 `minecraft:chests.*`（词缀物品 35%、宝石 25%），WDA 箱（`dungeons_arise:chests/*`）吃 `.*chests.*`（词缀物品 30%、宝石 20%）。不是 35% 与 30%、25% 与 20% 相加。
- **转换按物品、跳过不可转与已带词缀**：`LootCategory.forItem(stack).isNone()`（食物/锭/书/地图/马铠等非工具武器护甲）与 `AffixHelper.getAffixes(stack).isEmpty()`（已带词缀）都跳过。可转类别 = bow/crossbow/pickaxe/shovel/axe(heavy_weapon)/sword/trident/shield/helmet/chestplate/leggings/boots。
- **转换在 `.*blocks.*\|0` 下为 0%**：方块掉落表先命中 0% 规则，永不被转换（保护挖掘掉落）。
- **叠加关系**：三条路径互不排斥、按顺序叠加——先转换（原地改物品），再追加一件词缀物品，再追加一颗宝石；后追加的新物品不再被转换。三者是独立事件，期望值不可简单相加。
- **维度稀有度**：`AFFIX_CONVERT_RARITIES` 与 `GEM_DIM_RARITIES` 默认都只列 overworld/the_nether/the_end/twilightforest，**不含 `dimdoors:dungeon_pockets`** → 口袋内转换与宝石都取**全稀有度 common..mythic**（ancient 权重 0，永不中）。

### 1.4 决定性发现：额外词缀物品在口袋不注入

`AffixLootModifier` 经 `AffixLootRegistry.getRandomItem(random, player.getLuck(), IDimensional.matches(level), IStaged.matches(player))` 抽 `AffixLootEntry`。JAR 内 `data/apotheosis/affix_loot_entries/` 共 **100 条，全部维度限定**（overworld/the_nether/the_end/twilight），**无一条空维度或 `dungeon_pockets`** → `IDimensional.matches` 全部不命中 → 返回 null → `ItemStack.EMPTY` → **不追加任何词缀物品**。（`LootController.createRandomLootItem` 空栈即返回。）

对照：宝石的 13 份 `core` 定义空维度 → 在口袋命中；转换走 `LootController.createLootItem` 直接加词缀、不经 `AffixLootRegistry` → 在口袋照常生效。

---

## 2. 真实资源提取（原表自带 / 引用子表 / 预装物品 / 外部注入）

### 2.1 WDA 箱子全用 LootTable、无预装物品

扫描 merchant_campsite / monastery / thornborn_towers 共 66 份结构 NBT：40 个箱子/木桶全部带 `LootTable`（开箱现roll），**0 个带预装 `Items`**。即 WDA 箱内容全部走战利品表，全部受 Apotheosis 修饰器影响；不存在"预装物品"绕过注入的情形。

### 2.2 代表表事实

| 表 | 池 | 引用子表 | 可转换条目（转换路径会作用于这些） |
| --- | --- | --- | --- |
| `dungeons_arise:chests/merchant_campsite/merchant_campsite_map` | 6 | `minecraft:chests/village/village_weaponsmith` | 皮革头/胸/腿/靴 |
| `dungeons_arise:chests/merchant_campsite/merchant_campsite_tent` | 5 | `minecraft:chests/village/village_armorer` | iron_pickaxe、bow |
| `dungeons_arise:chests/monastery/monastery_bridges` | 3 | `minecraft:chests/village/village_plains_house` | crossbow、皮革四件 |
| `dungeons_arise:chests/thornborn_towers/thornborn_towers_top_treasure` | 6 | `minecraft:chests/simple_dungeon` | 铁甲三件、bow、crossbow |
| 原版对照 `minecraft:chests/simple_dungeon` | 3 | 无 | **空**（鞍/金苹果/唱片/命名牌/马铠/锭，均不可转换） |

`simple_dungeon` 是干净反例：其物品无一可被转换路径命中，因此它（无论在哪个维度）只受"宝石"（原版命名空间 25%/箱）与"额外词缀物品"（仅 overworld 等有维度条目的维度）影响，转换路径对它零作用。

### 2.3 口袋内 WDA 箱的实际注入面（模型函数计算，证据 `analysis`）

对 `dungeons_arise:chests/...` 在 `dimdoors:dungeon_pockets`：
- **转换**：`.*\|0.35` → 每件可转换物品（上表右列）35% 被改写为词缀物品，稀有度全 common..mythic，运气=玩家 Luck。
- **额外词缀物品**：0%（100 条目维度不命中）。
- **宝石**：`.*chests.*\|0.20` → 每箱 20% 追加一颗核心宝石（13 选 1），稀有度全 common..mythic，运气=玩家 Luck。

---

## 3. 反例（测试文件均调用被测函数，14 项通过）

- `.*chests.*` 命中 `dungeons_arise:chests/...`、不命中 `dungeons_arise:blocks/...`。
- `minecraft:chests.*` 不命中他命名空间箱（域名过滤）。
- 首个匹配规则优先：WDA 箱吃 `.*chests.*`(0.3)，原版箱吃 `minecraft:chests.*`(0.35)。
- 口袋维度：额外词缀物品条目候选=0（不注入）；核心宝石候选=13（注入）。
- 空维度集合匹配任意维度；非空维度集合不匹配口袋。
- 按表 vs 按物品：宝石/额外词缀按表一次，转换按物品。
- 玩家条件：宝石/额外词缀要求玩家，转换不要求。
- 可转换判定：`iron_pickaxe`/`bow`/`leather_chestplate` 可转；`iron_ingot`/`map`/`golden_apple`/`diamond`/`emerald` 不可转；`horse_armor` 不可转（反例：把锭/食物当可转换会放大转换面）。
- 维度稀有度：口袋未列入两表 → 无钳制。
- **单靠维度配置无法区分口袋内不同门级**：两表都只按维度键，无任何 tier/level/iv 键。
- 修饰器顺序与 `replace:false`；`.*blocks.*\|0` 先匹配使方块掉落 0% 转换。

---

## 4. 已验证 / 推断 / 待实机

**已验证（字节码 + 真实资源）**：修饰器顺序、每表一次、按物品/按表粒度、首个匹配规则优先、玩家条件（findPlayer + 开箱 THIS_ENTITY=玩家）、运气来源（context.getLuck=player.getLuck）、维度稀有度键集合、100 条词缀条目全维度限定、13 核心宝石空维度、WDA 箱无预装 Items、`simple_dungeon` 无可转换条目。

**推断（合理但未运行时观察）**：`AffixLootRegistry.getRandomItem` 空结果返回 null → 空栈（已由 `createRandomLootItem` 空栈返回逻辑佐证）；`LootCategory.forItem` 对 axe 的归类（heavy_weapon，经 `ShieldBreakerTest`）为推断，不影响主要结论。

**待实机**：口袋内开箱实际是否出现被转换的词缀物品与宝石、其稀有度分布是否如"全 common..mythic"预测；玩家 Luck 非零时的品质偏移；多人开箱（多个 THIS_ENTITY? 单人开箱才有 THIS_ENTITY=玩家）行为。**本机实例无 `apotheosis/adventure.cfg` 文件（仓库内找不到），实际配置按上游记录的"默认值"采信，未逐项回读实例目录。**

---

## 5. 风险与最小可逆建议（不改掉率）

| # | 严重度 | 类别 | 内容 |
| --- | --- | --- | --- |
| R1 | 中 | 结论修正 | 上游「词缀装备 30% + 35% 转换」偏高：口袋内"额外词缀物品"实际 0%，仅"转换 35%/件 + 宝石 20%/箱"。成长路线风险（低级门开出神话装备）仍存在，但来源收窄为**转换**与**宝石**两条，且都全稀有度。 |
| R2 | 中 | 维度稀有度 | 口袋维度未列入 `AFFIX_CONVERT_RARITIES` / `GEM_DIM_RARITIES` → 转换与宝石都全 common..mythic，无低级门钳制。 |
| R3 | 低 | 门级区分 | Apotheosis 维度配置只有"维度→稀有度"键，**无法按门级(I/II/III/IV/V)区分**；同口袋内所有门级同一稀有度面。要按门级区分需桥接/KubeJS 层（不在本轮范围）。 |
| R4 | 低 | 玩家条件 | 宝石与额外词缀要求 `findPlayer`；若未来用漏斗/自动管线触发 WDA 箱战利品（非玩家开箱）则这两条不注入，转换仍会注入——行为不对称，属待实机确认。 |

**最小可逆建议（只改范围/上限，不动掉率数值）**：
1. 若决定"保留 WDA 原战利品"，可在实例配置把 `Affix Convert Loot Rules` / `Gem Loot Rules` 排除 WDA 命名空间（改匹配规则，不改 0.35/0.20 数值）——这是全局、非按门级，且影响所有维度。
2. 若决定"压低级门稀有度"，可把 `dimdoors:dungeon_pockets` 加入 `AFFIX_CONVERT_RARITIES` / `GEM_DIM_RARITIES`（如 common..rare）——**同样作用于该维度所有门级，不能只压低级门**。
3. 需要按门级差异化时，只能在桥接或 KubeJS 数据包做门级判定，属于新开发，不在本轮只读复核的改动范围。

以上均为可逆方向，本复核不修改任何配置或代码。

## 6. 复现命令

```text
node work/l13/loot-injection-review/audit-loot-injection.cjs --write
MOZU_MC_JAR=<Minecraft 1.20.1 客户端 jar> node --test work/l13/loot-injection-review/audit-loot-injection.test.cjs
```

缺 `MOZU_APO_JAR`/`MOZU_MC_JAR` 时相关项跳过，不能据此宣称通过。
