# Born in Chaos 1.7.5 马戏商队离线兼容审查

2026-12-16 · Minecraft 1.20.1 / Forge 47.4.10 / Dimensional Doors 5.4.4

**结论**　保留一级固定验收门 `bic_caravan_i` 作为原样对照，暂不据此放行正式池。模板中的常驻小丑存有 35 点生命，基础上限为 60，第一次受击就有机会强化周围怪物。默认口袋的固定时间会阻断已查到的白昼自燃路径。两个原箱以外还有预装物品和击杀掉落，低级奖励需要分别核对。此次只更新审查和反例，未修改玩法。

## 1. 三个结构集，一个模板

按 BiC 原件的 `worldgen/structure_set` → `structure` → `template_pool` 逐个追踪。下表前缀均为 `born_in_chaos_v1:clown_caravan_`，间距与最小间隔为 `random_spread` 的区块参数，不能直接换算成门的刷新率。

| 结构集、结构和起始池后缀 | biomes 原值 | spacing | separation | salt |
|---|---|---:|---:|---:|
| plains | `plains` | 120 | 8 | 809257424 |
| savanna | `#is_savanna` | 90 | 10 | 966731024 |
| taiga | `#is_taiga` | 80 | 8 | 1703928760 |

各集只有一个权重 1 的拼图结构，采用 `WORLD_SURFACE` 和 `beard_thin`，无结构刷怪覆盖。各池仅有一个权重 1 的刚性模板 `born_in_chaos_v1:clown_caravan`，处理器忽略结构方块。模板为 31×11×32，未见刷怪笼、拼图、结构或命令方块。不同地形下的最终落位仍需验证。验收门走 plains，不应把三个别名算作三张不同地图。

| 模板内对象 | 相对坐标 x,y,z | NBT 核对 |
|---|---|---|
| 常驻小丑 | 4,3,12 | `zombie_clown_not_despawn`，Health 35，未写入最大生命覆盖，持久化，空手空甲 |
| 两匹僵尸马 | 7,1,7 及 7,1,5 | 各 15 血，未驯服，无鞍，PersistenceRequired 为 0 |
| 熊猫 | 24,3,15 | 20 血，主基因 normal，隐性 brown |
| 展示框 | 6,4,11 | 铁斧一把，Damage 0，Facing 3，ItemRotation 5，Fixed 0，ItemDropChance 1 |

五个实体均无乘客和拴绳记录。只有四个生物带 `forge:spawn_type=SPAWN_EGG`，这是模板保存的字段，无法证明本次入场由刷怪蛋触发。展示框的实际掉落还受游戏规则等影响。

## 2. 受击、攻击与死亡

| 原件属性或回调 | 常驻 ZombieClownNotDespawnEntity | 普通 ZombieClownEntity |
|---|---|---|
| 基础生命上限 / 攻击 / 经验字段 | 60 / 5 / 20 | 35 / 3 / 12 |
| 持久化与远离消失 | 构造器要求持久化，拒绝远离消失 | 未见相同构造调用或消失覆盖 |
| 自然生成与死亡 | 无普通变体的自然谓词和 die 覆盖，额外尝试掉腐肉 | 有自然谓词及死亡进度回调，无额外腐肉覆盖 |

两者均为亡灵，移速 0.21、护甲 4、追踪范围 25、击退抗性 0.5、攻击击退 0.4、步高 0.6。常驻变体的行为选择器依次为近战（优先级 1，速度参数 1.1）、限制日晒寻路（4）、闲逛（5）、环顾（6）。目标选择器单独处理玩家（2）、受击反击（3）、村民（7）。

**受击前触发。** 两个变体的 `hurt` 先调 `ZombieClownPriRanieniiSushchnostiProcedure`，再检查伤害来源，最后才可能调用父类。服务端当前生命 **≤ 上限 − 10**、未着火且无 `STIMULATION` 时尝试给予自身 20 刻 `STIMULATINGSURGE`。常驻变体基础阈值是 50，若按模板读入 35/60，首次命中前就已满足血量条件。直接来源为投掷药水、区域效果云或伤害类型为溺水时，后续伤害分支返回 false。前置回调仍可能运行，不能推及所有药水效果免疫。

**范围强化。** `StimulatingsurgeMobEffect` 的属性添加回调按中心向各轴扩展 3.5 格查询 AABB，对其中的 `Monster` 尝试给予 400 刻 `STIMULATION`。这里未见队伍、口袋身份或排除自身判断。效果等级 0 对移动速度与攻击速度各配置 0.25 的 `MULTIPLY_BASE`，施加时尝试移除缓慢。怪物实际攻击间隔还取决于 AI。应观察自身与附近怪物，不能只看 20 刻前置状态。

**主动攻击。** `ZombieclownatacProcedure` 监听 LivingAttackEvent，从伤害源读取攻击者，两个变体均命中。受害者为玩家、Monster 或 Mob，未格挡且未带同效果时，服务端尝试给予 220 刻 `INTOXICATION`。施加回调另尝试给予失明 30 刻（放大值 0）、中毒 60 刻（1）及反胃（读取状态持续时间，缺失回退 0，放大值 4）。命中事件、实际扣血和最终附效需分开观察。

**死亡链。** 两者的死亡计数到 20 时走移除、经验及死亡过程。启用 `MAGGOTS_APPEARANCE` 时做一次小于 0.25 的判定，命中后执行三处 `MOB_SUMMONED` 蛆虫生成尝试。桥接 `InstanceSpawnGuard.summon` 在服务端地牢、非读档、可识别召唤和归属、名册覆盖时才进入 `PocketPopulation.limit`。实际进场数可能少于三只。普通变体的 die 回调尝试给满足条件的服务端击杀玩家授予 `lifeturnedouttobeacomedy`，该进度为 impossible 触发器，奖励 5 经验。常驻变体没有这条专用回调。

## 3. 昼夜与其他生成路径

- 两个变体的 baseTick 均调用 `DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure`。先检查上方一格 `canSeeSkyFromBelowWater`，再检查白昼、无雨无雷、未处于水雨或气泡柱、未着火及服务端，才点燃 5 秒。该过程的湿身熄火也在天空检查内。常驻变体限制日晒的寻路目标另受白昼、头部空槽、地面寻路和晴天条件约束。不能从 Mob 定义了 `isSunBurnTick` 推断另有自动点燃。
- DD 原始 `dungeon_pockets` 使用 `dimdoors:pocket`，仓库增高测试包改用 `expedition_bridge:tall_exploration`。两者均有天光且 `fixed_time=6000`。Forge 原件 `Level.isDay` 遇到固定时间就返回 false。按这两份定义不能把日晒当作一级平衡手段，实际加载包或其他模组可改变结果。
- 普通小丑的 `forge:add_spawns` 权重 8、每组 1。自然谓词另查 `ZOMBIECLOWNSPAWN`，上方通过天空判断时本地亮度上限 4，否则上限 0。排除 deep_dark、mushroom_fields，要求主世界或 Terralith 群系标签，实际 Level / WorldGenLevel 分支还要匹配主世界维度键。此路径不能解释模板里的常驻变体。
- `SpawnStructuresClownCartItem.useOn` 有独立放置路径，服务端请求同一模板且不忽略实体，放置返回值被弹出，另有主手物品 25 刻冷却调用。这两个方法未见直接 shrink。生存来源、上游使用限制和实际成功率另查，不能据此认定玩家可无限复制，也不能把重新放置当作重入同一实例。

## 4. 奖励核算与上线条件

1. 原箱在 `4,3,11` 和 `23,1,8`，均指向 `minecraft:chests/shater`，模板未写入 Items。原表单池 32 项，基础权重合计 **667**。基础抽取 3～6 次，附加次数按 `floor(bonus_rolls × luck)` 计算，bonus_rolls 范围 0～2。零幸运无此加成。相对权重不能当整箱概率，也未包含其他模组注入。
2. 候选条目包括 `pieceofdarkmetal` 7、`monster_skin` 17、`dark_upgrade` 4、`transmuting_elixir` 1、`intoxicating_decoction` 45、`intoxicating_dagger` 1。最后一项附魔等级参数 25～35，允许宝藏附魔，未保证抽中。全表见 [证据](caravan-review.json)。
3. 另有 17 个预装桶及 2 个酿造台。桶 `10,1,9` 含 shattered_skull ×1、fused_bone ×4、拴绳 ×1 和骨头、骨粉。台 `6,4,18` 含 intoxicating_decoction ×1、粗制药水 ×1，台 `7,4,18` 含 stimulating_decoction ×1、粗制药水 ×2。
4. 两个小丑实体掉落表的池相同，随机序列键不同。第一池一次，腐肉 2～4。第二池 1～2 次，依次为 intoxicating_decoction（权重 100，1～2）、intoxicating_dagger（1，1）、毒马铃薯（9，1）、stimulating_decoction（60，1～2）。常驻变体的额外腐肉调用单列。
5. `BicPilot`、`CaravanLayout`、`CaravanProbe`、`CaravanRoute` 的源码约束覆盖固定目标、五个实体位、两个未开箱表键及路线目标。该检查无法证明实体落位、奖励不刷新或二次进入行为。

**建议**　保留全图跨等级方向。正式 I 级优先解决常驻小丑与群体强化的威胁，II～V 级把预置战斗、召唤和补刷一起计入强度。暗金属片和怪物皮已有加工或装备用途，不能据此直接判作受限材料。分别核对原箱、预装物品、展示框、实体掉落和外部注入。命中受限清单的中期必需材料仍限 III+ 或金门，I／II 级不设例外。未验证前保留固定门，不开放正式池。

## 5. 复核与待验

仓库根目录设置 `MOZU_BIC_JAR` 为清单对应原件。DD 取同目录清单文件或 `MOZU_DD_JAR`，Forge SRG 取本机项目缓存或 `MOZU_FORGE_SRG_JAR`，使用 JDK 17 的 javap。

```sh
node work/l13/caravan-review/audit-caravan.cjs
node --test work/l13/caravan-review/audit-caravan.test.cjs
```

[审查脚本](audit-caravan.cjs) 仅在明确传入 `--write` 时重建本目录证据。[回归测试](audit-caravan.test.cjs) 包括调换坐标轴、错误目标、临界值、遗漏召唤调用、篡改固定时间与幸运乘数等反例。缺件跳过不算通过。

下次合测在隔离世界用新实例核对小丑初始生命、受击强化及攻击附效，分开记录死亡规则、抽签和真实进场。复核两匹马、熊猫、展示框、原箱及预装物品，取走样物后重入、重启和双人复查，再检查安全返回、放置耗时与失败恢复。未启动游戏，未验收上述行为。
