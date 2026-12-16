# Silent Gear 3.6.7 战利品来源审查

只读核对锁定原件，不修改玩法。审查对象：Silent Gear 3.6.7 的 8 张注入表、32 张随机装备表与 2 个全局战利品修改器；交叉核对 WDA 2.1.58 与本仓库地牢目录（基线 `31df9cc`）。证据与脚本见同目录 `audit-silent-gear.cjs` / `silent-gear-review.json`，反例测试见 `audit-silent-gear.test.cjs`（8 项全通过）。

## 一、机制：注入发生在表装载时，按原版表名键控，无条件

Silent Gear 用 Forge 的 `LootTableLoadEvent` 注入，而不是 `global_loot_modifiers`：

- `SgLoot$Injector` 标 `@Mod.EventBusSubscriber` + `@SubscribeEvent`，`onLootTableLoad` 常驻注册。
- 事件发生时读 `event.getName()`，在 `SgLoot$Injector$Tables.MAP` 里查命中，命中则向原版表追加一个名为 `silentgear_injected` 的池，池内是一个 `LootTableReference`（`silentgear:inject/minecraft/...`），而非内联物品。
- 触发点是 Forge 反序列化链：`LootDataType` 的装载器 → `ForgeHooks.loadLootTable` → `ForgeEventFactory.loadLootTable` → `new LootTableLoadEvent` → `MinecraftForge.EVENT_BUS.post`。因此注入发生在**资源重载（表装载）时**，对**每一张被装载的表**生效，与维度、物理位置、引用方式无关。
- `onLootTableLoad` 的字节码不含任何配置开关（无 `Config`/`spec`/`isLoaded` 引用），`Config$Common` 也没有战利品注入选项。**3.6.7 下注入无条件开启，不可通过配置关闭。**

## 二、资源存在 / 实际注册 / 触发条件 / 最终产物

| 项 | 资源存在 | 实际注册 | 触发条件 | 最终产物 |
| --- | --- | --- | --- | --- |
| 8 张注入表（5 箱 + 3 实体） | 是 | `@EventBusSubscriber` 常驻 | 8 张原版表被装载（`bastion_bridge/other/treasure`、`nether_bridge`、`ruined_portal`、`cave_spider`、`spider`、`zombie_villager`） | `silentgear:` 材料：`crimson_iron_ingot`、`blaze_gold_nugget/ingot`、`crimson_steel_ingot`、`crimson_steel_dust`、`netherwood_sapling`、`nether_banana`、`golden_nether_banana`；实体表 `fine_silk`（蜘蛛/洞穴蜘蛛）、`leather_scrap`（僵尸村民） |
| 32 张随机装备表（`random_gear/*`） | 是 | 仅数据（`minecraft:gift` 类型，用 `silentgear:select_tier` 出 1–3 级装备） | 仅权限命令 `/sgear_random_gear`（`RandomGearCommand`，字节码注册名 `sgear_random_gear`） | 随机 Silent Gear 装备；**不进入任何宝箱/怪物掉落** |
| 2 个修改器 `bonus_drops_trait`、`magmatic_smelting` | 是 | `global_loot_modifiers.json`（`replace:false` 追加） | trait 门控：`magmatic_smelting` 需 `has_trait(magmatic)` | 用带词条武器击杀时的熔炼/加成掉落，与地牢宝箱注入无关 |

## 三、四个重点问题

### 1. 地牢引用原版子表时是否触发？——触发

注入按**原版表 ResourceLocation** 键控，在表装载时写死。子表引用（`minecraft:loot_table` 条目）在开箱时经 `LootDataManager` 解析到的是**已经被注入的原版表**，所以**只要箱子直接或间接引用这 8 张原版表，注入都会生效**。

实测交叉引用：WDA 的 131 张战利品表里有 17 张以子表引用这 8 张原版表（`nether_bridge`×14、`bastion_other`×2、`bastion_treasure`×1）。其中**在本仓库 29 张 WDA 目录里只有 `plague_asylum`（瘟疫收容所）**：它的 `plague_asylum_potions.json` 药水箱以子表引用 `minecraft:chests/nether_bridge`。其余（`aviary`、`heavenly_challenger`、`heavenly_conqueror`、`heavenly_rider`、`foundry`）不在目录内。WDA 箱位**没有**直接把 `LootTable` 绑定到这 8 张原版表（唯一绑定的原版表是 `minecraft:chests/stronghold_library`，不在注入清单）。

### 2. 主世界和下界哪些来源受影响？

- **下界宝箱**：堡垒遗迹三种箱、下界要塞箱、下界废弃传送门箱（共 5 张箱表）。
- **主世界宝箱**：主世界废弃传送门箱（`ruined_portal`）。
- **任意维度的实体掉落**：蜘蛛 / 洞穴蜘蛛 / 僵尸村民被玩家击杀时（`fine_silk`、`leather_scrap`，含时运概率）。这与刷怪笼、自然生成、结构内置、WDA 补刷来源无关，只按实体类型生效。
- **不受影响**：普通地牢（`simple_dungeon`）、矿井、沙漠/丛林神庙、要塞（`stronghold_library`）等不在注入清单的原版表。
- **WDA 口袋内受影响**：仅瘟疫收容所药水箱（经 `nether_bridge` 子表）。

### 3. 与神化（Apotheosis）转换能否叠加？——机制独立，产物不互改

两条机制走不同挂点：Silent Gear 在 `LootTableLoadEvent`（装载时、按表名、追加子表引用池），神化在 `ForgeHooks.modifyLoot`（开箱时、全局修改器、按维度/词缀规则）。因此同一口箱可**同时**得到两者各自追加的物品。

但**注入产物全是材料（锭/粒/粉/丝/皮/树苗/香蕉），不是装备**，神化的词缀转换（`AffixConvertLootModifier` 只认装备类别 `LootCategory`）不会认领它们；神化也不会把 Silent Gear 材料转成词缀装备。随机装备表生成的 Silent Gear 装备**不进入宝箱**（仅命令），因此地牢掉落中不存在“Silent Gear 装备被神化词缀转换”的叠加路径。**待实测**：若未来把 `random_gear` 接入掉落，需单独确认神化对 `silentgear:*` 装备类别的识别。

### 4. 低级门是否可能越级？——存在结构性可能，待实测掉率

`plague_asylum` 在目录里 `tiers:[1,2,3,4,5]` 全等级开放（tier 1 权重 1352，非零），其药水箱引用 `nether_bridge`，而 `nether_bridge` 被注入 `crimson_steel_ingot`、`blaze_gold_ingot` 等**下界级材料**。因此 I/II 级瘟疫收容所门存在产出下界级 Silent Gear 材料的路径，与“低级池不得产中期材料”的既定边界冲突。

- 影响被削弱：药水箱只是该结构 6 类箱之一；`nether_bridge` 子表每池有空权重 20/100，`crimson_steel_ingot` 自身权重为 1。**实际掉率与首开是否命中待实测**，不能据此认定低级门稳定越级。
- 该结构自身的 `plague_asylum_normal` 已含下界合金锭/钻石/附魔钻石装备，属于 WDA 原件既有内容，非 Silent Gear 引入；Silent Gear 注入是**在药水箱上额外叠加**一层下界材料。

## 四、剩余疑点（待实测）

1. 注入按表装载键控、维度无关的结论来自字节码与 Forge 事件链静态核对；**未在实机开箱验证** `LootTableReference` 池在 WDA 口袋维度实际展开（尤其是 `minecraft:gift`/子表在 pocket 维度的解析）。
2. 瘟疫收容所 I/II 级门的实际 `crimson_steel_ingot` 掉率与首开命中未测。
3. 神化侧对 `silentgear:*` 装备类别的识别（`LootCategory`/`Equipment Type Overrides`）未在本轮直接核对，仅据材料非装备推定不叠加；若 `random_gear` 将来入掉落需另查。
4. `bonus_drops_trait.json` 的 `"function":"silentgear:magmatic_smelting"` 字段与 `BonusDropsTraitLootModifier` 构造（仅收 `conditions`）不一致，疑为上游数据冗余，未影响注入结论，未深究。
