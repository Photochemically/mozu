# 领主南瓜头 Lord Pumpkinhead 首领链离线兼容审查

2026-12-16 · [机器证据](pumpkin-lord-review.json) · [核查脚本](audit-pumpkin-lord.cjs) · [反例测试](audit-pumpkin-lord.test.cjs) · [爵士对照](../pumpkin-review/REPORT.md)

核对了清单锁定的 Born in Chaos 1.7.5 和 Forge 1.20.1-47.4.10 SRG。所有简写注册名均属 `born_in_chaos_v1`，原版另标。下文记录原件的调用与资源，未在游戏内验证。**[五级隔离门](../EXTERNAL_STRUCTURES.md#pumpkin-altar)已接管首次召唤与两次换形，机器证据中的进度描述保留原审查时点。[仆从归属与限额](../EXTERNAL_STRUCTURES.md#pumpkin-followers)与[船与魔壤保护](../EXTERNAL_STRUCTURES.md#pumpkin-property)及[闪电与延迟爆炸隔离](../EXTERNAL_STRUCTURES.md#pumpkin-hazards)已离线验证，最终奖励仍待处理。**

## 1. 入口与消耗

`TransmutingElixirItem.useOn`（`m_6225_`）传入手持栈，调用 `TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute` 后返回 SUCCESS。该过程没有玩家参数。两种南瓜共用一个分支，加上六种普通转化，共八种输入、七处消耗和写入。

| 输入 | 原件处理 |
| --- | --- |
| `infernal_evil_pumpkin` 或 `infernal_evil_pumpkin_s` | 写空气，服务端尝试召唤 `lord_pumpkinhead` |
| 原版岩浆块 | `fel_soil` |
| 原版粗金块 | 远古残骸 |
| 原版黑曜石 | 哭泣的黑曜石 |
| 原版紫水晶块 | 钻石块 |
| 原版黏液块 | 蜜块 |
| 原版铁块 | `dark_metal_block` |

原件先调用 `shrink(1)`，再调用 `setBlock(AIR, 3)`，紧随的 `pop` 丢弃写入结果。移除失败仍可走召唤路径。服务端 `EntityType.spawn` 经 `m_262496_ → m_262455_ → ServerLevel.m_47205_` 调用 addFreshEntityWithPassengers。返回 null 时跳过朝向设置，后面有小丑、凋灵音效与粒子逻辑。过程本身未见难度、维度或已有首领检查。声音、SUCCESS、非空返回值均不足以证明实际入列。创造模式最终库存、和平难度与其他模组的拦截效果待实测。

隔离门内只允许原祭坛坐标的 S 南瓜发起一次选择。玩家或机械手通过玩家破坏回调走爵士，用药剂走领主。桥接先写入分支和 UUID，验证方块移除与同一实体实际入列后才对药剂栈扣一份。无法确认的 CLAIMED 保持锁定。其他普通转化保留原路径。

## 2. 阶段、属性与保存

下表来自 createAttributes，数值顺序为最大生命、护甲、攻击、跟随距离。装备、药效及其他模组修改另计。

| 实体 | 生命 | 护甲 | 攻击 | 跟随距离 | 主要调用 |
| --- | ---: | ---: | ---: | ---: | --- |
| `lord_pumpkinhead` | 666 | 20 | 12 | 26 | baseTick 检查生命 < 30，弃旧后尝试生成战马、无马领主，尝试加入三道闪电并请求下雨 |
| `lord_pumpkinhead_withouta_horse` | 400 | 13 | 6 | 26 | finalizeSpawn 尝试给予 20 tick 飘浮。baseTick 检查生命 < 20，弃旧后尝试生成无头实体、头颅 |
| `lord_pumpkinhead_head` | 200 | 9 | 6 | 36 | 五者中仅它覆盖 die，调用领主进度过程 |
| `lord_the_headless` | 300 | 20 | 13 | 36 | 第三阶段伴生体，更新过程 HeadlesP |
| `lords_felsteed` | 260 | 16 | 9 | 26 | 第二阶段起的战马，更新过程 FelsteedPar，另有不同注册名 riding_lords_felsteed |

两次转阶段均为严格小于，正好 30 或 20 不转。弃旧和两次生成之间没有桥接层的阶段事务，不能假设两者必定同时入列。五个战斗实体构造时均设置持久，拒绝按距离移除，并委托父类读写。五种仆从的构造器未强制持久，其他生成路径仍可改变持久标记。持久标记不能解决分裂归属和中断恢复。

## 3. 受击召唤

hurt 调用过程早于父类结算。下表读取本次受击结算前的生命，三者均要求没有 BLOCK_BREAK。抗性和 BLOCK_BREAK 是通过条件后尝试施加的效果。跳转数字为锁定原件的字节码偏移。

| 形态 | 生命门槛及失败出口 | 抗性 / 标记时长（tick） | 首次随机分流 | 静态调用点 / 单次直接尝试上限 |
| --- | --- | --- | --- | --- |
| 领主 | > 40，ifle 2422 | 100 / 140 | 45% 检查两个位置，否则尝试一个炸弹 | 7 / 4 |
| 无马 | > 20 且 < 最大生命 − 10，ifle 与 ifge 均至 2011 | 80 / 120 | 30% 检查一个位置，否则尝试一个炸弹 | 5 / 2 |
| 头颅 | ≥ 30，iflt 1288 | 30 / 40，另有发光 400 | 35% 尝试一个炸弹，否则不召唤 | 1 / 1 |

- 位置需满足不遮挡或雪层条件。首位置按顺序重新抽取 Mrs Pumpkin、Pumpkin Bruiser、两只 Pumpkin Dunce，剩余分支为 Senor Pumpkin。领主各次比较阈值为 0.30、0.15、0.35，无马为 0.30、0.13、0.30。这些是条件概率。领主另一个位置在双 Dunce 和 Senor 间选择。炸弹为 Pumpkin Bomb。
- 上限仅计一次回调直接执行的生成尝试。Bruiser 死亡计时结束还有独立的 36% 尝试召唤 Dunce。Mrs Pumpkin 对扩展 10 格的范围按类型筛选再生对象，覆盖爵士和领主两条链。后续须绑定实例、父代和阵营，并分别限制同时存活数和整场累计数。
- 失败出口仍会检查骑乘。五个战斗实体都有下车、查找并丢弃附近船或运输船、对附近玩家施加 CURSEOFTHE_BOAT 的路径。船诅咒不参与前面的召唤门槛。

## 4. 位移、地形与范围效果

| 路径 | 已核实的原件行为 | 后续保护目标 |
| --- | --- | --- |
| 受击传送 | `m_6021_` 为 teleportTo。领主和无马水平主轴 ±10，头颅 ±13，另一轴 +0.5，高度 +1。最后的负 Z 回退缺少与前三处相同的障碍检查 | 全部落点检查实体包围盒、支撑和同一口袋，失败留在安全原位 |
| 卡墙或入岩浆 | 除头颅外有两个独立的 50% 分支，偏移 (+3,+3,0) 或 (0,+3,+3)。头颅为 (+1,+2,0) | 另外拦截逐刻自救路径，不能只处理 hurt |
| 脚下方块 | 五者检查水、岩浆、海带植株、海草和高海草。战马直接写 `fel_soil_destructible`，另四者写 `fel_soil`。后者接触回调含 HOT_FLOOR 伤害 | 核对直接写入和可破坏魔壤的后续变化，保留玩家建筑与通道 |
| 炸弹及远程影响 | Pumpkin Bomb 使用 NONE 爆炸交互，另对脚下可遮挡且非基岩的方块尝试写魔壤。Dunce 死亡及两种远程命中回调含 EXPLOSION 伤害类型和 INFERNAL_FLAME | 分开核查直接写方块、爆炸、伤害与持续效果 |
| 延迟爆炸 | 骑乘领主当前生命与受击者最大生命一半减 50 比较，无头领主与受击者最大生命一半比较。小于等于阈值时有 LIVING_BOMB 分支，分别为 320、260 刻。效果剩 10 tick 的路径有四处互斥的空来源 MOB 爆炸调用 | 按实际归属和波及范围处理，不能按一次四爆计费 |
| 雷电与天气 | 一转二有三处闪电加入尝试，未调用 setVisualOnly。转阶段和头颅死亡过程分别请求开雨和关雨。标准非主世界 DerivedLevelData 的 setRaining 直接返回 | 实测点火、伤害、避雷针和口袋维度天气。不能据此断言其他口袋一定受影响 |

## 5. 进度、掉落与完成判定

头颅先调用父类 die，随后向 `LordPumpkinheadDedProcedure` 传入 DamageSource.getEntity()。这是责任实体，箭可能归属射手。来源为空时过程立即返回，跳过声音、天气请求和进度。责任实体为尚未达成的服务端玩家时可授予 `pumpkin_lord` 挑战进度，父进度 `transmutalogy`，奖励 90 经验。Forge 取消死亡时父类可提前返回，子类没有复查，仍可能触发进度。爵士使用独立的 `pumpkinhead` 和 `pumpkin_sir`。两条链都要等最终死亡确实成立，再按实例单独记录。

Forge 默认实体表使用 `命名空间:entities/注册名`。五个战斗实体中只有头颅自带同名表，五种仆从中 Bruiser、Dunce、Senor 各自有表。未发现同名表不能排除装备、事件、全局修饰器或其他模组追加掉落。

头颅表共有 **7 个池、8 个候选项**，每池抽一次。第四池中灯和帽子互斥，权重 100 与 19，灯数量还可能为零。最后一池只有一个权重 1 的候选，不能解释成 1% 掉率。完整数量范围和抢夺修饰见机器证据的 `loot.headPools`。没有验证整合包最终掉落，也不据此补发物品。

## 6. 离线复现

使用 JDK 17，设置 `MOZU_BIC_JAR` 指向清单锁定原件。Forge SRG 默认取项目 gradle-cache，可通过 `MOZU_FORGE_SRG_JAR` 指定。

```text
node work/l13/pumpkin-lord-review/audit-pumpkin-lord.cjs
node --test work/l13/pumpkin-lord-review/audit-pumpkin-lord.test.cjs
```

脚本默认只读，显式传入 `--write` 才重建证据。缺原件时核查脚本报错，依赖原件的测试跳过。本轮 9 项通过，零跳过，包含原件重建比对和指令变异反例。

## 7. 合并验收条件

后续补齐位移、环境保护和结算后，随建筑批次一起验证两人争用祭坛、机械手、写入被拒、创造与生存库存、致命一击跨阈值、阶段切换断线、残留战马和仆从、跨界位移与群体效果、远程或环境击败、取消死亡和重启后奖励去重。实机前保持正式池和自然入口关闭。
