# B4 神化词缀装备拆解与回收估值

2026-12-19 · 基线 `924fd58`（`main`）。静态审计，只读锁定 Apotheosis 7.4.8 JAR（`data/apotheosis/recipes/salvaging|reforging|rarities`）与已提交证据 [loot-gear-review](../loot-gear-review/REPORT.md)、[loot-gem-review](../loot-gem-review/REPORT.md)、[loot-budget/quality](../loot-budget/quality/REPORT.md)。不启动游戏、不改实例。装备附魔/词缀使用价值与宝石估价由 Codex 负责，本审计只谈**拆解回收**。

**一句话结论**：神化词缀装备拆解只按**词缀稀有度**产出对应稀有度材料（1～4 件，随耐久折算），**不看**基础物品、镶孔、已镶宝石或附魔；拆解会销毁已镶宝石（先取宝石须用 `sigil_of_withdrawal`）。回收材料可同时供宝石切割升级（3 份/次）与词缀重铸（1～2 份/次）。稀有度材料当前**均未定价**，本审计给出以 `gem_dust`（面值 2）为锚的候选价；`ancient_material` 无拆解配方，保留 null。

## 一、原件事实：拆解配方与匹配

`data/apotheosis/recipes/salvaging/*.json` 共 **15 份**，按输入分三类：

| 类 | 数量 | 输入 | 输出 |
| --- | ---: | --- | --- |
| 宝石尘 | 6 | `type: apotheosis:gem` + 稀有度 | `gem_dust`（普通 1–2 … 远古 4–10） |
| 稀有度材料 | 5 | `type: apotheosis:affix_item` + 稀有度 | `<rarity>_material` 1–4 件 |
| 马铠 | 4 | 铁/金/钻石/皮革马铠 | 皮革 + 对应金属 |

**匹配规则**（`AffixItemIngredient.test`，javap 核对）：输入栈须**同时**满足——① `AffixHelper.getAffixes(stack).size() > 0`（带词缀）；② `getRarity(stack).isBound()`；③ 稀有度 == 配方稀有度。匹配**不检查耐久、镶孔、宝石或附魔**，只认词缀与稀有度。

**关键缺口**：只有 5 份材料配方（普通～神话），**没有 `ancient_material` 拆解配方**。远古词缀装备 `findMatch` 返回空 → 拆解为空；`ancient_material` 虽在 `rarity_materials` 标签里，却无法经拆解获得。

## 二、条件推算：耐久折算、取整与随机区间

`SalvagingMenu.getSalvageCounts`（javap 核对）对**可损坏物品**按剩余耐久缩放产出的**上限**：

```
scaledMax = max(min, (max × remaining) / maxDamage)   // 整数除法（截断）
remaining = maxDamage − damageValue
```

`getSalvageCount` 再在 `[min, scaledMax]` 闭区间均匀取整（`RandomSource.m_216339_(min, scaledMax+1)`）。材料配方 min=1、max=4，于是：

| 情景 | 剩余耐久占比 | 产出区间 | 期望件数 |
| --- | ---: | ---: | ---: |
| 满耐久 | 100% | [1, 4] | 2.5 |
| 四分之三 | 75% | [1, 3] | 2 |
| 半损 | 50% | [1, 2] | 1.5 |
| 四分之一 | 25% | [1, 1] | 1 |
| 近损坏 | ≈0 | [1, 1] | 1 |

宝石与马铠**不可损坏**，`isDamageableItem()` 为假，产出恒为 `[min, max]`，不受耐久影响。耐久折算只对词缀装备（护甲/武器/工具）生效。

## 三、空孔、已镶宝石与附魔不额外返还

拆解只产出配方 `outputs`（材料或尘），**不额外返还**空孔、已镶宝石或附魔；输入被消耗销毁。若想保留已镶宝石，须先用 `sigil_of_withdrawal`（龙息 + 8 尘 + 3 石板 + 末影珍珠 → 4 枚）逐颗取出，再拆解本体。**拆解与先取宝石是两条路径，须分开**：直接拆解 = 只拿材料；先取宝石 = 拿宝石 + 再拆材料。

## 四、代表性装备与拆解回收价

拆解回收价只取决于**词缀稀有度 × 耐久**，与基础物品（铁/钻石/下界合金）无关。代表性装备（复用 loot-gear-review 证据）：

| 建筑 | 代表装备 | 既有估价 |
| --- | --- | ---: |
| 宫殿 | `diamond_chestplate`（elite/normal 附魔甲） | 20 |
| 宫殿 | `netherite_chestplate`（elite/normal） | null（未定价） |
| 强盗塔 | `iron_chestplate`（barrels/normal/rooms 白板） | 8 |
| 强盗塔 | `diamond_chestplate`（treasure） | 20 |
| 收容所 | `iron_chestplate`（cells/normal） | 8 |
| 收容所 | `chainmail_chestplate`（cells） | null（未定价） |

按稀有度 × 耐久的拆解回收价（材料候选价 × 期望件数）：

| 稀有度 | 材料候选价 | 满耐久 | 半损 | 近损坏 |
| --- | ---: | ---: | ---: | ---: |
| 普通 | 2 | 5 | 3 | 2 |
| 不凡 | 3 | 7.5 | 4.5 | 3 |
| 稀有 | 5 | 12.5 | 7.5 | 5 |
| 史诗 | 8 | 20 | 12 | 8 |
| 神话 | 12 | 30 | 18 | 12 |
| 远古 | null | null | null | null |

## 五、回收去向：材料 → 宝石切割升级 / 词缀重铸

回收材料有两个可选工艺去向（不叠加）：

- **宝石切割升级**：2 颗同品种同稀有度宝石 + 粉尘（`1 + 2×ordinal`）+ **3 份同稀有度材料** → 高一档宝石（javap `GemCuttingMenu$RarityUpgrade.matches` 核对）。
- **词缀重铸**（`apotheosis:reforging`）：普通 1 材料/2 级；不凡 2/5；稀有 2 材料 + 2 符文 + 15 级；史诗 2+4+30；神话 2+5+50。

两者均为可选工艺，材料价值**不叠加**到装备使用价值、词缀强化分或宝石价值上。

## 六、既有估价 / 候选价 / 未知

- **既有估价**（values.json）：`apotheosis:gem_dust` = 2、`apotheosis:gem_fused_slate` = 5；六种稀有度材料（`common_material`…`ancient_material`）与 `sigil_of_*` 均 **null（未定价）**。
- **候选价（建议，非事实）**：以 `gem_dust`=2 为锚、按稀有度单调递增——普通 2、不凡 3、稀有 5、史诗 8、神话 12；`ancient_material` 无拆解配方，候选价保留 **null**。
- **未知**：`sigil_of_withdrawal`/`sigil_of_rebirth`/`sigil_of_enhancement`/`sigil_of_socketing` 的符文制作成本未并入（仅作拆解/重铸的前置消耗，本审计不定价）；重铸的“sigil_cost”所指符文类型未展开。

## 设计建议

1. 装备价值取 `max(使用价值, 拆解回收价)`，不把两者相加（与 [material-bypass-review](../material-bypass-review/REPORT.md) 的“面值与拆解取较大值”口径一致）。
2. 远古词缀装备因无材料配方，拆解回收为 0——建议在估价时把远古装备视为“不可拆解”，避免误加回收分。
3. 若要把“拆解回收价”计入装备兜底，普通～神话的满耐久回收价（5/7.5/12.5/20/30）明显低于对应词缀强化分（+2/+5/+10/+18/+30 的使用价值），符合“回收是下限、使用是上限”的预期；不要重复计入。

## 待实测 / 未确认

1. 拆解实际返回数量是否与字节码折算一致（满耐久/半损/近损坏实测）。
2. 已镶宝石是否随拆解销毁（先 `sigil_of_withdrawal` 取出才能保留）。
3. `ancient` 词缀装备无法拆解（无 `ancient_material` 配方）是否属实。
4. 重铸的符文类型与经验等级实际消耗。
5. 空孔数是否影响拆解产出（静态看无影响，需实测确认）。

## 复算

仓库根目录，Node 17 环境，`MOZU_APO_JAR` 默认 `C:/mods/Apotheosis-1.20.1-7.4.8.jar`（SHA-256 锁定，指纹不符即失败）：

```text
node work/l13/loot-salvage-review/audit.cjs --write     # 显式重建本目录 results.json
node work/l13/loot-salvage-review/audit.cjs             # 只读，与已提交结果比对，漂移即失败
node --test work/l13/loot-salvage-review/audit.test.cjs
```

测试 10 项全通过（0 跳过）：匹配失败（无 ancient 配方）、耐久边界、取整、无重复计价、既有估价核对 + 真实数据回归（指纹、15 份配方、宝石尘产量、重铸/切割成本、结果复算）。缺原件或指纹不符会**直接失败**，不跳过。
