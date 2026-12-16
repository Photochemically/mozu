# Born in Chaos 1.7.5 农场与 19 组墓碑离线兼容审查

2026-12-16 · [证据与指纹](farm-grave-review.json) · 核查脚本 `audit-farm-grave.cjs` · 反例测试 `audit-farm-grave.test.cjs`

只读审查。锁定本地原件 `born_in_chaos_[Forge]1.20.1_1.7.5.jar`（SHA-256 `9F242F4F3330F3D0D985F5F3CE9A92FE09016FF9C6162252F201D17009B28D7D`），复用 `audit-lib.cjs` 读 NBT、`javap` 读字节码。不修改桥接、旧审查目录、根文档、配置或实例；本轮不调整玩法，只区分「原地保留」与「局部限制提示」。

## 一、结论速览

| 建筑 | 建议 | 依据 |
| --- | --- | --- |
| 农场 `farm` | **原地保留** | 农夫村民 + 堆肥桶工作站 + `farm_drop` 原箱，功能建筑 |
| 19 组墓碑 `grave_*` | **原地保留** | 固定物品 + 毁墓成就 + 腐土交互，入池收益有限 |

两处都只给「局部限制提示」，不动玩法：

- **农场**：南瓜精灵着火转化会召出 **Monster** 焦灵（`seared_spirit_not_despawn`，`not_despawn` 即不消散），走 `MOB_SUMMONED`，**不受主世界 NATURAL 刷怪守卫覆盖**。若未来把农场迁入口袋，需把转化出的焦灵纳入口袋名册/预算，否则会漏出持久敌对怪。
- **墓碑**：腐土召蛆（`MaggotEntity`，Monster）同样走 `MOB_SUMMONED`，**不受主世界 NATURAL 守卫覆盖**；墓碑只对玩家破坏触发，爆炸不触发也不掉落。

## 二、农场：村民、工作站、原箱与南瓜精灵着火转化

### 2.1 模板事实（锁定原件）

- 结构集 `born_in_chaos_v1:farm` → 模板 `born_in_chaos_v1:mini_ferma`，尺寸 18×10×13，群系 meadow/plains/savanna/sunflower_plains，`WORLD_SURFACE` + `beard_thin`。
- 实体：`minecraft:villager`×1（profession=`farmer`，type=`plains`，level=1）+ `born_in_chaos_v1:pumpkin_spirit`×1。
- 工作站：`minecraft:composter`×1（农夫 POI）。
- 原箱：`LootTable=minecraft:chests/farm_drop`，**非预装**（`chestPrefilled=0`）。`farm_drop` 22 个条目（小麦/苹果/金苹果/种子/胡萝卜/土豆/南瓜派/皮革/面包/金胡萝卜/鞍/蛋/甜浆果/兔皮/甜菜/蜜脾/书/经验瓶/向日葵/铁锭/铁锄/煤），3~9 掷 + 0~3 加成掷。
- 无刷怪笼、无预置敌怪。

### 2.2 南瓜精灵着火转化（字节码）

`PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure.execute`（实体 tick 更新，服务端）：

1. `LevelAccessor.isClientSide()`（`m_5776_`）早退，仅服务端执行。
2. 条件门槛是 **`Entity.isOnFire()`（`m_6060_`）**——不是死亡、不是受击，是「着火」这一条。
3. 着火且服务端：`EntityType.spawn(ServerLevel, BlockPos, MobSpawnType.MOB_SUMMONED)`（`m_262496_`）召出 `born_in_chaos_v1:seared_spirit_not_despawn`，再按原实体朝向设 YRot/YBodyRot/YHeadRot/XRot。
4. 随后 **无条件** `Entity.discard()`（`m_146870_`）移除原南瓜精灵——`discard` 不在 `if (spawned != null)` 分支内。
5. 最后播放 `item.trident.thunder` 音效、服务端落点粒子。

**调用顺序**：先 spawn、后 discard（脚本用指令偏移断言 `spawn` 偏移 < `discard` 偏移）。**没有单独的 `addFreshEntity`**——焦灵入列由 `EntityType.spawn()` 内部完成（`spawn()` 内部 create + `addFreshEntityWithPassengers`）。

### 2.3 关键判断：主世界刷怪限制不覆盖转化路径

桥接 `OverworldSpawnGuard` 只挂 `MobSpawnEvent.PositionCheck`（`LOWEST`），且 `OverworldSpawnPolicy` 只在「`overworld` ∧ `NATURAL` ∧ 敌对 ∧ 非 minecraft 命名空间」时拒绝。

- 转化走 `MobSpawnType.MOB_SUMMONED`，不是 `NATURAL` → 策略直接放行。
- 更根本地，`MobSpawnEvent.PositionCheck` 只在 `NaturalSpawner` 自然刷怪流水线触发；`EntityType.spawn()` 根本不触发该事件。

结论：**主世界环境刷怪守卫不覆盖南瓜精灵着火转化**。农场的南瓜精灵一旦着火，会在主世界召出持久敌对焦灵，绕过「主世界只出原版敌怪」的边界。

### 2.4 加入被拒的后果

`EntityType.spawn()` 返回 `null` 时（如区块未加载、`EntityJoinLevelEvent` 被其他模组取消、实体类型不可召），转化代码：

- 只跳过「设朝向」，随后**照常 `discard()` 原南瓜精灵**。
- 没有回滚、没有重试、没有「保留原实体」的分支。

即：**召唤被拒时原南瓜精灵照样被移除，转化落空（无焦灵、无南瓜精灵）**。这是这条路径上最值得标记的失败语义。

### 2.5 南瓜精灵本体

- `PumpkinSpiritEntity extends Animal`（友好），AI 有 `NearestAttackableTargetGoal`（目标类 `Monster`）+ `HurtByTargetGoal`（受击反击）——它是「打怪」的守卫动物，不主动攻击村民或玩家。
- 转化出的 `SearedSpiritNotDespawnEntity extends Monster`（敌对，`not_despawn` 不消散）。

## 三、墓碑：破坏、毁墓进度、腐土召蛆与掉落

### 3.1 模板事实（锁定原件）

- 19 组墓碑结构集 → 各自模板，每组 1 块墓碑方块 + 1~2 个**预装**箱子（`filled≥1`）。
- 18 组含腐土，例外 `grave_tem_187`（0 腐土）。
- 3 组带友好动物：`grave_mike_and_rory`（蝾螈+蜜蜂）、`grave_nino_4416`（兔）、`grave_the_gentleman_frog`（蛙）。
- `gravecarrionexe` 另有 1 酿造台 + 2 箱（预装药水/煎剂/混沌组件等）。
- 固定物品样例：`grave_2003wise`（暗金属/尸体蛆/啮骨/梦魇爪/混沌种子/凋灵骷髅头等）、`grave_tem_187`（金甲/金剑/下界合金碎片/蜂蜜瓶/发光浆果等）。

### 3.2 毁墓进度（GraveDestroyerProcedure，字节码）

墓碑方块**只覆写 `onDestroyedByPlayer`**（无 `onDestroyedByExplosion` 覆写）。执行：

1. `instanceof ServerPlayer` 门槛。
2. `ServerAdvancementManager.getAdvancement("born_in_chaos_v1:grave_ravager")`。
3. `AdvancementProgress.isDone()`（`m_8193_`）守卫——已完成则跳过。
4. 遍历 `getRemainingCriteria()`（`m_8219_`）逐条 `award()`（`m_135988_`）。

成就 `grave_ravager`：`task` 帧、父 `bornin_chaos`、奖励 **10 经验**、判据 `grave_ravager_0`（`minecraft:impossible` 触发，靠过程授予）。

- **无 gamemode 检查**（创造也能触发）。
- `isDone()` 守卫使**单玩家不可重复刷经验**；但不同玩家各可拿一次。
- 墓碑方块自身掉落：1:1 自身 + `survives_explosion` 条件。**无时运、无精准采集特殊处理**（精准采集不影响掉落；时运不加倍）。

### 3.3 腐土召蛆与掉落（RottenSoilPriRazrushieniiBlokaIghrokomProcedure，字节码）

腐土方块只覆写 `onDestroyedByPlayer`。执行流程（`checkGamemode` 门槛后，三个嵌套 `Math.random()<0.25`）：

| 分支 | 条件 | 结果 | 概率 |
| --- | --- | --- | --- |
| 1 | `Math.random()<0.25` | `EntityType.spawn` 召 `MAGGOT`（Monster，`MOB_SUMMONED`） | **25%** |
| 2 | 次判 `<0.25` | `ItemEntity` 掉 **ROTTEN_FLESH**（`addFreshEntity`，结果忽略） | **18.75%** |
| 3 | 三判 `<0.25` | `ItemEntity` 掉 **BONE**（`addFreshEntity`，结果忽略） | **14.0625%** |
| 4 | else | 无 | **42.1875%** |

- 门槛 `checkGamemode`（内部 `$1`）**仅 `GameType.SURVIVAL`**——创造模式不掉蛆不掉落（服务端/客户端两个分支各判一次 SURVIVAL）。
- 腐土方块自身掉落：`minecraft:dirt`（`survives_explosion`），发光 15（`getLightBlock`）。
- **尝试召唤 vs 成功入列**：召蛆用 `EntityType.spawn()`（返回 `null` 时静默不召）；两处掉落用 `ServerLevel.addFreshEntity()`（返回 `false` 被 `pop` 忽略，丢落静默丢失）。三者都是「尝试」，不是「保证入列」。

### 3.4 玩家 / 机械手 / 爆炸路径

| 路径 | 毁墓成就 | 腐土召蛆/掉落 | 墓碑/腐土方块自身掉落 |
| --- | --- | --- | --- |
| 玩家（生存）破坏 | 触发（ServerPlayer） | 触发（仅 SURVIVAL） | 墓碑自身 / 泥土 |
| 玩家（创造）破坏 | 触发（无 gamemode 检查） | **不触发**（checkGamemode） | 墓碑自身 / 泥土（创造不掉方块） |
| 爆炸 | **不触发**（无 onDestroyedByExplosion） | **不触发**（同上） | **不掉**（survives_explosion） |
| Create 机械手 | **待验**（见 §5） | **待验** | **待验** |

- 墓碑方块没有 `onDestroyedByExplosion` 覆写，爆炸破坏既不给成就、也不召蛆、也不掉墓碑（`survives_explosion` 挡住 self-drop）。

## 四、原表与最终掉落的区分

- **原表（original table）**：
  - 墓碑箱 = 模板 NBT 预装固定物品（确定性，`filled≥1`）。
  - 农场箱 = `farm_drop` 战利品表（开箱时随机掷，`filled=0`）。
  - 腐土 = 过程内的三个随机分支（蛆/腐肉/骨）。
- **最终掉落（final drops）**：
  - 墓碑方块 → 自身 1:1（非爆炸）。
  - 腐土方块 → `dirt` 1:1（非爆炸）+ 过程分支的额外蛆/腐肉/骨。
  - 成就 → `grave_ravager` + 10 经验（一次性，`isDone` 守卫）。
- 无时运加成；精准采集对墓碑掉落无意义（本身 self-drop），对腐土过程分支无影响（过程不看 `willHarvest`/工具）。

## 五、待实机项（静态无法定案，标待验）

1. **Create 机械手破坏墓碑/腐土**：机械手用 `FakePlayer`（继承 `ServerPlayer`）走 `onDestroyedByPlayer`，静态会进入 `GraveDestroyerProcedure` 的 ServerPlayer 分支与腐土的 checkGamemode，但假玩家成就不持久、是否真正经此钩子由 Create 实现决定——**待验**。
2. **`EntityJoinLevelEvent` 取消 / 区块未加载时 `EntityType.spawn()` 返回 null 的实际表现**：转化落空、掉落丢失是否与静态一致——**待验**。
3. **腐土召蛆在主世界的实际生成密度**：Maggot 为 Monster，虽不占自然名额，实际行为/攻击性/密度待实机观察——**待验**。
4. **毁墓成就跨玩家、跨重载持久化**：静态 `isDone` 守卫正确，实机重载后是否仍算已完成——**待验**。
5. **墓碑预装箱重进不刷新**：结构内预装，静态确认，实机重进/重载后宝箱内容是否保持——**待验**。

## 六、核查与复跑

环境：`JAVA_HOME=D:\Tools\jdk-17`、`MOZU_MODS_DIR=/c/mods`（锁定 mods 目录）。在仓库根目录运行：

```text
node work/l13/farm-grave-review/audit-farm-grave.cjs --write     # 重建证据（仅本目录）
node work/l13/farm-grave-review/audit-farm-grave.cjs             # 与已提交 JSON 逐字段比对
node --test work/l13/farm-grave-review/audit-farm-grave.test.cjs # 反例测试
```

- 反例测试 18 项全部通过、0 失败、0 跳过（含 5 项纯逻辑反例 + 13 项 jar 事实核对）。
- 纯逻辑反例覆盖：主世界守卫「NATURAL 才拒、MOB_SUMMONED 放行」、腐土嵌套三判概率重算、召蛆 vs 掉落区分、毁墓只对玩家/爆炸不触发。
- jar 事实核对覆盖：BiC 原件 SHA-256、scan 确定性、农场/墓碑事实、转化调用顺序与失败语义、实体继承、成就与掉落表内容、模板指纹（与 `structure-migration-review.json` 逐 SHA-256 一致）。

**未启动游戏、未安装、未修改桥接或任何既有审查产物。** 本轮仅新增 `work/l13/farm-grave-review/` 下的四份文件。
