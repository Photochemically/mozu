# B4 跨阶段材料加工审计

基线 `5400081`，2026-12-18。独立离线审计，只读复用 `loot-valuation`、`external-loot-review`、`loot-budget` 与锁定模组原件。只追查六种建筑与外部箱里**尚未计入预算的物品**能否通过拆解、粉碎、压缩或熔炼获得高价值材料（深红钢、下界合金、钻石、科技关键件）。不重做上轮的城市星尘审计，不修改任何公共脚本、桥接、价格、配方、掉率、根文档或实例。

脚本默认只读，显式 `--write` 才重建本目录 `results.json`。逐条结果见 [results.json](results.json)，回归见 [audit.test.cjs](audit.test.cjs)。

## 一句话结论

**未发现高风险材料加工旁路。** 六建筑与外部箱的去重物品共 239 种，唯一未计价项是 `silentgear:arrow`（箭，低价）；没有任何“未计价”或“未入预算（other 类）”物品能经活跃配方一步或两步产出深红钢、下界合金、钻石或科技关键件。唯一“other → 高价值”路线是 `magma_cream` 参与深红钢合金熔炼，但该配方带 `forge:mod_loaded:silents_mechanisms` 开关且需要额外稀缺投入，当前不生效。高价值材料的拆解路线全部来自已入预算的 `gear`/`apex` 类装备，且上轮 `pricing.cjs` 已用 `economic = max(面值, 拆解值)` 计入大型建筑分配。

## 范围与方法

- 六种建筑：`bandit_towers`、`plague_asylum`、`thornborn_towers`、`merchant_campsite`、`monastery`、`shiraz_palace`（43 个布局 + 强盗塔 10 个条件修复对照，去重后取表集合）。
- 外部箱：原版普通地牢、废弃矿井、沙漠神殿、要塞图书馆、下界要塞、堡垒宝藏、末地城，加失落城市两张基础表，共 9 张顶层表。
- 加工图来自锁定原件：Silent Gear 拆解（`silentgear:salvaging`）、全命名空间熔炼/高炉（含 silentgear 的粉还原）、Create 粉碎/研磨/压制/压实、沉浸工程粉碎机/电弧炉，另收 Silent Gear 合金熔炼与锤制（`damage_item`）以覆盖深红钢的粉↔锭可逆对。配方投入的 `tag` 用自建标签解析展开；`forge:mod_loaded` 等条件记录为开关。
- 价格字典合并 158 项基础（`values.json`）+ 99 项第二阶段补充 + 22 项补充估价 + 13 项宫殿估价，共 292 个去重已计价 ID；`silentgear:arrow` 保留 `null` 不计价。
- “最多追两步”：从实际出现的输入 ID 出发，一步直达目标记一条，一步中间产物再一步到目标记两条。区分真实新增供给（单投入、确定性）、可逆储存（块↔粒、粉↔锭）与需要额外稀缺投入的加工（多投入）。

## 高价值材料路线（按影响排序）

到达目标的路线共 28 条，其中 27 条**一步直达**，另有 1 条两步链（深红铁→锤成粉→合金熔炼成深红钢，带 `silents_mechanisms` 开关，当前关闭）。来源与分类如下。

| 目标 | 来源物品 | 分类 | 路线 | 是否活跃 |
| --- | --- | --- | --- | --- |
| 钻石 | 钻石胸甲/护腿/靴/头盔/马铠/剑/镐/斧/锄/铲 + 下界合金胸甲/头盔/靴/剑（14 种） | gear/apex | Silent Gear 拆解 | 活跃 |
| 下界合金锭 | 下界合金靴/胸甲/头盔/剑 | apex | Silent Gear 拆解 | 活跃 |
| 下界合金碎片 | 远古残骸 | apex | 原版熔炼/高炉 | 活跃 |
| 深红钢锭 | 深红钢粉 | growth（`convertibleSources`） | silentgear 熔炼/高炉 | 活跃 |
| 深红钢锭 | 岩浆膏（+ 深红铁×3 + 烈焰杆） | other | 合金熔炼 | **关闭**（需 `silents_mechanisms`，且为稀缺投入） |

关键结论：

1. **深红钢**。`silentgear:crimson_steel_dust → 熔炼/高炉 → crimson_steel_ingot` 是唯一的活跃深红钢加工路线，且已由 `budget.cjs` 的 `convertibleSources` 把粉归入成长组、按锭计一次，不构成旁路。把深红铁、岩浆膏和烈焰杆炼成深红钢的合金熔炼配方带 `mod_loaded:silents_mechanisms` 开关——该模组不在锁定清单里，当前关闭，且需要 3 份深红铁 + 1 岩浆膏 + 1 烈焰杆的额外投入，属“需要额外稀缺投入的加工”，不是单件新增供给。
2. **下界合金**。活跃路线只有远古残骸熔炼/高炉成碎片（堡垒宝藏直接来源，已计价 10/锭 40）。下界合金装备拆解回锭和钻石来自 `apex` 类，已入预算。机械巢的下界合金锄不在六建筑范围，未计入。
3. **钻石**。14 种钻石/下界合金装备的拆解是钻石的最大“隐藏供给”，但它们全部属于已入预算的 `gear`/`apex` 类；大型建筑分配用 `economic = max(面值, 拆解值)` 已计入。基线的整栋预算（`budget.cjs`）按面值计，未叠加拆解值——这是两套模型的口径差异，不是新增旁路，见下方“影响与建议”。
4. **科技关键件**。`create:electron_tube`、`immersiveengineering:component_steel`、`create:sturdy_sheet`、`immersiveengineering:component_iron` 等均为成品，六建筑与外部箱内**没有任何物品**经活跃配方到达它们；它们不直接出现在受管箱表，也不存在“箱内原料 → 科技关键件”的活跃两步链。唯一相关提示是“other 类马铠/锁链甲 → 熔炼/拆解 → 铁/金”可间接喂给科技产线，但产物是 `bulk` 金属，非高价值件。

## 六类检查覆盖

- **缺配方**：六建筑与外部箱共 9 张外部表 + 全部六建筑箱表全部解析成功，`missingTables` 为空。`silentgear:arrow` 的拆解是动态配方（`silentgear:salvaging/gear`，产物取决于物品 NBT 部件），无静态产物，保留“缺有效部件证据”结论。
- **空标签**：15 个标签展开为空（apotheosis 3、create 6、curios 1、dimdoors 3、silentgear 2），均为模组内部/未加载联动标签，不进入六建筑与外部箱的抽取路径；另有 1 处异常引用 `apotheosis:spearfishing_drops -> #fishes`（少命名空间前缀），仅记录，不影响结论。
- **循环转换**：20 对，其中 18 对是粉↔锭（锤制 + 熔炼/高炉）的可逆对，属可逆储存；2 条（同一对的正反方向）是 Create 粉碎 `granite ↔ red_sand`（`create:granite` 与 `create:granite_from_flint`，后者还要消耗燧石），均为低价建材，无收益风险。
- **重复计价**：81 项“装备 + 拆解产物同现且均计价”。最重要的是下界合金/钻石装备与其拆解出的钻石/下界合金锭、深红钢粉与深红钢锭（堡垒宝藏同箱出两者）、远古残骸与碎片。这是预算建模要处理的“原物品与拆解产物只计一次”清单，不是新供给；概率副产物（如钻石马铠粉碎 0.1 出 3 钻石、镶金黑石粉碎概率副产物）已排除在确定重复之外。
- **概率副产物**：Create 粉碎带 `chance < 1` 的副产物（镶金黑石经验粒/黑石、马铠的皮革/线/金粒等）单独保留 `chance`，不计入确定供给，也不计入重复计价。
- **未计价输入**：`unpricedInputs` 为空——没有任何未计价物品经加工产出已计价或高价值材料。唯一未计价 `silentgear:arrow` 的拆解产物依赖动态部件，无法静态定价。

## 影响与建议（交由 Codex 复核）

1. **口径一致性**：基线的整栋预算（`loot-budget/budget.cjs`，`results.json`）按面值对 `gear`/`apex` 装备计价，未叠加拆解值；大型建筑分配（`large/allocate.cjs`）用 `economic = max(面值, 拆解值)` 已叠加。两者对同一批钻石/下界合金装备的“潜在钻石”读数不同。若上线整栋预算，应明确是否把拆解上界并入受管分，避免两套模型对同一物品给出不同额度。
2. **深红钢粉↔锭可逆**：堡垒宝藏同时直出粉与锭，粉可熔炼回锭（1:1）。当前 `convertibleSources` 把粉归成长组按锭计一次，正确；但若未来把粉单独计大宗，会与锭重复计价，需保留这一处“只计一次”的约束。
3. **可拆解的 other 类装备**：铁/金/钻石马铠、锁链甲、钟、指南针、弓弩等“other 或已定价”物品能拆解/熔炼回铁、金、红石、线等 `bulk` 材料。上轮 `pricing.cjs` 的 `recovered` 已收录这些拆解配方，大型分配把可拆解 other 项重新归入 `bulk`；基线预算未做这一步。这些不是高价值材料，但会放大整栋的基础金属供给，应按建筑实际可开箱数与搜刮成本决定是否计入。
4. **无高价值旁路**：除上述已被既有模型覆盖的路线外，没有发现“低价或未计价物品 → 深红钢/下界合金/钻石/科技关键件”的活跃旁路。若后续新增建筑或开启 `silents_mechanisms`，需重新核查深红钢合金熔炼这条开关路线。

## 复算

按 [依赖说明](../../../DEPENDENCIES.md) 准备锁定原件、`MOZU_MODS`、`MOZU_MC_JAR`（指向原版 `client.jar`）与 JDK 17。从仓库根目录运行：

```powershell
node work/l13/material-bypass-review/audit.cjs            # 只读核对 results.json
node work/l13/material-bypass-review/audit.cjs --write    # 重建 results.json
node --test work/l13/material-bypass-review/audit.test.cjs # 13 项回归
```

默认只读；`--write` 只写本目录 `results.json`，不触碰任何公共脚本、桥接、价格、配方、掉率、根文档或实例。未启动游戏，未提交模组原件、缓存、日志或存档。
