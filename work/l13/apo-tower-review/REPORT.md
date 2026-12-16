# 神化四塔（Apotheosis 7.4.8）宝石生成、展示框与奖励重复风险复核

2026-12-16 · 独立复核（本端代码负责人，Codex 同步开发南瓜首领，双方隔离）

基线 `2694eab`，主分支，只读桥接与原件，唯一写入目录 `work/l13/apo-tower-review/`。未运行 Gradle、未启动游戏、未安装模组、未推送。锁定原件 `C:/mods/Apotheosis-1.20.1-7.4.8.jar`，SHA-256 已核对（见下）。

- 复现脚本：[audit-apo-tower.cjs](audit-apo-tower.cjs)（只读 JAR + NBT，`--write` 仅重建本目录 JSON）
- 反例测试：[audit-apo-tower.test.cjs](audit-apo-tower.test.cjs)（13 项全过）
- 精简证据：[apo-tower-review.json](apo-tower-review.json)（schema 1）
- 上游结论引用：[structure-review/REPORT.md](../structure-review/REPORT.md#神化塔)、[EXTERNAL_STRUCTURES.md](../EXTERNAL_STRUCTURES.md#神化塔隔离试点)

结论先行：**未发现展示框/箱子的重复奖励或漏发缺陷**。桥接的挂框是"先全量预检、再逐个加入、失败回滚"，且失败实例一律隔离、不自动重试、重指派另开新口袋；宝石只在规划期在副本上滚一次、种子与选择随实例锁定、重入/读档不再重滚。唯一需要实机确认的实质风险是**主塔/沙塔陷阱箱开箱引信（原生）可能引爆下方 TNT，毁掉箱内战利品**（属"漏发"而非"重复"）。四级验收门 `apo_*_iv` 只作对照，不构成奖励分级。

---

## 1. 原件事实（锁定 JAR 字节码 + 数据）

### 1.1 四塔实际执行哪些处理

四塔各自一条 `structure → template_pool → single_pool_element(rigid)` 链，`processors` 均指向 `apotheosis:item_frame_gems`，`forge:conditions` 要求 adventure 模块。模板无刷怪笼、预置敌怪、拼图块或命令方块。逐塔事实（脚本实测）：

| 塔 | 体积 | 展示框 | 箱子 | 机关 | 入口 |
| --- | --- | --- | --- | --- | --- |
| `tower_spruce` | 11×25×11 | 4 | 普通箱 (3,16,6)，箱顶书架 | 无 TNT | 云杉门×2，朝东 |
| `tower_leaf` | 9×25×9 | 4 | 普通箱 (4,23,4) | 无 TNT | 藤蔓入口，无门 |
| `tower_main` | 9×31×9 | 4 | 陷阱箱 (6,19,5)，下书架 | 4×TNT | 云杉门×2，朝东 |
| `tower_sand` | 9×25×9 | 4 | 陷阱箱 (6,19,5)，下书架 | 4×TNT | 云杉门×2，朝西（与主塔相反） |

每塔 4 个 `minecraft:item_frame`：普通、可见、未固定、无预置 Item、无乘客，Facing ∈ {2..5}（水平），锚点互不重复。16 个背衬方块经核对均为满碰撞方块：spruce_log / mossy_cobblestone / diorite / white_concrete / stone_bricks / smooth_sandstone / smooth_sandstone_stairs。其中沙塔二号框 [5,8,3]（朝南）背衬为 `minecraft:smooth_sandstone_stairs`（`half=top, shape=straight`，原版方块）。

### 1.2 展示框宝石处理器（字节码）

`ItemFrameGemsProcessor.processEntity(LevelReader, BlockPos, info, info, settings, template)`：

- 仅当 `world instanceof ServerLevelAccessor` 且实体 `id == "minecraft:item_frame"` 时调用 `writeEntityNBT`，否则原样返回。
- `writeEntityNBT(ServerLevel, BlockPos, RandomSource, nbt, settings)`：调用 `GemRegistry.createRandomGemStack(random, level, 0f, IDimensional.matches(level))`，把结果 `serializeNBT()` 写入 `Item`，并把 `TileX/TileY/TileZ` 写成该锚点坐标。

因此**处理器只对展示框生效、只写宝石与挂点，不触碰其他实体、不决定朝向、不写额外 NBT**。运气参数恒为 `0f`。

### 1.3 宝石品质与随机性受什么影响（字节码 + 数据）

`GemRegistry.createRandomGemStack(random, level, luck=0f, [IDimensional.matches(level)])` 三步：

1. **抽宝石** `getRandomItem(random, 0f, 维度谓词)`：运气 0 走 `zeroLuckList`（仅基础权重，`quality` 不生效）。维度谓词 `IDimensional.matches(level)` 匹配 `gem.dimensions` 为空集或含当前维度。口袋维度 `dimdoors:dungeon_pockets` 只匹配**空维度集合的 13 份核心宝石**（weight 各 10，均匀）；8 份维度限定宝石（overworld/earth+royalty、the_nether/blood_lord+inferno、the_end/endersurge+mageslayer、twilight/forest+queen）不匹配。抽不到返回 `ItemStack.EMPTY`。
2. **抽稀有度** `gem.clamp(LootRarity.random(random, 0f, GEM_DIM_RARITIES.get(level.dimension())))`：`GEM_DIM_RARITIES` 默认只有 `overworld=common..mythic`、`the_nether=uncommon..mythic`、`the_end=rare..mythic`、`twilightforest:twilight_forest=uncommon..mythic`；**`dimdoors:dungeon_pockets` 未列出 → 无维度钳制（默认全稀有度）**。稀有度基础权重：common 400 / uncommon 320 / rare 150 / epic 90 / mythic 40 / **ancient 0**（合计 1000，luck 0 时 ancient 永不中）。
3. **钳到宝石自身范围**：13 份核心宝石首条 bonus 均为 `apotheosis:attribute` 且列出 common..ancient 六档，故 `min=common, max=ancient`，实际有效区间 common..mythic（ancient 权重 0）。

**结论：口袋塔展示框宝石 = 13 核心宝石均匀抽一种，稀有度按 common 40% / uncommon 32% / rare 15% / epic 9% / mythic 4% 加权，再落到 common..mythic。运气恒 0、无维度稀有度钳制、确定性由 (实例种子 ⊕ 锚点) 决定。** 箱表 `random_gem` 战利品入口（`GemLootPoolEntry`）同样用 `IDimensional.matches` 过滤（口袋也只有 13 核心宝石），区别是**箱内宝石吃玩家 Luck 属性**（`getRandomItem(random, luck, ...)` 非恒 0），且用入口自身 `rarityLimit`（tome_tower 的 random_gem 条目未设 min/max，即不额外钳制）；`random_affix_item` 条目显式 `min_rarity=uncommon, max_rarity=rare`（只限词缀装备，不作用于宝石）。

### 1.4 箱子与机关

箱表 `apotheosis:chests/tome_tower`：rolls uniform 5..9 + bonus_rolls 0..3，12 条 entries（钻石/绿宝石/铁/金/命名牌/拴绳/鞍/史莱姆球/桶/随机附魔书 weight 350/random_gem weight 80/random_affix_item weight 80）。主塔/沙塔陷阱箱 (6,19,5) 正下书架、再下 TNT（四处 TRAPS 局部坐标 3/5/6,17,4/5/6 经核对均为 TNT）。1.20.1 陷阱箱开箱产生红石信号、可向下经书架到 TNT，**存在原生引信风险**（上游 structure-review 已标 `trapped_chest_signal_risk`，未判定必爆）。

---

## 2. 桥接行为

- **规划期（`ApoTowerResources.prepare`）**：校验处理器列表（唯一、类名匹配）、四份结构/pool/处理器/箱表指纹、调色板与实体注册名；把结构管理器缓存的活跃模板与刚解码的副本做 `sameTemplate` 比对（只允许缓存帧的 `Item` 与 `TileX/Y/Z` 不同，其余必须一致，防止数据包覆盖）。随后在**私有副本**上以 `seed ^ anchor.asLong()` 为每框独立种子调用原处理器滚宝石；成功后把 `entities` 清空，返回无实体的 `body` + 已滚好的 `frames`。
- **放置期（`ApoTowerLayout.place`）**：`setIgnoreEntities(true)` + 仅 `BlockIgnoreProcessor.STRUCTURE_BLOCK`/`JigsawReplacementProcessor`，按区块放置方块；**不**调用宝石处理器、**不**放模板实体，因此展示框不会被原生路径重复生成。
- **通路复查（`survey`）**：核对箱类型/箱表/箱顶书架、陷阱箱下书架与四 TNT、门朝向（沙塔西、其余东；繁茂塔查藤蔓净空）、门内净空，然后走外围返回路线。
- **挂框（`ApoTowerFrames.attach`）**：先对 4 框逐个 `relocate` + `frame.survives()`（背衬满碰撞 + 无碰撞 + 无重叠悬挂实体）与 `ItemStack` 非空，**全部通过后**才逐个 `addFreshEntity`；每个加入后复核 `isRemoved()` 与序列化物品等于预期。任一失败即 `discard()` 已加入的框并抛错，实例进入隔离流程。
- **失败/重试语义**（FAILED_GATE_RECOVERY）：`attach` 处于 PERIMETER_ROUTE（RESERVED/GENERATING 阶段）之后，失败属"部分施工"→ 一律隔离，**不自动重试**；管理员 `reassign` 丢弃生成工件、保留选择与种子、另开新口袋，旧空间不删不重写。宝石随选择+种子锁定，重入/读档不重滚、不重挂。

---

## 3. 四个核心问题

1. **四塔实际执行哪些处理**：见 §1.1–§1.4。原生只做"展示框挂宝石 + 箱战利品 + 主/沙塔陷阱"；桥接复制这三点，但把展示框宝石从"原生放置时逐实体处理"改为"规划期在副本上一次性滚好、放置后统一挂"，其余方块/箱子/机关保持原生。
2. **宝石品质与随机性**：见 §1.3。身份=13 核心宝石均匀；稀有度=common..mythic 基础加权；运气恒 0；无维度稀有度钳制；确定性由 (实例种子⊕锚点) 决定。箱内宝石吃玩家 Luck、词缀装备限 uncommon..rare。
3. **挂框失败/部分成功/重试**：`attach` 全量预检后才写世界，中途失败回滚已挂框；实例隔离不自动重试；`reassign` 新口袋、同种子同宝石（确定性）、旧口袋成孤儿不可达 → **无重复、无半挂**。
4. **读档重复/漏发**：帧为世界实体、箱子为方块实体，均由世界存档持久化；重入/读档不重跑 build job、不重滚宝石、不补框不补箱。**唯一漏发风险是原生陷阱箱引信毁箱**（§1.4），非桥接引入。

---

## 4. 按严重度排序的问题

| # | 严重度 | 类别 | 问题 | 证据 / 处理 |
| --- | --- | --- | --- | --- |
| P1 | 高 | 原生·待实机 | 主塔/沙塔开陷阱箱可能向下经书架激活 TNT，引爆毁掉箱内战利品（漏发）并危及玩家。桥接未除引信。 | structure-review `trapped_chest_signal_risk`；本次核对 TNT/书架/陷阱箱坐标一致。交实机对照，不改桥接。 |
| P2 | 中 | 桥接·潜在过严 | `attach` 用 `frames.get(i).item().equals(frame.getItem().serializeNBT())` 复核，任何在 ItemFrame 生成时改写/重排物品 NBT 的模组都会使整塔构建失败并隔离。 | ApoTowerFrames.attach。防御性检查，无重复风险，但属模组兼容风险；如合测遇莫名隔离先查此处。 |
| P3 | 低 | 原生事实·成长路线 | 口袋塔展示框与箱内宝石均只产 13 核心宝石，8 份维度限定宝石不可得；屏蔽主世界结构会减少对应来源。 | §1.3 字节码 + gem 数据。非缺陷，纳入成长路线权衡。 |
| P4 | 低 | 原生事实 | 口袋维度未在 `GEM_DIM_RARITIES`，宝石用默认全稀有度（common..mythic），与 overworld 等效，无额外收益也无额外限制。 | AdventureConfig 字节码。仅记录。 |
| P5 | 信息 | 边界 | 四级验收门仅对照，非正式奖励分级；正式难度/生成概率/收益未定。 | EXTERNAL_STRUCTURES.md。 |

**未发现重复奖励缺陷**：种子与选择随实例锁定、构建一次性、挂框原子回滚、失败隔离不重试、重指派另开新口袋，四条路径闭合。

---

## 5. 待实机项（不构成"通过"）

- 陷阱箱开箱是否真引爆 TNT、是否毁箱（P1）。
- 四框挂载后取走一框宝石、重入、存读档后其余三框与箱子保持原样（重复/漏发实测）。
- 沙塔倒置楼梯背衬 `smooth_sandstone_stairs` 挂框后经区块重载是否仍挂框（字节码显示 `isSolid()=true` 应成立，仍需实机确认）。
- 展示框宝石种类/稀有度与"13 核心、common..mythic、luck 0"预测的一致性抽样。
- 箱内 random_gem 吃 Luck 的实际表现与词缀装备 uncommon..rare 范围。

## 6. 缺原件与未验证项

- 未运行 Gradle（`ApoTowerPilotTest` 等 Java 测试未重跑）、未启动游戏、未安装模组——本复核只到"锁定 JAR 字节码 + 数据 + 桥接源码静态核对"。
- 未验证 `smooth_sandstone_stairs` 在整合包方块注册与碰撞形状之外是否存在其他模组改写（原版方块，风险低）。
- `frame.survives()` 的 `noCollision` 与重叠悬挂实体判定仅静态推导，未在活体世界执行。
- 以上缺口不影响"重复奖励"结论，但"实机表现"仍待 §5 合测。

## 7. 复现命令

```text
# 在仓库根目录，MOZU_APO_JAR 指向锁定 JAR（指纹见 §1）
node work/l13/apo-tower-review/audit-apo-tower.cjs --write
node --test work/l13/apo-tower-review/audit-apo-tower.test.cjs
```

13 项反例测试全部通过（缺 JAR 时相关项跳过，不能据此宣称通过）。

## 8. 最小合测建议

并入既有建筑批次，不为本批单启游戏。按 EXTERNAL_STRUCTURES.md「神化塔合测」：

1. 先建 `apo_spruce_iv`（无 TNT），确认四框各有宝石、取走一框、返回重进、存读档，其余三框与箱子保持原样 → 验证"无重复、无漏发"。
2. 再建 `apo_main_iv` 与 `apo_sand_iv`，**在可弃副本**先导出快照，再开陷阱箱，观察是否引爆 TNT、箱内战利品是否被毁（P1 判定）。
3. `apo_sand_iv` 观察二号框倒置楼梯背衬在区块重载后是否仍挂框。
4. 若需改桥接（如 P2 过严校验、P1 引信处理），只报问题与证据，交 Codex 修复；交接文档由 Codex 合入时统一更新。
