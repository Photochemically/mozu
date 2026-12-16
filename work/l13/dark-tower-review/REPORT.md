# Born in Chaos 1.7.5 黑暗塔离线兼容审查

2026-12-16 · Minecraft 1.20.1 / Forge 47.4.10 / Dimensional Doors 5.4.4

**结论**　黑暗塔五级验收门 `bic_dark_tower_v` 保留原件对照，暂不据此放行正式池。模板里高阶唤骨者（`supreme_bonescaller_not_despawn`，65 血）与两只普通唤骨者、一只骷髅鞭打者持久化，蜘蛛/僵尸/流浪者/洞穴蜘蛛不持久化。首领第一阶段免疫箭与三叉戟，第二阶段不再免疫，远程打法只在换形后生效。原生转阶段过程在生成继承者失败时仍会丢弃旧体，桥接 Mixin 已改为只在继承者确认入场后才放行旧体退场，但 owner 无法解析时首领可能卡在第一阶段。八笼里只有幼年骷髅与衰朽骷髅两处 BiC 笼初始 Delay 为 0 并被桥接适配，其余六笼有原生随机初始延迟。顶层 `chest_level_3` 含暗金属堆、死亡图腾与四把附魔武器，木桶另有 3 块暗金属片，需按五级门槛核对越级。此次只更新审查和反例，未修改玩法。

## 1. 三个群系结构集，一个共享模板

按 `worldgen/structure_set` → `structure` → `template_pool` 追踪。下表前缀均为 `born_in_chaos_v1:dark_tower_`。

| 结构集 | biomes 原值 | spacing | separation | salt |
| --- | --- | ---: | ---: | ---: |
| forest | `#is_forest` | 75 | 14 | 158416380 |
| plain | `meadow`/`plains`/`snowy_plains`/`sunflower_plains` | 85 | 14 | 878827685 |
| taiga | `#is_taiga` | 75 | 10 | 593635684 |

三个结构都是权重 1 的拼图结构，`WORLD_SURFACE`、`beard_thin`、空 `spawn_overrides`，模板池都指向同一个刚性模板 `born_in_chaos_v1:dark_tower`（21×48×21、200 调色板、21168 方块），处理器仅 `minecraft:block_ignore` 忽略 `minecraft:structure_block`。验收门走 plain，不应把三个别名算作三张地图，也不能据此屏蔽森林/针叶林版的自然生成。

## 2. 十一预置实体、八笼、九箱、十四有货容器

| 模板内对象 | 相对坐标 | 血量/持久化 | 备注 |
| --- | --- | --- | --- |
| 高阶唤骨者 `supreme_bonescaller_not_despawn` | 6,28,9 | 65 / 持久化 | 首领，SPAWN_EGG |
| 普通唤骨者 `bonescaller_not_despawn` | 8,23,16 与 10,22,7 | 25 / 持久化 | SPAWN_EGG |
| 骷髅鞭打者 `skeleton_thrasher_not_despawn` | 14,2,11 | 50 / 持久化 | SPAWN_EGG |
| 蜘蛛 ×2 / 洞穴蜘蛛 ×2 / 僵尸 / 流浪者 ×2 | 各层 | 16/12/20/20 / 不持久化 | 原版敌怪，流浪者带弓 |

四个原版敌怪均 `PersistenceRequired 0`，远离后消失；三个 BiC 常驻变体持久化。没有展示框。

八笼（参数一致：`SpawnCount 4`、`MaxNearbyEntities 6`、`RequiredPlayerRange 16`、`SpawnRange 4`、`MinSpawnDelay 200`、`MaxSpawnDelay 800`），但**初始 Delay 不同**：

| 坐标 | 当前实体 | 候选 | 初始 Delay |
| --- | --- | --- | ---: |
| 14,2,12 | `baby_skeleton`（幼年骷髅） | 空 | **0** |
| 6,9,8 | `decrepit_skeleton`（衰朽骷髅） | 空 | **0** |
| 13,7,6 | `zombie` | `zombie` | 87 |
| 13,12,6 | `spider` | `spider` | 310 |
| 9,13,14 | `cave_spider` | `cave_spider` | 39 |
| 12,17,6 | `stray` | `stray` | 225 |
| 6,20,10 | `vex` | `vex` | 28 |
| 10,35,11 | `spider` | `spider` | 3 |

只有两处 BiC 笼（幼年骷髅、衰朽骷髅）Delay 为 0，与 `TowerCageSite` 的 `original(…, initial)` 检查一致，这两处是桥接按原笼适配的目标；其余六笼保留原生随机初始延迟，不进入适配。这与既有[建筑刷怪审查](../structure-spawn-review/REPORT.md)一致，本审查只补 Delay 分布这一处差异。

九箱按高度依次为：`basic_chest` ×2（5,2,14 / 6,7,15）、`chest_level_1` ×3（5,12,6 箱顶有蛛网 / 10,17,4 / 14,33,11 阁楼箱）、`chest_level_2` ×2（5,22,6 / 14,22,15）、`chest_level_3` ×2（3,29,9 / 10,29,17）。十三个有货木桶装蛛网、骨头、腐肉、碎裂颅骨与**3 块暗金属片**，一个酿造台（4,23,12）两瓶药水。保留原始蛛网与阁楼，不保证所有箱子可直接步行抵达。

## 3. 首领两阶段与普通唤骨者

### 3.1 高阶唤骨者（`supreme_bonescaller`）

| 属性 | 第一阶段 `_not_despawn` | 第二阶段 `_stage_2` |
| --- | --- | --- |
| 生命 / 护甲 / 攻击 / 追踪 | 65 / 5 / 5 / 15 | 60 / 5 / 5 / 15 |
| 持久化（`removeWhenFarAway`） | false | false |
| 受击免疫 | 火焰、**箭**、坠落、仙人掌、溺水、**三叉戟** | 火焰、坠落、仙人掌、溺水 |
| 受伤召唤过程 | `BonecallerSupRanProcedure` | `BonecallProcedure` |
| 死亡回调 | 无 | `dismantledto_bones` 进度 |

两阶段都是亡灵，持久化。**第一阶段免疫箭与三叉戟（远程投射物），第二阶段不再免疫**——远程打法只在换形后生效，这是战斗平衡的关键差异，需实机确认换形前后的伤害类型变化。

- **转阶段**　`baseTick` 每刻调 `SupremeBonecallerPriObnovlieniiTaktaSushchnostiProcedure`：生命 ≤ 15 时以 `MOB_SUMMONED` 生成 `supreme_bonescaller_stage_2`（复制朝向）并丢弃旧体，播 totem 音效、放暗烟粒子。**原生过程在生成失败（返回 null）时仍会丢弃旧体**，首领直接消失、无继承者。桥接 `BonescallerPhaseMixin` 在 HEAD 拦截并 cancel，改由 `BossDefeatEvents.transition` 生成继承者（绑定 + 转移机制 + 继承朝向与目标），只在继承者确认入场后才放行旧体退场；失败保留旧体，20 刻后重试（`BossPhaseGate.RETRY_TICKS=20`）。
- **致命伤不跳阶段**　`BossDefeatEvents.preventSkippedPhase` 在 `LivingDeathEvent`（HIGHEST）拦截第一阶段致命伤，取消死亡并把生命设回 1，确保过杀不跳过换形；第二阶段死亡不再拦截。
- **最终击败**　`BossDefeatEvents.removed` 只在第二阶段以 `KILLED` 且 `isDeadOrDying` 离场时记录 `bic_dark_tower_supreme` 击败。第一阶段死亡、取消死亡、卸载、换形、丢弃都不算完成。
- **第一阶段受伤召唤**　`BonecallerSupRanProcedure`：无 `MAGIC_DEPLETION`、未着火、生命 ≤ 满血 − 5 时，自施抗性 II 140 刻 + `MAGIC_DEPLETION` 240 刻冷却，左右各召 1 只骨魔（`bone_imp_minion`，`x±2.0`），召唤前查目标位方块（可通行或雪才放行）。
- **第二阶段受伤召唤**　`BonecallProcedure`：未着火、无 `MAGIC_DEPLETION`、生命 < 满血 − 5 时，自施抗性 III 160 刻 + 力量 I 160 刻 + `MAGIC_DEPLETION` 260 刻冷却，召 3 只骨魔。

### 3.2 普通唤骨者（`bonescaller_not_despawn`）

25 血、护甲 0.5、攻击 3、追踪 16，亡灵，持久化。受击只免疫坠落与溺水，无死亡回调。受伤召唤走 `BonescallerKoghdaSushchnostRanienaProcedure`：生命 ≤ 满血 − 2（损失 2 点就触发，比首领更容易），自施抗性 I 100 刻 + `MAGIC_DEPLETION` 160 刻冷却，召 2 只幼年骷髅仆从（`baby_skeleton_minion`）。

三个受伤过程的阈值用不同的跳转指令（第一阶段 `ifgt` 含等于、第二阶段 `ifge` 不含等于、普通唤骨者 `ifgt` 含等于），边界上有一两点生命的差异，不影响主流程但需记录。

## 4. 子体归属与共享额度

| 仆从 | 属性 | 持久化 | 召唤方 |
| --- | --- | --- | --- |
| 骨魔仆从 `bone_imp_minion` | 20 血 / 护甲 3.5 / 攻击 3 | 不持久化 | 首领两阶段受伤 |
| 幼年骷髅仆从 `baby_skeleton_minion` | 10 血 / 护甲 1 / 攻击 2 | 不持久化 | 普通唤骨者受伤 |

两个仆从都无 `removeWhenFarAway` 覆盖，远离后消失，是临时战斗召唤物。桥接 `TowerSummons.decide` 只允许：`bonescaller_not_despawn → baby_skeleton_minion`、`supreme_bonescaller_not_despawn / supreme_bonescaller_stage_2 → bone_imp_minion`，且要求同一实例、同袋、父子匹配，越界/未加载/碰撞则拒绝（不另找落点）。笼生 `baby_skeleton`（不同 ID）与转阶段继承者都不占召唤额度。`PocketPopulation.CHILDREN` 只含 `bone_imp_minion` 与 `maggot`，`baby_skeleton_minion` 仅塔内（`managedChild(id, true)` 扩展）。

## 5. 与桥接实现对照的遗漏与可能误判

1. **原生 spawn 失败仍丢弃旧体**（已修正）　桥接 Mixin 拦截后只在继承者确认入场才 discard，失败保留旧体重试。这是对原生 bug 的修正，但需实机确认 spawn 失败路径确实保留旧体而非卡死。
2. **owner 无法解析时卡死**　`BossDefeatEvents.transition` 在 `owner(...)==null` 时返回 true（cancel 原生换形）但不生成继承者，也不丢弃旧体——首领生命 ≤ 15 但永远不转阶段。目录缺失、金门归属或记录损坏都会触发，需实机覆盖。
3. **已死实体分支**　`transition` 在 `!mob.isAlive()` 时返回 true 且不生成继承者，防御性但同样可能静默卡住。
4. **第一阶段远程免疫**　桥接不改变免疫，但远程打法在换形前无效、换形后有效，这是原生设计而非桥接行为，需实机区分。
5. **受伤召唤冷却由原生效果管理**　桥接只重定向 `EntityType.spawn`，`MAGIC_DEPLETION` 冷却、阈值、抗性/力量自施都由原生过程执行，桥接不改。
6. **仆从不持久化**　卸载不释放受管名额（`PocketPopulation` 只在加载时计数、`EntityLeaveLevelEvent` 移除），卸载重载后仆从消失、名额按实例重新累计。

## 6. 奖励分布与跨等级越级风险

| 战利品表 | 数量 | 权重合计 | 抽取 | 高风险条目 |
| --- | --- | ---: | --- | --- |
| `basic_chest` | 2 | 608 | 3~6 + floor(bonus×luck) | 暗金属片 w7、暗升级 w1 |
| `chest_level_1` | 3 | 640 | 4~8 | 暗金属片 w20、怪物皮 w7、钻石 w4、金苹果 w3、宝藏附魔铁器 |
| `chest_level_2` | 2 | 405 | 5~9 | 暗金属堆 w11、混沌之种 w10、钻石 w10、附魔钻石装备、附魔金苹果 w1 |
| `chest_level_3` | 2 | 443 | 5~9 | 暗金属堆 w20、死亡图腾 w4、暗棒 w17、混沌之种 w35、四把附魔武器 |

顶层 `chest_level_3` 是最重的一档，含死亡图腾、暗棒与梦魇镰刀/大死神斧/黑暗仪式匕首/碎颅锤四把附魔武器。木桶另有 3 块暗金属片、1 块碎裂颅骨。相对权重不能当整箱概率，也不含其他模组注入。

**建议**　黑暗塔固定五级门，顶层 `chest_level_3` 与首领击杀的成长材料应与五级定位对齐；底层 `basic_chest` 只含暗金属片/暗升级，风险可控，但 `chest_level_2` 已含附魔钻石装备与附魔金苹果，需按跨等级清单核对是否对 IV 级及以下构成越级。命中受限清单的中期必需材料仍限 III+ 或金门，低级池不设例外。未验证前保留固定门，不开放正式池。

## 7. 复核与待验

仓库根目录设置 `MOZU_BIC_JAR` 为清单对应原件，Forge SRG 取本机项目缓存或 `MOZU_FORGE_SRG_JAR`，DD 取同目录清单文件或 `MOZU_DD_JAR`，使用 JDK 17 的 javap。

```sh
node work/l13/dark-tower-review/audit-dark-tower.cjs
node --test work/l13/dark-tower-review/audit-dark-tower.test.cjs
```

[审查脚本](audit-dark-tower.cjs) 仅在明确传入 `--write` 时重建本目录证据。[回归测试](audit-dark-tower.test.cjs) 59 项，覆盖：坐标换轴（首领/唤骨者/箱子/刷怪笼）、错误变体（首领换普通版/换第二阶段、普通唤骨者换普通版、蜘蛛换洞穴蜘蛛）、持久化与血量篡改、刷怪笼当前实体/候选/Delay 错配、箱子战利品表错配、木桶/酿造台/刷怪笼增删、战利品权重与抽取次数变化，以及字节码层的阈值/免疫分支/召唤目标/召唤数量/冷却/抗性/固定时间/幸运乘数反例。缺件跳过不算通过，本机未跳过任何用例。

**静态事实**　结构链、模板实体与容器、八笼 Delay 分布、首领两阶段属性与免疫差异、三个受伤召唤过程的阈值/冷却/自施效果/召唤数、转阶段阈值 15 与继承者、第二阶段死亡进度、四套战利品表权重、桥接只读检查内容。

**推断**　默认口袋固定时间 6000 使 `isDay` 恒 false（这些亡灵本就没有日照自燃路径，无影响）；仆从远离消失；第一阶段远程免疫、第二阶段易伤；转阶段 spawn 失败由桥接保留旧体重试。

**待实机项**　固定门放置与登塔路线、转阶段 spawn 失败重试与 owner 缺失卡死、第一阶段远程免疫与第二阶段易伤、受伤召唤实际入场/冷却/子体额度、两处 BiC 笼与其余六笼实际激活、九箱取用与重入重启不刷新、首领重载与一次性掉落、多人及崩溃窗口。未启动游戏，未验收上述行为。
