# Born in Chaos 1.7.5 瞭望塔离线兼容审查

2026-12-16 · Minecraft 1.20.1 / Forge 47.4.10 / Dimensional Doors 5.4.4

**结论**　瞭望塔四级工程门 `bic_lookout_iv` 保留原件对照，暂不据此放行正式池。模板里只有守门骑士和两只腐烂僵尸是持久化的，蜘蛛未持久化；门骑士在四级放行后可能在玩家登塔前把守门处当据点，并在受击时自施抗性 III。默认口袋固定时间 6000 使 `isDay` 恒为 false，腐烂僵尸的日照自燃与不安之魂的白昼消失都不会触发，白昼不再是这四只常驻/刷怪笼怪物的减伤手段。五箱里 `basic_chest` 与 `chest_level_1` 合计权重 608/640，顶层 `chest_level_1` 箱含钻石、金苹果与宝藏附魔铁器，需按四级门槛与跨等级清单核对越级。此次只更新审查和反例，未修改玩法。

## 1. 两个结构集，一个共享模板

按 BiC 原件的 `worldgen/structure_set` → `structure` → `template_pool` 逐层追踪。下表前缀均为 `born_in_chaos_v1:observation_tower_`，间距与最小间隔是 `random_spread` 的区块参数，不能直接换算成门的刷新率。

| 结构集 | biomes 原值 | spacing | separation | salt |
| --- | --- | ---: | ---: | ---: |
| forest | `#is_forest` | 65 | 12 | 1528432837 |
| plains | `plains` | 200 | 12 | 1237288945 |

两个结构都是权重 1 的拼图结构，`WORLD_SURFACE`、`beard_thin`、空 `spawn_overrides`。两个模板池都只有一个权重 1 的刚性模板 `born_in_chaos_v1:lookout_tower`，处理器仅 `minecraft:block_ignore` 忽略 `minecraft:structure_block`。模板为 13×48×13、157 个调色板方块、4426 个方块。验收门走 plains，不应把两个别名算作两张不同地图，也不能据此屏蔽森林版的自然生成。

| 模板内对象 | 相对坐标 x,y,z | NBT 核对 |
| --- | --- | --- |
| 守门骑士 `door_knight_not_despawn` | 6,1,8 | Health 30，PersistenceRequired 1，空手空甲 |
| 腐烂僵尸 `decaying_zombie_not_despawn` | 6,25,2 与 4,25,9 | 各 Health 30，PersistenceRequired 1，空手空甲 |
| 蜘蛛 `minecraft:spider` | 9,29,10 | Health 16，**PersistenceRequired 0**，未持久化 |

四个实体均无 `forge:spawn_type`、无乘客、无拴绳。模板没有展示框，也没有酿造台。蜘蛛未持久化意味着它在玩家远离或区块卸载重载后可能消失，与另外三只常驻怪不同。

## 2. 五箱、八桶与三笼

五只箱子只写战利品表、未写 `Items`（未开箱）：

| 坐标 | 战利品表 |
| --- | --- |
| 4,1,3 / 4,14,8 / 9,25,2 / 4,34,5 | `minecraft:chests/basic_chest` |
| 5,25,10 | `minecraft:chests/chest_level_1` |

八只有货木桶只装种子、苹果、土豆、胡萝卜，无金属或成长材料（另有若干空桶）。三处刷怪笼的公共参数一致：`Delay 0`、`SpawnCount 4`、`MaxNearbyEntities 6`、`RequiredPlayerRange 16`、`SpawnRange 4`、`MinSpawnDelay 200`、`MaxSpawnDelay 800`。

| 坐标 | 当前实体 | 后续候选 |
| --- | --- | --- |
| 4,10,4 | `restless_spirit`（不安之魂） | 空 |
| 10,25,3 | `minecraft:spider` | `minecraft:spider` |
| 3,31,6 | `restless_spirit` | `minecraft:vex`（恼鬼，唯一候选） |

已有[建筑刷怪审查](../structure-spawn-review/REPORT.md)复核过这 12 个原笼的 Forge/神化执行流程，本审查只补缺口：上下两笼的不安之魂被自身放置谓词拒绝，顶层重置候选恼鬼需验光，中层蜘蛛需验暗。不重复全量刷怪笼审查，仅引用其结论。

## 3. 常驻怪与刷怪笼怪的真实行为

### 3.1 守门骑士（`door_knight_not_despawn`）

两个变体属性一致：移速 0.21、生命 30、护甲 7、攻击 6、追踪 27、击退抗性 0.3、攻击击退 0.5。亡灵（`MobType.UNDEAD`），目标选择玩家/村民/铁傀儡，带拆门目标（`BreakDoorGoal`）。

- **持久化**　常驻变体 `removeWhenFarAway` 返回 false，普通变体无此覆盖但有自然生成谓词。
- **死亡掉落**　先走父类，再额外掉一块腐肉。掉落表第二池：铁锭 0~2（权重 100）、暗金属片 2~3（**权重 25**）、桶（40）、网门（11）、干草叉（15）、胡萝卜（60）。**常驻变体不受抢夺附魔**；普通门骑士的暗金属片为 1~3 权重 20 且带抢夺，两者掉落表不同，需实机确认。
- **受击**　`hurt` 先调 `ZombieswithDoorKoghdaSushchnostRanienaProcedure`，再对溺水来源返回 false。该过程在来源是门骑士、目标是玩家/怪物、未着火、生命 ≥ 5、未卡墙、脚下非岩浆时，给自身 20 刻抗性 III 加 10 刻迟缓 II，并写计分板 `bloc`。`LivingAttackEvent` 处理器（`ZombieswithDoorPriObnovlieniiTaktaSushchnostiProcedure`）在抗性在身且计分板命中时复位并播放 block 动画。这是“受击格挡”式的防御反应，不是召唤。
- **逐刻**　`baseTick` 只刷新碰撞箱，**没有日照自燃**。
- **死亡**　死亡时刻 30 刻才走 `DoorKnightDeathTimeIsReachedProcedure`：`MAGGOTS_APPEARANCE` 游戏规则开启且单次随机 < 0.2 时，做两处 `MOB_SUMMONED` 蝇蛆生成尝试。蝇蛆在桥接受管子体清单（`PocketPopulation.CHILDREN`）内，会走 `InstanceSpawnGuard.summon` 的额度限制；实际进场数可能少于两只。

### 3.2 腐烂僵尸（`decaying_zombie_not_despawn`）

常驻变体生命 30，普通变体生命 **25**（其余属性一致：移速 0.2、护甲 0.5、攻击 4、追踪 35、攻击击退 0.1）。亡灵，常驻变体持久化，普通变体无覆盖。

- **受击**　只对溺水来源返回 false，无受击过程。
- **逐刻**　`baseTick` 调 `DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure`，三段逻辑：
  1. 生命 ≤ 5 时，以 `MOB_SUMMONED` 生成 `decrepit_skeleton`（衰朽骷髅），丢弃本体，掉落两块腐肉；
  2. 露天 + 白昼 + 晴天才点燃 5 秒，湿身熄火；
  3. `INFESTATION_OF_FLIES` 效果剩余 ≤ 20 刻时，以 `MOB_SUMMONED` 生成 `swarmer`（成群的蛆），丢弃本体。
- **死亡**　死亡时刻 20 刻，无额外死亡过程。**没有自定义掉落表**（死亡不掉东西，转化才掉两块腐肉）。
- **阈值语义**　转化在生命 ≤ 5 时触发。致死一击直接死亡、不转化；只有把生命打到 1~5 且当刻存活，下一刻才转化。转化产物与蝇蛆侵染都是 `MOB_SUMMONED`，且**不在**桥接受管子体清单，走原生加入，不受桥接召唤额度约束。

### 3.3 不安之魂（`restless_spirit`，仅刷怪笼）

无 `not_despawn` 变体。生命 24、护甲 0、攻击 2、追踪 34、击退抗性 1.0、飞行速度 0.3。`MobType.UNDEFINED`（非亡灵），飞行、每刻强制无重力。受击免疫：投掷药水、区域效果云、坠落、溺水、凋零、凋零头颅。

- **逐刻**　`baseTick` 调 `SpiritGonProcedure`：`DISAPPEARANCEOFSPIRITSUNDERTHESUN` 游戏规则开启且露天 + 白昼 + 晴天时，**直接丢弃本体**并放暗烟粒子，不点燃。存在同名 `RestlessSpiritPriObnovlieniiTaktaSushchnostiProcedure`（日照点燃版），但实体类未引用它，属于未接线过程。
- **掉落**　链（权重 25）+ 幽体精华 `ethereal_spirit`（权重 100），抽取 1~2 次。
- **自然生成谓词**　`RESTLESSSPIRITSPAWN`，露天且亮度 ≤ 4 或封闭且亮度 ≤ 0，排除 deep_dark、mushroom_fields；主世界分支查 `minecraft:is_overworld` 或 `terralith:all_terralith_biomes`，非主世界分支查 `soul_sand_valley`。

### 3.4 蜘蛛与恼鬼

蜘蛛是原版实体，生命 16（模板读入值即满血），未持久化，昼暗主动。恼鬼是原版飞行实体，生命 14，无掉落。两者行为沿用原版，无需核对变体。

## 4. 默认口袋环境下哪些机制不生效

DD 口袋 `dimdoors:dungeon_pockets` 使用 `dimdoors:pocket` 维度类型：`fixed_time 6000`、`has_skylight true`、`natural false`、`monster_spawn_block_light_limit 0`，群系固定为 `dimdoors:dangerous_black_void`。Forge 的 `Level.isDay` 在固定时间维度直接返回 false（先查 `hasFixedTime`）。

因此：

1. **腐烂僵尸的日照自燃不触发**　逐刻点燃分支要求 `isDay`，在口袋内恒 false。
2. **不安之魂的白昼消失不触发**　`SpiritGonProcedure` 的丢弃分支同样要求 `isDay`。
3. **守门骑士本就没有日照逻辑**　无影响。
4. **上下两笼不安之魂的放置谓词被群系拒绝**　非主世界分支要求灵魂沙峡谷，`dangerous_black_void` 不符合；顶层恼鬼与中层蜘蛛还需验光。

结论：在默认口袋里，白昼不是这四只常驻/刷怪笼怪物的减伤手段；不安之魂一旦被其他路径放入会成为不消失的常驻威胁。这些是**静态推断**，实际是否生效还要看安装包是否覆盖了口袋维度定义、是否另有模组改判。

## 5. 生成尝试与真实入场的区分

| 来源 | 生成类型 | 桥接处理 | 真实入场依据 |
| --- | --- | --- | --- |
| 模板预置实体（门骑士、腐烂僵尸、蜘蛛） | 结构放置 | 只核对种类/位置/数量，不控制入场 | 首放即写世界；蜘蛛未持久化 |
| 刷怪笼（不安之魂、蜘蛛、恼鬼） | `SPAWNER` | 桥接按原笼适配地理判断，之后仍交 Forge | `ADDED_INSIDE` 同刻同对象 |
| 门骑士死亡蝇蛆 | `MOB_SUMMONED` | 在受管子体清单，走额度限制 | 实际加入数 ≤ 2 |
| 腐烂僵尸转衰朽骷髅 | `MOB_SUMMONED` | 不在受管子体清单，走原生加入 | 转化当刻写入，未计额度 |
| 腐烂僵尸转成群的蛆 | `MOB_SUMMONED` | 不在受管子体清单，走原生加入 | 同上 |

门骑士的蝇蛆召唤受游戏规则、单次概率、实体生成和桥接额度四重约束，真实进场数可能少于两只；腐烂僵尸的两种转化不受桥接额度约束，但自身受生命阈值或效果持续时间约束。区分“生成尝试”和“真实入场”不能只看模板写了什么。

## 6. 奖励核算与上线条件

1. `basic_chest` 一池 25 项，权重合计 **608**，基础抽取 3~6 次，附加次数 `floor(bonus_rolls × luck)`，bonus_rolls 0~3。零幸运无加成。候选含暗金属片（权重 7）、暗升级（1）、铁锭（40）、金锭（25）、命名牌（1）等。
2. `chest_level_1` 一池 25 项，权重合计 **640**，基础抽取 4~8 次，bonus_rolls 1~3。候选含暗金属片（20）、怪物皮（7）、暗升级（5）、碎裂颅骨（10）、混沌之种（5）、钻石（4）、金苹果（3），以及三把宝藏附魔铁器（附魔等级 10~20）。
3. 顶层 `chest_level_1` 箱（5,25,10）是奖励最重的一箱，与四只 `basic_chest` 箱分属不同层级。相对权重不能当整箱概率，也不含其他模组注入。
4. 守门骑士击杀掉落暗金属片 2~3（权重 25/251），幽体精华来自不安之魂掉落表，木桶只有种子与食物。成长材料的“越级”要按**箱表、预装容器、展示框（本塔无）、实体掉落**分别核算，不能只盯箱子。

**建议**　保留全图跨等级方向。瞭望塔固定四级门，顶层 `chest_level_1` 的钻石、金苹果、宝藏附魔铁器、混沌之种应与四级定位对齐；底层四只 `basic_chest` 只含暗金属片/暗升级这类低级成长材料，风险可控。守门骑士的暗金属片掉落（2~3、不受抢夺）与顶箱内容需在四级实机结论后一并核对，避免 III 级以下通过其他门变相获取。命中受限清单的中期必需材料仍限 III+ 或金门，低级池不设例外。未验证前保留固定门，不开放正式池。

## 7. 复核与待验

仓库根目录设置 `MOZU_BIC_JAR` 为清单对应原件，Forge SRG 取本机项目缓存或 `MOZU_FORGE_SRG_JAR`，DD 取同目录清单文件或 `MOZU_DD_JAR`，使用 JDK 17 的 javap。

```sh
node work/l13/lookout-review/audit-lookout.cjs
node --test work/l13/lookout-review/audit-lookout.test.cjs
```

[审查脚本](audit-lookout.cjs) 仅在明确传入 `--write` 时重建本目录证据。[回归测试](audit-lookout.test.cjs) 66 项，覆盖：坐标换轴（实体/箱子/刷怪笼）、错误变体（门骑士/腐烂僵尸/洞穴蜘蛛）、持久化与血量篡改、刷怪笼当前实体与候选错配、箱子战利品表错配、箱子/木桶/展示框/刷怪笼增删、战利品权重与抽取次数变化、掉落表抢夺附魔变化，以及字节码层的阈值/目标/免疫分支/召唤类型/燃烧时长/固定时间/幸运乘数反例。缺件跳过不算通过，本机未跳过任何用例。

**静态事实**　结构链、模板实体与容器、三种怪物的属性/持久化/受击/逐刻/死亡/掉落、刷怪笼参数、战利品表权重与抽取次数、默认口袋维度类型与群系、桥接只读检查内容。

**推断**　默认口袋下白昼相关机制不触发；不安之魂被群系谓词拒绝；蜘蛛未持久化会远离消失；腐烂僵尸转化只在生命 1~5 时触发。

**待实机项**　固定门放置与登塔路线、蜘蛛实际远离消失、腐烂僵尸转化与蝇蛆侵染实际入场、三笼实际激活/亮度/事件改判/最终加入、五箱取用与重入重启不刷新、守门骑士受击格挡与死亡蝇蛆召唤、跨级材料清单核对。未启动游戏，未验收上述行为。
