# B4 神化宝石来源、品质与收益审计

2026-12-19 · 基线 `524dcb9`（`main`）。静态审计，只读锁定 Apotheosis 7.4.8 JAR（`data/apotheosis/gems|rarities|recipes`）与已提交证据 [loot-injection-review](../loot-injection-review/REPORT.md)、[apo-tower-review](../apo-tower-review/REPORT.md)。不启动游戏、不改实例。装备附魔、词缀与灾厄堡垒估价由 Codex 负责，本审计只谈宝石。

**一句话结论**：口袋维度（`dimdoors:dungeon_pockets`）的宝石池只有 **13 颗核心宝石**（维度为空、权重 10、品质 0、无稀有度钳制、无阶段限制）。稀有度零运气分布为 **普通 40% / 不凡 32% / 稀有 15% / 史诗 9% / 神话 4% / 远古 0%**——远古权重为 0，只能靠切割升级获得，不是掉落。宝石有三个来源（WDA 全局额外宝石、神化塔原箱随机宝石、展示框四框），原箱与全局额外宝石可同时出现。按品质分档的独立估价提案以 `gem_dust`（面值 2）为锚，拆解产尘为下限。

## 一、宝石候选与口袋池

`data/apotheosis/gems/*.json` 共 **21 颗**：13 颗核心（`core/`，维度为空 = 全维度可用）+ 8 颗维度专属。

| 分组 | 数量 | 维度 | 权重 | 品质 | 备注 |
| --- | ---: | --- | ---: | ---: | --- |
| 核心（口袋可用） | 13 | `[]` | 10 | 0 | 无 min/max 稀有度，全档位可掉落 |
| 主世界 | 2 | `overworld` | 5 | 1.5 | `min_rarity=rare` |
| 末地 | 2 | `the_end` | 5 | 1.5 | `min_rarity=epic` |
| 下界 | 2 | `the_nether` | 5 | 1.5 | `min_rarity=rare`；`inferno` 需神化附魔模块 |
| 暮色森林 | 2 | `twilightforest:twilight_forest` | 5 | 1.5 | `min_rarity=rare`；需 `twilightforest` 模组加载 |

13 颗核心宝石：ballast、brawlers、breach、combatant(unique)、guardian、lightning、lunar、samurai(unique)、slipstream(unique)、solar、splendor、tyrannical(unique)、warlord。加成类型只有四类：`attribute`（属性）、`damage_reduction`（减伤）、`durability`（耐久）、`mob_effect`（怪物效果）；加成数值跨度从 0.01（小幅属性）到 14（brawlers）。`unique` 表示同件装备只能镶一颗。

维度专属宝石**不到达口袋**（维度列表不含口袋）。8 颗中有 3 颗带载入条件（`inferno` 附魔模块、`forest`/`queen` 暮色森林），3 颗带 `min_rarity` 下限。这些是“阶段限制”的体现，但与口袋无关。

## 二、品质权重、运气与阶段限制

六档稀有度定义在 `data/apotheosis/rarities/*.json`（与 [apo-tower-review](../apo-tower-review/REPORT.md) 已提交证据一致）：

| 稀有度 | ordinal | 权重 | 品质 | 零运气占比 |
| --- | ---: | ---: | ---: | ---: |
| 普通 common | 0 | 400 | 0 | 40% |
| 不凡 uncommon | 1 | 320 | 5 | 32% |
| 稀有 rare | 2 | 150 | 10 | 15% |
| 史诗 epic | 3 | 90 | 15 | 9% |
| 神话 mythic | 4 | 40 | 20 | 4% |
| 远古 ancient | 5 | 0 | 0 | 0% |

- **运气对宝石“品种”选择无效**：核心宝石 `quality=0`，有效权重 = `weight + luck × quality = 10`，不随运气变化。
- **运气对宝石“稀有度”有效**：稀有度自身带 `quality`（5/10/15/20），有效稀有度权重 = `weight + luck × quality`，高运气向高稀有度倾斜。展示框硬编码 `luck=0`；WDA 全局额外宝石用玩家上下文运气。
- **阶段限制**：21 颗宝石均无 `stages`（GameStagesCompat）字段；口袋的 `Gem Dimensional Rarities` 钳制为 `null`（四条配置均未列出口袋，无额外维度钳制，仍走 `Gem.clamp`）。所以口袋内宝石全档位（普通～神话）可掉落，**远古权重 0 不是掉落、只能靠切割升级**。

## 三、三个来源与叠加关系

| 来源 | 请求概率 | 实际生成 | 最终入箱 |
| --- | --- | --- | --- |
| WDA 全局额外宝石（`gems` 修饰器） | WDA 根表 0.20；原版 chests 0.25 | 命中后按玩家运气、维度、阶段选候选，经 `Gem.clamp`；口袋候选 = 13 | 追加到开箱清单，受容器空位限制，满箱掉落容器旁 |
| 神化塔原箱随机宝石（`apotheosis:chests/tome_tower`） | 原表条目 weight 80、quality 5 | `GemLootPoolEntry` 先 `findPlayer`，找不到玩家直接返回空栈；再按运气、维度、阶段与稀有度限制 | 同左 |
| 展示框（`ItemFrameGemsProcessor`，四塔各四框） | 四框独立各调一次 | `GemRegistry.createRandomGemStack`，运气 0 + `IDimensional.matches` 维度条件；无候选返回空栈 | 写入框内物品 |

**叠加关系**：原表随机宝石与全局额外宝石可以同时出现（同一箱两者各自独立结算）；展示框独立于原箱，四次调用互相独立，不能预测开箱结果。请求概率（阈值）不等于实际生成（候选+运气+阶段+钳制），也不等于最终入箱（受空位与“已取不补”限制）。

## 四、升级、拆解、镶嵌成本

- **拆解（拆尘）**：`salvaging_table` 拆宝石 → `gem_dust`，按稀有度：普通 1–2、不凡 1–3、稀有 2–4、史诗 2–5、神话 3–6、远古 4–10。
- **升级（切割）**：`gem_cutting_table` 的稀有度升级 = 2 颗同品种同稀有度宝石 + `1 + 2×ordinal` 颗 `gem_dust` + 3 份同稀有度材料 → 1 颗高一档宝石（纯度保留）。粉尘成本（`GemCuttingMenu.getDustCost`，javap 核对）：普通 1、不凡 3、稀有 5、史诗 7、神话 9。
- **镶嵌**：`gem_fused_slate`（8 深板岩 + 1 尘 → 8 石板）、`sigil_of_socketing`（龙息 + 8 尘 + 3 石板 + 1 紫水晶碎片 → 3 枚）、`add_sockets`（镶嵌符石开孔，上限 3 孔）。

## 五、按品质分档的独立估价（提案，非原件事实）

锚点：`apotheosis:gem_dust` 面值 2（[values.json](../loot-valuation/values.json) 已收录）、`apotheosis:gem_fused_slate` 面值 5。下限 = 拆解产尘量；提案档位与 values.json 锚点（4 基础金属 / 6–8 中级 / 10–16 高级 / 20–60 后期）一致。

| 稀有度 | 掉落权重 | 拆解产尘 | 拆解下限（分） | 提案估值（分） | 说明 |
| --- | ---: | ---: | ---: | ---: | --- |
| 普通 | 400 | 1–2 | 2–4 | 4 | 基础档 |
| 不凡 | 320 | 1–3 | 2–6 | 6 | 中级 |
| 稀有 | 150 | 2–4 | 4–8 | 10 | 高级 |
| 史诗 | 90 | 2–5 | 4–10 | 16 | 成长档 |
| 神话 | 40 | 3–6 | 6–12 | 24 | 后期关键 |
| 远古 | 0 | 4–10 | 8–20 | 40 | 越级风险（`restricted`），仅升级可得 |

零运气下单颗宝石的**拆解下限期望** ≈ 4.37 分（0.4×3 + 0.32×4 + 0.15×6 + 0.09×7 + 0.04×9）；按提案档位的**期望** ≈ 7.42 分。这两项只作量级参考，不叠加到装备/词缀/空孔价值上。

## 防重复计价

- 宝石估价**独立于**装备基础价值、词缀（affix）和空孔（socket）：空孔是装备的词缀属性，不计入宝石价值；拆解产尘是宝石的独立下限，不重复加在装备上。
- 宝石的“使用价值”（镶入后的属性加成，如 guardian 远古 +8 护甲）与“拆解价值”（产尘）是两条路径，本审计只用拆解下限 + 升级成本递推作估值，**不把属性加成再折算成分数**（缺属性价值模型，见下）。
- 三个来源的宝石各自独立结算，不把“原箱 + 全局 + 展示框”简单相加为保底；实际获得受请求命中、候选、运气、空位与已取不补共同决定。

## 待实测 / 未验证

1. 请求命中后是否被阶段/维度二次否决：口袋候选静态为 13，但运行期注册表、数据包与阶段可能改变候选，需实机样本。
2. 展示框与 tome_tower 原箱的宝石是否同时出现、各自稀有度分布。
3. 满箱时额外宝石的落地与拾取行为。
4. 切割升级后纯度是否保留、升级后属性面板的实际数值。
5. **属性价值模型缺失**：宝石镶入后的属性/减伤/耐久加成无法折成分，本审计只用拆解下限与升级成本递推；若要把“使用价值”并入总估值，需先定属性→成长分的映射。
6. 实机开箱抽样未做；编译/静态核对 ≠ 实机通过。

## 复算

仓库根目录，Node 17 环境，`MOZU_APO_JAR` 默认 `C:/mods/Apotheosis-1.20.1-7.4.8.jar`（SHA-256 锁定）：

```text
node work/l13/loot-gem-review/audit.cjs
node --test work/l13/loot-gem-review/audit.test.cjs
```

`audit.cjs` 重建 [results.json](results.json)；测试 9 项：4 项合成单元（升级粉尘公式、稀有度分布、口袋池过滤、估值单调锚定）+ 5 项真实数据回归（21 颗宝石、六档权重、分布与 apo-tower-review 一致、口袋候选 13 与 loot-injection-review 一致、镶嵌配方），缺原件则跳过。
