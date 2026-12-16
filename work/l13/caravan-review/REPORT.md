# Born in Chaos 1.7.5 马戏商队（clown_caravan）离线兼容审查

日期：2026-12-16 · 基线 `2dcbbc4` · 目录 `work/l13/caravan-review/`
只读审查：读取锁定原件（`born_in_chaos_[Forge]1.20.1_1.7.5.jar`，指纹 `9F242F4F3330F3D0D985F5F3CE9A92FE09016FF9C6162252F201D17009B28D7D`）与 Forge 1.20.1-47.4.10 SRG 原件，比对结构链、真实 NBT 与 javap 字节码，另只读核对桥接源码。审查结论不改变游戏配置、不重填容器、不新增预算怪、未运行 Gradle 或 Minecraft。

复跑（仓库根目录，缺原件会报错而非通过）：

```
MOZU_BIC_JAR=<锁定 born_in_chaos jar> node work/l13/caravan-review/audit-caravan.cjs        # 与已提交证据比对
MOZU_BIC_JAR=<锁定 born_in_chaos jar> node work/l13/caravan-review/audit-caravan.cjs --write  # 重建证据
MOZU_BIC_JAR=<锁定 born_in_chaos jar> node --test work/l13/caravan-review/audit-caravan.test.cjs
```

证据：`caravan-review.json`（含原件指纹、结构链、模板实体、容器、掉落权重、字节码结论与反例覆盖）。SRG 名称均对照项目 1.20.1 official-to-SRG 映射逐一核对。

---

## 1. 结构集 → 模板：三份商队共用同一模板

从发布 JAR 的 31 条结构集链追到三份商队结构集，全部指向**同一份刚性模板 `born_in_chaos_v1:clown_caravan`**（31×11×32）。

| 结构集 | 结构 JSON（biomes） | 模板池 | 模板 |
| --- | --- | --- | --- |
| `clown_caravan_plains` | `plains` | `clown_caravan_plains` | `clown_caravan` |
| `clown_caravan_savanna` | `#is_savanna` | `clown_caravan_savanna` | `clown_caravan` |
| `clown_caravan_taiga` | `#is_taiga` | `clown_caravan_taiga` | `clown_caravan` |

- **结构配置差异**仅有两处：结构 JSON 的 `biomes` 字段（`plains` / `#is_savanna` / `#is_taiga`），以及模板池 JSON 的 `name`（池名随群系不同，其余 `fallback`、`elements`、`processors`、`projection` 完全一致）。三份结构 JSON 其余字段（`type=jigsaw`、`size=1`、`terrain_adaptation=beard_thin`、`project_start_to_heightmap=WORLD_SURFACE`、`spawn_overrides={}`）完全相同。
- **建筑内容差异为零**：三份池的元素都指向同一份 `clown_caravan.nbt`，处理器均为 `block_ignore(structure_block)`。平原、热带草原、针叶林商队放的是完全相同的建筑、实体与战利品。

对当前验收门 `bic_caravan_i`（绑 `clown_caravan_plains`）而言，内容与另两群系无差异；后续若扩展到热带草原/针叶林，只是换了群系过滤与池名，不需要重新核对建筑内容。

---

## 2. 小丑实际行为、攻击与触发、召唤/变化、掉落与交互

商队模板放的是 **`zombie_clown_not_despawn`（不消失变体）**，另有一个可自然生成的普通变体 `zombie_clown`。两者均继承 `Monster`、实现 GeckoLib，注册于 `MobCategory.MONSTER`，尺寸 0.8×1.9。属性（字节码 `createAttributes`）：**生命上限 60、护甲 4、攻击 5、步速 0.21、追索 25、击退抗性 0.5、攻击击退 0.4**；构造器写死经验 20、步高 0.6、`setNoAi(false)`、`setPersistenceRequired()`。`getMobType()` 返回 **UNDEAD**。

### 2.1 目标与攻击

- 目标优先级：近战（`$1` 继承 `MeleeAttackGoal`，速度 1.1）→ 最近可攻击目标 `Player` → 受伤反击 → 遮阳（`$2` 继承 `RestrictSunGoal`）→ 闲逛 → 环顾 → 最近可攻击目标 `Villager`。
- **攻击触发**：`ZombieclownatacProcedure` 监听 `LivingAttackEvent`——当攻击来源是小丑、受害者是玩家/怪物/Mob，且受害者**未格挡**、**未中毒（intoxication）**、服务端时，给受害者施加 **`intoxication` 220 tick**，并播放玻璃碎裂与 `zombie_clown_attack` 音效。小丑本体的近战伤害仍走父类 `Monster.hurt` 结算（攻击 5）。
- **受击触发**：`m_6469_`（hurt）先回调 `ZombieClownPriRanieniiSushchnostiProcedure`——当生命 `< 上限 - 10`、无 `STIMULATION`、未着火、服务端时施加 **`STIMULATINGSURGE` 20 tick**（低血强化，不是召唤/变形）。随后对 **`ThrownPotion`、`AreaEffectCloud` 与 `DROWN`** 免疫，再走父类结算。

### 2.2 召唤 / 变化 / 掉落

- **无召唤、无阶段变形**：小丑没有任何转阶段或召唤仆从的逻辑。唯一“产生新实体”的是死亡时刻。
- **死亡时刻**：`m_6153_`（tickDeath）在 `deathTime == 20` 时移除自己、掉落经验，并回调 `ZombieClownDeathTimeIsReachedProcedure`——受游戏规则 `MAGGOTS_APPEARANCE` 且 25% 概率时，以 `MOB_SUMMONED` 召出**至多 3 只蛆（maggot）**并播放粒子/音效。
- **掉落**：实体掉落表（两个变体一致）为腐肉 2–4（池 1）+ 池 2（1–2 掷）`intoxicating_decoction`(100)、`intoxicating_dagger`(1)、`poisonous_potato`(9)、`stimulating_decoction`(60)；`zombie_clown_not_despawn` 额外在 `m_7472_`（dropCustomDeathLoot）**再掉 1 个腐肉**。
- **成就差异（保真关键）**：只有普通变体覆盖 `m_6667_`（die）授予击杀者 `born_in_chaos_v1:lifeturnedouttobeacomedy`（5 经验）。**商队用的 not_despawn 变体不覆盖 die，不授予该成就**。
- **持久化**：not_despawn 变体 `removeWhenFarAway()` 返回 false 且构造器 `setPersistenceRequired()`，模板 NBT 也写 `PersistenceRequired=1`，故不会因距离消失。普通变体无此覆盖、会按默认消失。

### 2.3 白昼燃烧（威胁/保真风险）

- 小丑是亡灵。`m_6075_`（baseTick）在父类之后**复用 `DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure`**：晴天（非雨非雷）可见天空、不在水、未着火、服务端时 `setSecondsOnFire(5)`，入水则 `clearFire`。
- 同时 `m_8099_`（registerGoals）挂了遮阳目标 `$2`（继承 `RestrictSunGoal`，`canUse = super.canUse() && RainP(晴天)`）。
- 对照 Forge SRG：`Mob.isSunBurnTick()`（`m_21527_`）白昼返回 true，小丑未覆盖它，叠加父类 `aiStep` 的白昼燃烧路径。**净效果：晴天露天时小丑会燃烧并试图找阴凉，可能在玩家抵达前烧死/残血**，威胁与保真受影响。

### 2.4 其他实体（熊猫 / 僵尸马 / 展示框 / 拴绳 / 乘客）

- **两匹僵尸马**：`Tame=0`（未驯服）、**无鞍**、**无乘客**、**无拴绳**、血 15、`PersistenceRequired=0`（被动/中立，不会自然消失）。
- **熊猫**：`MainGene=normal`、`HiddenGene=brown`、**无拴绳**、血 20。
- **展示框**（`item_frame`，blockPos `[6,4,11]`）：内含 **`minecraft:iron_axe`（Damage 0）**，`ItemDropChance=1`、`Fixed=0`、`Facing=3`、`ItemRotation=5`——即一个可取走的铁斧装饰，非成长材料。
- **拴绳不是连接而是物品**：模板内没有 `leash_knot` 实体、没有 `Leash` 标签；`minecraft:lead` 是 `[10,1,9]` 桶内的**一件物品**。
- 模板 5 个实体均带 `forge:spawn_type: SPAWN_EGG`（结构放置时的来源标记，非自然刷怪路径）。

---

## 3. 两个 `minecraft:chests/shater` 箱子、预装容器与可重复获取

### 3.1 原件事实

- **两个箱子**（`[23,1,8]` 外箱、`[4,3,11]` 内箱）均引用 `minecraft:chests/shater`，且**未开箱**（NBT 只有 `LootTable`，无 `Items`）。`shater` 表共 32 个条目（1 池，掷 3–6 + 奖励 0–2，总权重 610），含跨级成长材料与高风险条目：

| 条目 | 权重 | 说明 |
| --- | --- | --- |
| `pieceofdarkmetal` | 7 | 成长材料 |
| `dark_upgrade` | 4 | 成长材料（升级） |
| `transmuting_elixir` | 1 | 成长材料（转化药） |
| `monster_skin` | 17 | 成长材料 |
| `intoxicating_decoction` | 45 | 成长材料 |
| `intoxicating_dagger` | 1 | 附魔武器（25–35 级，含宝藏附魔） |
| `killer_rabbit_ears_helmet` | 15 | 装备 |
| `serpumpkinhead_m` | 2 | 材料 |
| `name_tag`/`saddle`/`golden_apple`/`copper_ingot` | 3/5/6/35 | 原版物 |

- **19 个预装容器**（17 桶 + 2 酿造台）为固定物品，其中材料桶 `[10,1,9]` 含 **`shattered_skull`×1、`fused_bone`×4、`lead`×1** 及骨头/骨粉；两个酿造台各含 `intoxicating_decoction`/`stimulating_decoction` 与笨拙药水；其余为作物/糖/腐肉/毒马铃薯/蜘蛛网/下界疣等杂物。

### 3.2 桥接行为（只读对照）

- `BicPilot.CARAVAN`：门 `bic_caravan_i`（一级樱花门）→ 结构 `clown_caravan_plains` → 模板 `clown_caravan`。
- `CaravanProbe.originalChest` 只认 `LootTable` 仍为 `minecraft:chests/shater` 的未开原箱；`CaravanRoute.survey` 核对两个箱子位置与楼梯/门，**不打开箱子、不重填容器**。`CaravanLayout.matchesEntities` 校验 5 个实体位，**不新增预算怪**。
- 即：**桥接原样放行原件战利品**，不拦截也不重填。

### 3.3 可重复获取风险（区分实机待验）

- 结构首次生成后，宝箱与预装容器是**一次性**的（实例不刷新，重进不重抽）。因此“重复进入刷材料”不成立，但**单次进入即可拿走一批跨级成长材料**。
- 当前 `bic_caravan_i` 是一级门。按玩法边界“III+ 及金门可产中期必要成长材料，低级池不得产出”，**一级门原样放出 `pieceofdarkmetal`/`dark_upgrade`/`transmuting_elixir`/`monster_skin` 及两种汤剂、`fused_bone`/`shattered_skull` 属于边界待定项**。这是**设计决定**，不是代码缺陷；本审查不改玩法。

### 3.4 处理建议（先不改玩法，供定案）

- **一级门（当前 `bic_caravan_i`）**：三种选项择一，均需后续批次落地，本轮不动：(a) 维持原样、把该门标注为“成长材料试点”并在文档登记例外；(b) 一级门改用“过滤/不产成长材料”的容器策略（另做容器替换，非本审查范围）；(c) 将该结构上调到 III 级门再放行成长材料。建议先按 (a) 记录现状，等固定门实机结论后统一调等级。
- **高等级**：若后续把商队投入 III+ 正式池，`shater` 战利品天然符合“III+ 可产中期材料”，无需改动；但需复核 `intoxicating_dagger`（附魔武器）与 `transmuting_elixir` 的定位，避免与共享宝箱/终局材料重复。

---

## 4. 一级验收门威胁与保真风险小结

| 风险 | 级别 | 说明 |
| --- | --- | --- |
| R1 威胁 | 高 | 满血 60/护甲 4/攻击 5/不消失/亡灵，远超一级门常规威胁；模板以 35 血生成，低血触发 STIMULATINGSURGE，攻击施中毒 220 tick。 |
| R2 成长材料 | 高 | 一级门原样放行跨级材料（见 §3）。 |
| R3 白昼燃烧 | 中 | 露天晴天燃烧并找阴凉，可能在玩家抵达前烧死，威胁与保真受影响。 |
| R4 死亡差异 | 中 | not_despawn 不授成就，但死亡时刻 25% 召 3 只蛆（受 `MAGGOTS_APPEARANCE`）。 |
| R5 受击免疫 | 低 | 药水/区域云/溺水免疫。 |
| R6 乘客/拴绳 | 低 | 无鞍、无乘客、无拴绳连接；拴绳是桶内物品。 |

## 5. 未验证项（实机待验，非本轮静态可确认）

- 原生拼图在口袋内的实际放置、首次生成耗时。
- 小丑白昼燃烧与遮阳的实际表现（是否提前烧死）。
- 展示框朝向与铁斧可取；两个箱子实际战利品与跨重载不刷新。
- 返回/重载后实体与容器状态；多人同袋与崩溃窗口。
- `shater` 与材料桶的“单次获取”是否符合实机预期（依赖实例不刷新语义，已静态成立但未实机）。

---

## 交付物

- `REPORT.md`（本文件）
- `audit-caravan.cjs`（可复跑审查脚本，校验原件指纹、结构链、NBT、掉落权重、字节码与桥接源码）
- `caravan-review.json`（精简 JSON 证据，含指纹与结论）
- `audit-caravan.test.cjs`（27 项反例测试：错误对象/分支/计数均被拒绝，缺原件跳过而非通过）

原件 JAR、日志、构建缓存、个人路径均未提交。
