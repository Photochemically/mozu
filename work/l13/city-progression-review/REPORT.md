# B4 城市补给与星尘成长路线 · 离线审计

2026-12-18，基线 `1adf13a`。只读复用 [外部箱表结果](../external-loot-review/results.json)、[集成模块](../../integration/modules/)、[EL 原件审查](../enigmatic-loot-review/enigmatic-loot-review.json)、[SG 原件审查](../silent-gear-review/silent-gear-review.json) 与锁定原件，追踪“星尘 → 星纤维 → 钢织星线”的来源与加工链。未修改公共脚本、配方、价格、掉率、根文档或实例；不开游戏。

**一句话结论**：星尘的直接来源只有末地城箱（EL end epic 注入，单箱约 29.146%）；失落城市箱只能经 chestloot 普通行以 1/62 间接选中末地城子表，得到约 0.47% 的单箱星尘。WDA 不引用末地城子表，星尘不会经口袋地牢泄漏。星纤维/钢织星线由“材料来源 + 设备 + 成本”门控，符合既定设计，不应改回成就硬锁。

## 一、明确区分两种城市

| 维度 | 箱表 | 星尘 |
| --- | --- | --- |
| 失落城市（McJty Lost Cities） | `lostcities:chests/lostcitychest`、`raildungeonchest` + 33 张原版候选子表 | 基础表无星尘；仅经 `end_city_treasure` 子表间接取得 |
| 原版末地城（End City） | `minecraft:chests/end_city_treasure` | 直接来源（EL end epic 注入） |

失落城市的基础表（城市箱：钻石剑/金/钻石/绿宝石；铁路箱：钻石斧/金/铁/钻石/绿宝石）不含星尘。城市箱之所以能“摸到”星尘，是因为 [城市补给模块](../../integration/modules/city_supplies.json) 的 `chestloot` 条件把 33 张原版表列为候选子表（`end_city_treasure` 权重 1），而不是城市箱自身引用了末地城表。`33 张原版表是城市的候选子表，不能据此推断原版结构也生成在城市里`。

## 二、星尘的三条路径（直接 / 间接 / 负向 / 待验证）

| 路径 | 类型 | 单箱概率 | 阶段 | 依据 |
| --- | --- | ---: | --- | --- |
| 末地城箱 `end_city_treasure` | 直接 | 29.146% | 后期/末地 | EL `getEnderDungeons` 注入 end epic，星尘权重 85/407，rolls 1~2 |
| 失落城市箱经末地城子表 | 间接 | 1/62 × 29.146% ≈ 0.47% | 城市（可能提前） | `chestloot` 普通行 33 行合计权重 62，末地城子表权重 1 |
| WDA 口袋地牢 | 负向（不泄漏） | 0 | — | [EL 审查](../enigmatic-loot-review/enigmatic-loot-review.json) `crossReference.subtableRefs` 无 `end_city_treasure` |
| EL 实体掉落 | 待验证 | 未知 | — | EL 字节码 `livingDropsFieldReferences` 含 `ASTRAL_DUST`，与[设计文档](../../l13/CROSS_MOD_ACHIEVEMENT_DESIGN.md) “无实体掉落”矛盾 |

关键区分：末地城箱与城市箱是**同一张 `end_city_treasure` 表的两个入口**，不是两个独立星尘来源。城市概率 = 选中子表概率 × 子表单箱概率（相乘），不能把父子表当成并列来源相加。EL end epic 是**加载时注入**，随子表引用保留；而末地城“首开标记”是**查询时按顶层表匹配**，城市包装抽中末地城子表不会触发它。

## 三、加工链与前提

```
world_thread（DD 世界纤维）
  → stable_fabric 稳定织物（DD 织造 4×world_thread → 1，JEI 核实）
astral_dust 星尘（末地城箱直接 / 城市箱间接）
stable_fabric ×2 + astral_dust ×1 → astral_fiber 星纤维 ×2
  （DD 织造 shaped_tesselating 400t，或 Create 加热搅拌）
astral_fiber ×2 + plate_steel 钢板 ×1 → steelwoven_fiber 钢织星线 ×2
  （DD 织造 600t，或 Create 加热搅拌；钢板来自 IE 金属压床）
```

| 物品 | 单价 | 产出前提 | 设备 |
| --- | ---: | --- | --- |
| astral_dust | 20 | 末地城（直接）或城市子表（间接） | 无（掉落） |
| stable_fabric | 8 | DD 世界纤维 | DD 织造 |
| astral_fiber | 16 | astral_dust + stable_fabric | DD 织造 或 Create 搅拌 |
| steelwoven_fiber | 22 | astral_fiber + plate_steel | DD 织造 或 Create 搅拌 |

`late_tech`（工业巅峰）成就奖励固定包给 **星纤维 ×2 + 钢锭 ×2（一次性）**。它绕过了“星尘 → 星纤维”配方，但门槛是后期五条件（9mm×30、5.56×18、新生/除名符石各 7、暗金属锭×1），不是早期绕过，属既定“后期奖励固定包自动授予”。

## 四、模块开关与 JEI

[config.json](../../integration/config.json) 中 `astral_fiber`、`steelwoven_fiber`、`city_supplies`、`progression` 均启用。依赖关系：

- `astral_fiber` 需 `[dimdoors, enigmaticlegacy, silentgear, create]`。缺 EL 则星纤维配方不注册。
- `steelwoven_fiber` 需 `[create, immersiveengineering, dimdoors, silentgear]` 且 `dependsOn astral_fiber`。缺 IE（钢板）则钢织星线不注册，但星纤维仍在。
- JEI 信息页写明“星尘可在末地城宝箱中找到”，未提城市间接路径——与“城市箱不直接产星尘”一致，但 JEI 也未提示城市维度可间接摸到，属轻微信息缺口（见待验证项）。

## 五、早绕过风险评估

1. **唯一真正的“材料来源泄漏”是城市间接路径（0.47%）**：若失落城市以主世界世界类型生成，玩家可早期在城市箱以约 0.47%/箱摸到星尘（后期材料），不必抵达末地。但星尘单独无用——要做成星纤维仍需 DD 稳定织物 + 织造/搅拌设备，做成钢织星线还需 IE 钢板。因此它只漏“原料”，不漏“成品”，且单箱概率低。
2. **`late_tech` 奖励给星纤维 ×2 不是早绕过**：门槛是后期五条件，且一次性。
3. **钢织星线不存在早期成品路径**：既无战利品来源，也无成就直接给，只能加工。

**建议（不硬锁）**：沿用“后期强度由材料来源、设备与成本控制，不由成就解锁”的既定原则。城市间接 0.47% 属可接受的原料级泄漏，列为观察项即可；若正式定案要求星尘严格末地门控，应优先从**城市候选子表**（`chestloot` 条件）层面处理，而不是给星纤维/钢织星线配方加成就锁。是否收紧需实测失落城市箱密度与玩家早期到访城市的实际门槛后决定。

## 六、概率口径

- **单箱概率**：末地城箱 29.146%、城市箱 0.47%（均为“该表被执行一次”的至少一次命中）。
- **父子表条件概率**：城市箱先以 1/62 选中末地城子表（父表选择），再在子表内以 29.146% 命中星尘（子表条件）。
- **整城频率**：不可离线推定。0.47% 是单箱值，整城星尘率取决于每城箱数、楼层/部件分布与玩家搜刮数，需实测。
- **一次性奖励**：`late_tech` 星纤维 ×2 只发一次，不参与概率累积。

## 七、复算与测试

依赖锁定原件（`MOZU_MODS`/`MOZU_MC_JAR`，见 [DEPENDENCIES.md](../../../DEPENDENCIES.md)）。脚本只用 Node 内置模块，只读已提交结果与原件。

```text
node work/l13/city-progression-review/audit.cjs
node --test work/l13/city-progression-review/audit.test.cjs
```

10 项测试通过、0 失败 0 跳过，覆盖：星尘末地城直接来源 29.146%；城市箱 1/62×29.146%≈0.47%；重复计算反例（父子表相乘而非并列相加）；缺少来源反例（WDA 不引用末地城子表，注入反例会翻转检测）；配方核对（星纤维/钢织星线投入产出）；进度奖励（late_tech 一次性 2 星纤维）；关闭模块反例（缺 EL 星纤维失效、钢织星线随 dependsOn 连带失效）；单箱与整城分离；`audit()` 与 `results.json` 逐字段一致。

## 八、待验证项

- EL 实体掉落：字节码引用 `ASTRAL_DUST` 与设计文档“无实体掉落”矛盾，需查 EL 实际掉落来源（不影响城市/末地箱结论，但影响星尘总供给）。
- 失落城市实际箱密度与玩家早期到访城市的门槛：决定 0.47% 是否需收紧，需实机样本。
- JEI 未提示城市维度可间接摸到星尘：如需提示需改 `jei_information` 模块（本批未改）。
- DD 织造是否实际接受钢板输入（钢织星线织造第二路线）：[设计文档](../../l13/CROSS_MOD_ACHIEVEMENT_DESIGN.md) 记为静态可行、待实机。
