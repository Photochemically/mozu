# 五级地牢怪物生态

2026-12-12 复审修订。只完成离线验证，未安装、未进游戏。正式候选池和自然入口均关闭。旧的 645 项构建仅是历史记录，当前构建见 [复验回执](audit/ecosystem-corrections-build.json)。

## 首次遭遇

- 同图各级可有不同预算。只有被过滤的模板 NPC 提供替代站位。原生房间、普通刷怪笼和结构预置敌人保持各自来源。既有敌人按近战成本预扣，缺近战取最低成本。总预算不足、环境不符或安全站位不足时允许少刷。
- 六类角色为 melee、ranged、mobile、control、elite、boss。角色按权重选择，角色内部从实体名单选择。两个抽取各用独立的确定性随机流。抽取顺序固定。同一存档已经生成的小队不重抽。角色环境可选 default、water、void、interior。环境限制由地图作者显式声明。
- 生产地图仍不写预算。普通 1:1 替代保留僵尸、骷髅。新预算的读取、选择和落位检查角色及许可。旧选择保留原始实体 ID 以便恢复已建存档。未生成的旧选择若包含已隔离的实体，拒绝新建并走原有失败处理，不替换为别的阵容。
- BiC 1.7.5 复核了 13 种实体及其调用程序，详见[逐项证据](audit/monster-ecosystem-review.json)。现有 7 种可进入受控预算。Zombie Bruiser、Door Knight、Fallen Chaos Knight 可能派生蛆虫。Decrepit Skeleton、Bone Imp、Skeleton Thrasher 仍需验证实战表现。Supreme Bonescaller 仅限首领角色。
- 另 6 种暂不进新预算。孪生骷髅会分裂，幻影苦力怕能生成复制体，夜魇和游魂存在主动移除路径，Firelight 能直接放置火焰，Skeleton Demoman 的投射物破坏尚待核实。不删除其注册，不调整原世界掉落或其他维度的自然生成。MM 四种突变怪仍待专测。没有增加神化强化或人数乘数。

## 首领与存档

boss 角色 cap 固定为 1。绑定内容包含原入口 UUID、原生口袋编号、抽取序号、当前实体 UUID 和起始类型，随实体 Forge 数据保存。死亡归属不依赖临死时最近的门。只在最终形态确实以 KILLED 移除、生命状态为死亡且身份匹配时写入既有 DefeatedBosses 集合。取消死亡、普通移除、卸载及转阶段均不结算。保持当前存档格式。一次性奖励表由 B4 负责。

对受管 Supreme Bonescaller，1.7.5 的转阶段过程在生命值不高于 15 时由桥接接手。首阶段致命伤保留 1 点生命以进入转阶段。第二阶段继承同一实例与遭遇，保留目标及持久化标志。服务器确认新实体入场后才移除首阶段。入场被拒时原实体保留，间隔 20 刻重试。非受管个体仍执行原过程。该接点依赖锁定的 BiC 方法签名，更换版本前须重审。设置环境变量 MOZU_BIC_JAR 指向本机 BiC JAR 后运行 BonescallerPhaseContractTest 可附带核查真实字节码。实机仍需核对事件时序和两阶段重载。

## 自然补刷和数量控制

| 等级 | 自然候选 | 实例上限 |
| --- | --- | --- |
| 0 / I | 无归属区、金门、一级均为空名册 | 无自然补刷 |
| II | 僵尸、骷髅 | 10 |
| III | 加蜘蛛、洞穴蜘蛛 | 14 |
| IV | 加女巫、苦力怕 | 16 |
| V | 加末影人 | 20 |

- 原版已按群系权重 B 抽取。对有票的名册成员，以目标权重 T 除以 B，再除以所有可抽成员中最大的 T/B，得到按位置和类型确定的放行概率。普通层默认 T 等于 B，二者不再重复相乘。缺目标权重保持原节奏。此处修正的是单次候选的相对比率。光照、地形、团体规模、其他模组改票和上限仍会影响最终数量。
- 余烬 III/IV 上限 12/14，回响 IV/V 上限 16/20。门型可按字段覆盖，单类与分级限制逐键继承。默认苦力怕 4、女巫 2、末影人 2。额外的 max_summons 暂取 4，供隔离测试调校。
- 每个活跃口袋每游戏刻首次有需要时读取一次当前加载的存活 Enemy。按脚下位置限定在实例内，UUID 去重。同刻确认添加、离开和卸载会更新计数。两名玩家共用额度。原生判定失败、已有否决、名册拒绝或权重未放行均不触发全口袋查询。不维持区块加载，大型实例的耗时仍待实测。
- 预置怪、首发精英、首领、刷怪笼产物等敌人占用后续补刷额度。上限仅阻止继续自然补刷及两个受控召唤来源，不清理现有生物，也不会截断模板和刷怪笼。加载旧区块可能临时超过阈值。只对受管口袋中新入场、来源为 MOB_SUMMONED 的 bone_imp_minion 和 maggot 额外检查共享召唤额度。第二阶段是替换，不能被召唤上限阻断。其他召唤机制另审。
- DD 5.4.4 的 [pocket 类型](audit/pocket-height-source.json) 具有天空光，固定时间 6000，怪物方块光上限 0。上次末地来源营地内确认 8 个不同的自然入场 UUID，其中 4 个在保存的暗室中匹配。另有 10 个模板替代怪。观察时间和遮光同时变化，不能归因于单一因素。详见[原记录](DIMENSION_SPAWN_OBSERVATION.md#field-20261212)。

## 预警分流

BiC 的 WarningSoundProcedure 通过 Forge PlayerTickEvent 的 END 阶段在服务端检查 dayTime。等于 60500 和 228400 时会施加 BAD_FEELING。效果程序分别检查夜魇开关和 60500～60700 窗口、MISSIONARY_SPAWN 和 228400～228600 窗口。后者对应 minibosseswarning。该效果程序没有直接创建实体，不能据此排除其他独立生成事件。与主世界猩红门开门广播分开判读，不改原模组开关。

## 下次隔离小测

只用带[开发标记](ACCEPTANCE_FIXTURES.md)的隔离存档。先备份，确认旧苦力怕对照包未启用、正常难度、允许自然刷怪，两个正式开关保持关闭。游戏完全关闭后再按用户安排更新桥接。门下半格为已加载平地上的空气，测试者站在地面，四周留空。下面三条在同一站位执行，门之间至少 8 格且远离老门。每次记录命令回显的实例 UUID。

```text
/expedition test entrance camp_respawn ~ ~ ~4
/expedition test entrance camp_elite ~10 ~ ~4
/expedition test entrance camp_boss ~20 ~ ~4
```

1. II 级 camp_respawn 过滤 NPC 且不预置替代小队。原 camp_ii 保留 10 个替代怪用于满额对照，不要把它当空场。进新门后先导出指定实例，确认有空位。以同一暗室、相同距离约 32 格、相同时长对比全遮光和点亮。分别观察僵尸和骷髅。每次先停止再导出，保留每段报告。
2. IV 级 camp_elite 默认种子目标为两只 Skeleton Thrasher。核对站位、通路与重进数量。清理一只后不应补回首次生成小队。其余自然怪另计。
3. V 级 camp_boss 预期一只 Supreme Bonescaller。进入、转阶段后、最终死亡动画结束后各导出一次。第一阶段和第二阶段用不同实体 UUID，同一 encounter，前两次都没有完成记录。条件允许时在第二阶段退档重载再击败，重进及重启后完成记录仅一条、首领不刷新。召唤物不超过配置的共享额度。另开新实例才可复测。出生失败不能判作击败。
4. 余烬和回响沿用下界 ember_fort、末地外岛 echo_towers。核对目标权重与单类限制。多人共用、首领入场被拒后的恢复和大型图耗时可另批验收，不用为本轮反复开游戏。

```text
/expedition test respawn start minecraft:zombie
/expedition test respawn stop
/expedition audit snapshot <实例UUID>
```

将最后一行的占位符换成该门实际 UUID。骷髅组改用 minecraft:skeleton。指定实例快照中的 pocketPopulation 提供当前已加载敌人、类型计数、上限、门型、首领阶段与身份。没有加载的实体不能判定已死亡。完成记录见 portals[].recordedDefeatedBossIds。pocketSpawnWindow 中 candidateAttempts 为零表示未覆盖。NATIVE_PREDICATE、OTHER_PLACEMENT_DENIAL、ROSTER、WEIGHT、TOTAL_CAP、TYPE_CAP 分开记录。只有 SPAWNED 表示实例内实际入场，名册 ALLOW 和限额放行都不能替代。spawnGuard 是进程累计，不能当作单门证据。
