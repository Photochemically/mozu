# B4 跨模组战利品价值分析 · 第一阶段离线报告

2026-12-18 · 基线 `7fb6b37`。本批交付离线估值工具、价值分类、首批样本、平衡提案与测试。**未修改任何实际掉率、箱表、已安装配置、Java 运行逻辑、正式开关或生产存档**；未启动游戏、未安装。全部结论为静态验证，实机待验。

## 一、交付物

| 文件 | 作用 |
| --- | --- |
| `loot-table.cjs` | 战利品表概率引擎（纯函数）：期望数量、至少一次概率、循环/缺失/未知告警 |
| `values.json` | 物品价值分类（估值分 + 阶段 + 可再生 + 越级标记），设计提案 |
| `sources.cjs` | 锁定 JAR 定位与样本来源定义 |
| `build-injections.cjs` → `injections.json` | Silent Gear 注入表 + Enigmatic Legacy 注入池的“目标表 → 追加池”清单 |
| `analyze.cjs` → `samples.json` | 首批 19 个样本的单箱估值结果（机器可读） |
| `analyze.test.cjs`、`regression.test.cjs` | 引擎单测 + 真实表回归 |
| `VALUATION.md`、`BALANCE.md`、`REPORT.md` | 评分方法、平衡提案、本报告 |

## 二、计算方法与证据来源

1. **概率引擎**：解析 Minecraft 战利品表 JSON（pools/rolls/entries/functions/conditions）。`expected` 为精确期望数量（期望线性性）；`atLeastOnce` 对直接条目精确、对嵌套 loot_table 条目为一阶近似（对稀有项准确）。支持均匀/二项 rolls、负下限 rolls（EL 注入池“非正不抽”）、`set_count` 数量范围、`random_chance` 池条件、`minecraft:` 前缀可省略（DD 格式）。
2. **基础表**：原版 `client.jar`（SHA `56b71336…`）、WDA `DungeonsArise-1.20.x-2.1.58`、DD `dimdoors-5.4.4`，锁定 JAR 直接读取，校验 SHA-256。
3. **注入建模**：
   - Silent Gear：读 `data/silentgear/loot_tables/inject/minecraft/chests/*.json`（5 表）追加到目标表。
   - Enigmatic Legacy：池内容取自 `enigmatic-loot-review.json` 的 `poolCatalog`，目标表映射按 REPORT 的 `targetTablesByGroup` 与分支整理（见 `build-injections.cjs` 注释）。条目级 `except/only`（earth_heart 排除水系/前哨、forbidden_fruit 仅堡垒）已按目标表过滤。
   - 神化全局修改器（0.35 转换 / 0.30 额外装备 / 0.20 宝石）：**未并入数值求和**——口袋内额外装备候选为空、宝石依赖维度/运气，作为“条件未知”层。
4. **城市补给**：`work/integration/modules/city_supplies.json` 的两张表（`expedition:city_bonus`/`rail_bonus`）。

## 三、已知值回归

引擎已用两份审查报告的手工公式反向校验（`regression.test.cjs`，17 项全过）：

- Silent Gear 下界要塞注入池深红钢 ≥1 次 ≈ **1.41%**（`1 − ((105/106)+(105/106)²)/2`）✓
- EL 强盗塔 1/38 进入神殿 → 不洁圣杯 ≥1 次 ≈ **0.0171%**（`(1 − (230/231+(230/231)²)/2)/38`）✓

与 `silent-gear-review/REPORT.md`、`enigmatic-loot-review/REPORT.md` 数值一致，证明引擎口径正确。

## 四、首批样本关键结论

完整数值见 `samples.json`。要点：

1. **金门奖励房基础表（DD `dungeon_chest`）仅 35.3 分**，低于原版末地城（98.9）与荆棘塔顶层宝藏（212）。金门实际成长奖励依赖桥接 `ProgressionGrants` 与 III+ 材料，DD 基础表本身偏弱，定位需补强。
2. **瘟疫收容所普通箱 192.7 分**，直接含钻石与钻石胸甲（与 silent-gear-review 记录一致），是显著的低级门越级来源。
3. **荆棘塔顶层宝藏经 `simple_dungeon` 引入大地之心 4.5%**、不洁圣杯 0.65%、附魔金苹果 3.1%，是该表越级主因。
4. **强盗塔 1/38 沙漠神殿路径**带入大地之心 0.118%、不洁圣杯 0.017%、徽记 0.29%，概率极低但价值高。
5. **瘟疫药水箱经 `nether_bridge` 引入深红钢 1.41%**，附魔金苹果 0.92%。
6. **原版对照递增合理**：普通地牢 51.4 → 下界要塞 59.5 → 末地城 98.9（末地城星尘 29%、钻石装备各 13%）。
7. **商人营地（友好建筑）普遍低于强盗塔（敌对建筑）**：补给桶 3.9 / 帐篷 46.5 / 地图箱 50.9 vs 强盗塔 63～150，符合“敌对更难应更富”的方向，但地图箱引村庄武器匠铁装仍偏高。

## 五、未知项与边界（静态无法确定）

1. **附魔价值**：`enchant_with_levels`/`enchant_randomly` 物品按基础材质估值（下界），附魔真实价值未知。
2. **NBT 特定物品**：`tacz:ammo`（AmmoId）、自定义药水（CustomPotionEffects）按基础 ID 低估或未知。
3. **神化路径**：额外装备（口袋空候选）、宝石（0.20 条件）、转换（0.35）未并入求和。
4. **整座建筑期望**：本批只给单箱估值；随机拼图选件、重复片段、实际箱数未证明，故未计算整座建筑期望收益。
5. **实机展开**：表加载/注入时机、首开方式、共享库存、取走不补、多人首开竞争等运行时行为未验证。
6. **注入建模覆盖**：EL 注入按 REPORT 分组整理为“目标表→追加池”近似；`literature` 的 revelation 数值、`enchant/damage/potion` 的实际效果未展开（不影响数量/权重口径）。

## 六、复算命令

```text
node work/l13/loot-valuation/build-injections.cjs   # 重建注入清单
node work/l13/loot-valuation/analyze.cjs            # 重建 samples.json
node --test work/l13/loot-valuation/analyze.test.cjs work/l13/loot-valuation/regression.test.cjs
```

需 `MOZU_MODS`（默认 `C:/mods`）与 `MOZU_MC_JAR`（默认 ForgeGradle 缓存 client.jar）。缺原件时 `regression.test.cjs` 自动跳过，引擎单测仍可跑。

## 七、需 Codex 重点审查的假设

1. **估值分档与具体数值**（`values.json`）：评分方法见 `VALUATION.md`，各物品估值分是手调初值，请审“越级风险”物品（不洁圣杯/大地之心/禁忌之果/星尘/深红钢 = 20～40 分）是否合理。
2. **EL 注入的“目标表→追加池”映射**（`build-injections.cjs` 的 `G` 表）：按 REPORT 的 `targetTablesByGroup` 与分支整理，`epic/literature` 的 overworld/nether/end 分组边界、`village_*` 是否只拿法石不拿 epic 需对照源码复核。
3. **神化路径是否应纳入数值求和**：本批作为“条件未知”未并，后续是否建模（以及如何建模运气/维度）需定。
4. **五级单箱目标区间与整楼总量**（`BALANCE.md` 第三、八节）为初值提案，正式值待定。
5. **`restricted` 材料门槛名单**（`BALANCE.md` 第六节）为候选，非正式决定。
