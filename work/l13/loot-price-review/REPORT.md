# B4 未定价物品 · 用途核查与候选单价

2026-12-18，基线 `37865dc`。只读复用 [外部箱表结果](../external-loot-review/results.json) 与 [整栋估值结果](../loot-valuation/building/results.json)，自动提取 23 项未定价物品，对照本机锁定原件与实际配方给出候选单价。未修改既有 158+99 项单价、掉率、运行配置或实例；不开游戏、不跑安装器。

**一句话结论**：23 项全部有配方或用途依据，均给出候选单价（无 null、无零价伪装）。下界合金链按“非再生瓶颈 = 4×碎片(10) = 锭(40)”闭环定价；三张锻造模板区分“首次取得门槛”与“7 钻石复制成本”；6 种特殊箭均可正常获得与使用（神化 5 种受村庄模块开关约束），值低。

## 一、提取结果（23 项，来源/期望件数/概率）

从 `external-loot-review/results.json` 与 `loot-valuation/building/results.json` 按准确 ID 去重提取，逐项保留来源表、期望件数与至少一次概率（未猜数，缺失即回查原表）。

| 物品 ID | 来源表 | 期望件数 | 至少一次 |
| --- | --- | ---: | ---: |
| minecraft:gilded_blackstone | 堡垒宝藏 | 3.889 | 33.7% |
| minecraft:magma_cream | 堡垒宝藏 | 2.139 | 33.7% |
| minecraft:crying_obsidian | 堡垒宝藏 | 1.556 | 33.7% |
| minecraft:iron_block | 堡垒宝藏 | 1.361 | 33.7% |
| minecraft:netherite_upgrade_smithing_template | 堡垒宝藏 | 1.000 | 100% |
| minecraft:ancient_debris | 堡垒宝藏 | 0.540 | 36.4% |
| minecraft:netherite_ingot | 堡垒宝藏 | 0.450 | 38.6% |
| minecraft:netherite_scrap | 堡垒宝藏 | 0.240 | 22.1% |
| silentgear:crimson_steel_dust | 堡垒宝藏 | 0.214 | 14.3% |
| minecraft:snout_armor_trim_smithing_template | 堡垒宝藏 | 0.083 | 8.3% |
| minecraft:torch | 废弃矿井 | 7.650 | 65.7% |
| minecraft:rail | 废弃矿井 | 7.200 | 78.4% |
| minecraft:glow_berries | 废弃矿井 | 2.066 | 38.7% |
| minecraft:powered_rail | 废弃矿井 | 0.750 | 27.1% |
| minecraft:detector_rail | 废弃矿井 | 0.750 | 27.1% |
| minecraft:activator_rail | 废弃矿井 | 0.750 | 27.1% |
| minecraft:eye_armor_trim_smithing_template | 要塞图书馆 | 1.000 | 100% |
| silentgear:arrow | WDA `minecraft:arrows` 标签 | 随布局 | 随布局 |
| apotheosis:obsidian_arrow | WDA `minecraft:arrows` 标签 | 随布局 | 随布局 |
| apotheosis:broadhead_arrow | WDA `minecraft:arrows` 标签 | 随布局 | 随布局 |
| apotheosis:explosive_arrow | WDA `minecraft:arrows` 标签 | 随布局 | 随布局 |
| apotheosis:iron_mining_arrow | WDA `minecraft:arrows` 标签 | 随布局 | 随布局 |
| apotheosis:diamond_mining_arrow | WDA `minecraft:arrows` 标签 | 随布局 | 随布局 |

6 种特殊箭来自 `supplement.json` 的 `pending`，经 WDA 修道院/收容所箱表的 `minecraft:arrows` 标签展开进入估算，期望/概率随布局变化，无单一数值。

## 二、候选单价

机器可读结果见 [prices.json](prices.json)，schema 为 `{"schema":1,"items":{ID:{value,reason,sources}}}`。可信度分档：高=配方/换算直接核定；中=用途明确但数值为判断；低=装饰/可再生普通项。

| 物品 ID | 候选单价 | 可信度 | 依据要点 |
| --- | ---: | --- | --- |
| minecraft:netherite_ingot | 40 | 高 | 终局装备材料；4 碎片+4 金锭，非再生瓶颈 4×10 |
| minecraft:netherite_scrap | 10 | 高 | 4 碎片+4 金锭=1 锭，碎片=锭的 1/4 |
| minecraft:ancient_debris | 10 | 高 | 熔炼 1:1 成碎片 |
| minecraft:netherite_upgrade_smithing_template | 16 | 中 | 升级门槛；复制=7 钻石+下界岩，首个价值高于复制成本 |
| minecraft:iron_block | 36 | 高 | 9 铁锭换算（同金块 54=9×6 口径） |
| silentgear:crimson_steel_dust | 20 | 高 | 深红钢粉与锭 1:1 互转，锭已定价 20 |
| minecraft:snout_armor_trim_smithing_template | 8 | 高 | 外观模板，复制=7 钻石+黑石，同海岸/沙丘/恼鬼档 |
| minecraft:eye_armor_trim_smithing_template | 8 | 高 | 外观模板，复制=7 钻石+末地石，同档 |
| minecraft:magma_cream | 4 | 高 | 火焰抗性原料，1 烈焰粉(4)+1 黏液球(2) |
| minecraft:crying_obsidian | 4 | 中 | 重生锚原料，不可合成 |
| minecraft:powered_rail | 6 | 高 | 6 金锭+红石+木棍→6 |
| minecraft:detector_rail | 5 | 高 | 6 铁锭+石压力板+红石→6 |
| minecraft:activator_rail | 5 | 高 | 6 铁锭+2 木棍+红石火把→6 |
| apotheosis:explosive_arrow | 4 | 高 | 火焰弹+火药+箭→1，单支成本较高 |
| apotheosis:diamond_mining_arrow | 2 | 高 | 钻石镐+木棍+羽毛→24 |
| minecraft:gilded_blackstone | 1 | 低 | 堡垒专属装饰，无配方，偶掉金粒 |
| minecraft:rail | 1 | 高 | 6 铁锭+木棍→16 |
| minecraft:torch | 0.5 | 低 | 1 煤+木棍→4，可再生 |
| minecraft:glow_berries | 0.5 | 低 | 食物兼光源，洞穴藤蔓可再生 |
| silentgear:arrow | 1 | 高 | 齿轮制造（箭头+杆+羽），基础弹药 |
| apotheosis:obsidian_arrow | 1 | 高 | 黑曜石+木棍+羽毛→6，破甲 |
| apotheosis:broadhead_arrow | 1 | 高 | 铁锭+木棍+羽毛→6，高伤害 |
| apotheosis:iron_mining_arrow | 1 | 高 | 铁镐+木棍+羽毛→12，远程采矿 |

## 三、重点结论

### 1. 模板“复制成本”与“首次取得”的区别

三张锻造模板的复制配方已逐一核对（均 `1 模板 + 7 钻石 + 1 材料 → 2 模板`）：

- `netherite_upgrade_smithing_template`（材料=下界岩）是**功能性门槛**，不可从零合成，首个只能从堡垒宝藏取得，之后才能花 7 钻石复制。候选 16 反映“开启下界合金链”的成长贡献，**高于**外观模板、**低于**其 7 钻石复制成本（因为只需一个）。是否受限待正式定案。
- `snout_armor_trim_smithing_template`（材料=黑石）、`eye_armor_trim_smithing_template`（材料=末地石）是**纯外观**，候选 8 与 `supplement.json` 已收的海岸/沙丘/恼鬼模板同档。它们的 7 钻石复制成本远高于 8 的外观价值，但掉落价值按“只需一个即可复制”的口径只取外观档。

### 2. 合金原料的加工关系

- **下界合金链**：`古代残骸 →（熔炼 1:1）→ 碎片`；`4 碎片 + 4 金锭 → 1 锭`。金锭可再生，不构成瓶颈，因此锭的非再生瓶颈 = 4 × 碎片(10) = 40，残骸与碎片同价 10。三者闭环自洽。
- **深红钢链**：`深红钢粉 ↔ 深红钢锭` 经锤击/回熔 1:1 互转（`silentgear:recipes/crimson_steel_dust.json` 为 `damage_item` 锤击，另有熔炼/爆破回炉），锭已定价 20，粉同档 20。
- **铁块**：`铁块 = 9 铁锭`，按 9×4=36，与 `supplement.json` 的 `gold_block=9×6=54`、`coal_block=9×2=18` 同口径（`iron_block` 是三者中唯一未进 conversions 的，本批补齐）。

### 3. 特殊箭能否正常获得和使用

6 种箭**均可正常获得与使用**：

- `silentgear:arrow`：`silentgear:gear_crafting`（箭头 + 杆部件 + 羽部件）合成，为基础弹药。
- 5 种神化箭：`apotheosis:fletching` 配方，均带 `apotheosis:module "village"` 条件（村庄模块启用才可制）。黑曜石箭（破甲）、阔头箭（高伤害）各 6 支/次；爆炸箭 1 支/次（火焰弹+火药+箭）；铁镐/钻石镐挖掘箭各 12/24 支/次（远程采矿）。

不确定项：5 种神化箭的可制造性取决于运行时村庄模块是否启用；但作为 `minecraft:arrows` 标签成员，无论模块开关都会参与 Forge 标签展开，从而进入 WDA 表估算。这与 [整栋报告](../loot-valuation/building/REPORT.md) “不断言哪种已在运行时生效”一致。

## 四、不确定项与仍未定价说明

- **本批 23 项全部给出候选单价，无 null、无零价伪装**（最低 0.5）。所有值均为候选，尚未写入正式 `values.json` / `supplement.json`，合并由 Codex 统一处理。
- **低可信度项**：`gilded_blackstone`（装饰，仅按偶掉金粒给 1）、`torch`/`glow_berries`（可再生普通项，0.5）。若后续统一“装饰=0”口径，`gilded_blackstone` 可能下调到 0，但本批按“不把无依据当零价”保留 1 并标注低可信度。
- **中可信度项**：`netherite_upgrade_smithing_template`（16）与 `crying_obsidian`（4）为判断值。前者“首次取得 vs 复制成本”的正式定价建议在下界合金链正式受限名单定案时一并复核；后者按重生锚原料定位，无独立合成配方。
- **正式受限判定未做**：本批只给成长贡献候选值，不把任何物品直接标成正式受限材料（`prices.json` 无 `restricted` 字段）。下界合金锭/升级模板、深红钢粉是否进入 III+/金门门槛，等固定门实机结论与 Codex 预算定案后统一决定。

## 五、复算与测试

依赖本机锁定原件（`MOZU_MODS`/`MOZU_MC_JAR`，见 [DEPENDENCIES.md](../../../DEPENDENCIES.md)）。脚本只用 Node 内置模块，只读两份已提交结果与锁定 JAR。

```text
node work/l13/loot-price-review/prices.cjs
node --test work/l13/loot-price-review/prices.test.cjs
```

8 项测试通过、0 失败 0 跳过，覆盖：提取 23 项（堡垒 10 + 矿井 6 + 图书馆 1 + 地牢 6 箭）且无重复 ID；来源/期望/概率保留（抽样核对下界合金锭 0.45/38.6%、火把 7.65/65.7%）；无与既有 158+99 项价格冲突；value 为有限非负数或 null 且每条有 reason/sources；无零价伪装；`generate()` 与 `prices.json` 逐字段一致；下界合金链与深红钢粉加工关系一致。
