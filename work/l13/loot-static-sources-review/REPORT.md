# B4 · WDA 预装物资与实体容器静态来源审查

2026-12-20 · 基于 `a2949ba`。只读锁定 WDA 2.1.58 模板、桥接源码与原版字节码，核查哪些奖励来源不经过 `LootTable.fill`（`m_287188_`）结算，从而绕过 B4 首开/整栋账本。未读存档、未启动游戏、未改桥接、未改正式开关或地图。

## 结论摘要

- 候选 29 座 WDA 建筑的 631 份模板中，**预装物资集中在 6 处高价值来源**：2 个漏斗各含 1 钻石、机械巢 2 个展示框（下界合金锄、远古残骸）、浴场 1 个展示框（附魔金苹果）与 1 个盔甲架（钻石头盔）。
- 候选建筑另有 **79 个可回收高价值结构方块**，其中 **shiraz_palace 集中 53 个**（远古残骸 12、钻石块 15、下界合金块 3、金块 21、绿宝石块 2），且该图 **I～V 全等级可抽**，直接绕过预算 `apex` 零直出上限与 `bulk` 上限。
- 全库 819 份模板中，**无**「战利品表 + 预装物品并存」的箱桶、**无**箱子矿车等实体容器、**无**物品实体、**无**嵌套容器或实体乘客。
- 结算边界经桥接源码与原版字节码双重核实：`GemFill.before` / `TechSupplyPilot.afterFill` 只处理**箱/桶 + 带 `LootTable` + 已盖 Portal 标记**的位置。预装 `Items` 无 `LootTable` 的容器永不填充；投掷器/发射器/漏斗/展示框/盔甲架/结构方块完全不在结算范围内。

## 结算边界（真实代码 + 字节码核实）

| 层 | 证据 | 结论 |
| --- | --- | --- |
| 放置追踪 | `IslandPlacementRegion.setBlock` 只对 `Blocks.CHEST` / `Blocks.BARREL` 调 `supplies.placed` / `lootRepair.placed` | 投掷器、发射器、漏斗、酿造台等其它方块容器不被追踪 |
| 索引 | `TechSupplyPilot.observe/index` 只读 `saved.getString("LootTable")`，且 `container()` 限 `CHEST`/`BARREL` | 无 `LootTable` 的容器与其它容器类型不进入账本 |
| 结算前 | `GemFill.before` 要求 `instanceof RandomizableContainerBlockEntity` + `CHEST`/`BARREL` + `dungeons_arise`（仅 shiraz_palace/bandit_towers）+ 含 `LootTable` + `Portal` 标记 | 预装 `Items` 无表容器、非箱桶均被排除 |
| 结算后 | `TechSupplyPilot.afterFill` 要求箱/桶 + 无 `LootTable` + `ForgeData` 标记 | 只在填充发生后兑现预留 |
| 缺表修复 | `WdaLootRepair.apply` 遇到 `saved.contains("Items")` 直接 `CHANGED_SITE` 跳过 | 预装箱位不会被误改绑替代表 |
| 原版字节码 | `RandomizableContainerBlockEntity.m_59631_`（tryLoadLootTable）仅当存在 `"LootTable"` 标签时赋值 `f_59605_`；`m_59640_`（unpackLootTable）首条 `getfield f_59605_ → ifnull` 直接返回 | 预装 `Items` 无 `LootTable` → `f_59605_ == null` → `LootTable.fill` 永不执行 → B4 挂点永不触发 |

`vanilla` 指纹 `fc29f504…`，`wda` 指纹 `f8f1254d…`，见 [results.json](results.json) 的 `sha256` 与 `settlement`。

## 三层证据

对每一项来源区分「模板中存在 / 桥接实际放置 / 玩家可取得」：

1. **模板中存在**：读锁定 WDA JAR 的 `data/dungeons_arise/structures/<folder>/*.nbt`，逐块/逐实体扫描。
2. **桥接实际放置**：桥接经 `plan.start().placeInChunk(...)` 放置完整 WDA 结构；`IslandPlacementRegion.setBlock` 委托 `target.setBlock`（普通方块与方块实体 NBT 均写入），`addFreshEntity/addFreshEntityWithPassengers` 委托 `target.addFreshEntity`（展示框、盔甲架等连同 NBT 写入）。桥接只对箱/桶附加追踪，不剥离其它容器的 `Items`。
3. **玩家可取得**：预装物品（无 `LootTable`）按原版语义停留，破坏容器/敲展示框/拆盔甲架掉落物品；结构方块可用对应工具挖掘。**实际可达性（是否被墙/陷阱/高处遮挡）属现场核查项**，离线不能证明。

模板计数是「文件内记录」，单次实例实际放置取决于拼图选件，可能少于或重复出现；本审查不把模板总量折算成单次整栋收益。

## 发现明细

### 候选建筑 · 预装容器（`findings.candidate.blockContainers`）

| 容器 | 物品 | 数量 | 容器数 | 备注 |
| --- | --- | ---: | ---: | --- |
| 漏斗 | 钻石 | 2 | 2 | illager_windmill、small_blimp 各 1，**高价值** |
| 发射器 | 喷溅药水 | 26 | 26 | 药水陷阱，非奖励 |
| 发射器 | 箭 | 28 | 7 | 陷阱 |
| 投掷器 | 腐肉/粗泥土/毒马铃薯 | 27 | 27 | 陷阱/装饰 |
| 发射器/漏斗 | 打火石/拉杆/TNT | 3 | 3 | 机关件 |

### 候选建筑 · 展示框与盔甲架（`findings.candidate.itemFrames` / `armorStands`）

- **mechanical_nest**（全等级，weight 60）：展示框含 **下界合金锄 ×1、远古残骸 ×1**（apex）、金块 ×1、金斧/金剑/铁剑 ×3/铁锄/石剑、末影之眼 ×5、望远镜 ×4、时钟 ×8、指南针 ×9 等；盔甲架含锁链/皮革/金/铁装与海龟壳 ×2。
- **bathhouse**（全等级，weight 60）：展示框含 **附魔金苹果 ×1**（artifact）、金苹果 ×6、食物；盔甲架含 **钻石头盔 ×1**（gear）、海龟壳 ×3、锁链/皮革/金/铁装。
- **greenwood_pub**：展示框 2 件食物（装饰）。

### 候选建筑 · 可回收高价值结构方块（`recoverableBlocks`，79 块）

| 建筑 | 下界合金块 | 远古残骸 | 钻石块 | 金块 | 绿宝石块 | 铁块 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| shiraz_palace | 3 | 12 | 15 | 21 | 2 | 0 |
| mechanical_nest | 0 | 2 | 2 | 1 | 0 | 1 |
| scorched_mines | 0 | 0 | 0 | 7 | 0 | 0 |
| infested_temple | 0 | 0 | 0 | 3 | 0 | 0 |
| bathhouse | 0 | 0 | 0 | 3 | 2 | 0 |
| ceryneian_hind | 0 | 0 | 0 | 2 | 0 | 0 |
| illager_windmill | 0 | 0 | 0 | 0 | 0 | 2 |
| mushroom_village | 0 | 0 | 0 | 1 | 0 | 0 |

shiraz_palace 的 53 块集中在 `shiraz_palace_part_22`（远古残骸 8 + 钻石块 8 + 绿宝石块 2 + 金块 6 = 24 块宝藏房）、`part_9/17/26`（下界合金块各 1）等少数模板。

### 非候选目录（单列，`findings.other`）

- **keep_kayra**：243 桶 + 72 发射器共 315 份喷溅药水（药水陷阱），另有结构方块（下界合金块、钻石块、绿宝石块、金块、远古残骸各 1）。
- **aviary**：15 投掷器共 15 份滞留药水。
- **foundry / greenwood_towers / heavenly_rider**：金块/铁块/远古残骸若干。

上述目录不在当前 29 座候选清单内，单列备查；若后续入池需按本报告口径复审。

### 全库不变式

`templateTotals`：块容器 2090 个，其中带 `LootTable` 1050、带预装 `Items` 34、**两者并存 0**。实体容器 0、物品实体 0、嵌套容器 0、实体乘客 0。候选建筑内**无箱/桶预装**（预装只出现在漏斗/投掷器/发射器）。

## 最高风险路径

1. **shiraz_palace 全等级直接下界合金/远古残骸**：`tiers [1,2,3,4,5]`、weight 39、size X。宝藏房结构方块（下界合金块 ×3、远古残骸 ×12、钻石块 ×15）不经任何箱表，I/II 级也可直接挖掘取得。预算 `anyHitCeiling.apex = [0,0,0.01,0.05,0.12]` 与 `bulk` 上限在结构方块这条路径上完全失效。
2. **mechanical_nest 全等级展示框越级装备**：下界合金锄、远古残骸、金块直接挂在展示框，另加远古残骸 ×2、钻石块 ×2 结构方块；同属 apex/bulk 越级直出。
3. **bathhouse 遗物与装备**：附魔金苹果（artifact，restricted）、钻石头盔（gear）不经箱表，全等级可取得。
4. **illager_windmill / small_blimp 漏斗钻石**：各 1 钻石直接预装，破坏漏斗即可取得，不经箱表。

## 建议（保留 / 后续核查 / 需要干预）

- **保留**：药水/箭/TNT/腐肉/泥土/打火石等机关与陷阱件，以及食物展示框、低值盔甲架——属原建筑风味，无成长影响，不动地图。
- **后续核查（现场）**：
  1. shiraz_palace 宝藏房（`part_22`）与各结构方块是否实际可达、是否被墙/陷阱/高度遮挡、是否被桥接设备保护。
  2. 单次实例拼图选件是否必然包含宝藏房模板；若不必然，按实际选件复算每栋可取得数量。
  3. 展示框/盔甲架/漏斗物品的逐件可达性与挖掘/掉落实际产量（含时运/精准采集影响）。
- **需要干预（设计决策，不擅自改图）**：shiraz_palace 与 mechanical_nest 的 apex/bulk 结构方块在 I/II 级直出，与「低级池不得产出成长材料、apex 零直出」冲突。可选方向：(a) 把这两图的下界合金/远古残骸/钻石块纳入独立的「结构材料」预算并按其实际门级记账；(b) 对这两图设置最低可抽等级或按等级替换结构方块；(c) 明确接受其作为特殊高奖励图并记录豁免。建议由 B4 预算定案时一并决策。

## 复算

默认只读，结果可复算；缺原件或指纹不符直接失败。显式 `--write` 才刷新 results.json。

```text
node work/l13/loot-static-sources-review/audit.cjs           # 与 results.json 逐字段比对
node work/l13/loot-static-sources-review/audit.cjs --write   # 重建 results.json
node --test work/l13/loot-static-sources-review/audit.test.cjs
```

原件路径可用 `MOZU_WDA_JAR`、`MOZU_MC_SRG_JAR`、`MOZU_MODS` 覆盖。13 项测试通过（含只读复算、边界样本、字节码与源码断言、真实发现断言）。

## 未验证事项

- 结构方块与预装物品的**实际可达性**与**挖掘/掉落产量**（需实机，未启动游戏）。
- 单次实例拼图选件对宝藏房等模板的**命中与否**（本审查为模板静态存在，非逐实例拼装）。
- 结构方块是否被桥接的关键设备保护覆盖（离线只确认结算不覆盖，未确认保护）。
- 多人与重载下展示框/盔甲架/漏斗物品的保留与归属。
