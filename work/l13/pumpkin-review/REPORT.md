# 地狱南瓜与 Sir Pumpkinhead 首领链离线兼容审查

2026-12-15 · 只读审查 · [机器可读证据](pumpkin-review.json) · [核查脚本](audit-pumpkin-review.cjs) · [反例测试](audit-pumpkin-review.test.cjs)

锁定原件：Born in Chaos 1.7.5（清单指纹）、Forge 1.20.1-47.4.10 binpatched/unversal 字节码。未安装、未开游戏、未改任何游戏配置。结论与 [建筑迁移审查](../structure-review/REPORT.md) 一致：`infernal_pumpkin` 维持“暂缓”，本目录不新增生产条目、不屏蔽主世界生成。

## 先看结论

- 触发面只有一个：**玩家破坏** `born_in_chaos_v1:infernal_evil_pumpkin_s`（生存与创造都触发；冒险被拦；爆炸、活塞/Create 搬运、命令、流水不触发）。召唤过程无难度/维度/游戏规则/冷却/已有首领检查，丝滑或创造拿回方块后**重新放置再挖可无限重复召唤**。
- 首领是三阶段“弃旧召新”链：Sir Pumpkinhead（160 血，<30）→ 弃旧体、召 Felsteed + 无马形态、真实闪电、强制下雨 →（<20）→ 弃旧体、召 Sir The Headless + Pumpkinhead。**只有击杀 Pumpkinhead 才计最终击败**，向直接击杀来源（须为玩家实体）授予 `pumpkin_sir` 进度并停雨；Sir The Headless 死亡什么都不给。
- 首领链全部实体**无持久化覆盖**，按普通怪物消失；触发方块一次性。离场/断线/重载可能让首领消失且无法再触发。
- 首领逐刻把脚下自然方块**直写**成 `fel_soil_destructible`（带容器方块实体的 ticking 方块），转阶段**真实闪电**（点火）与 **setRaining** 修改维度天气——三者都不在桥接既有三层事件拦截范围内。
- `pumpkinhead.json` 掉落表**无任何代码引用**（孤儿数据），静态结论为无物品掉落；进度每人至多一次。

## 1. 触发条件追踪

结构链：`structure_set/infernal_pumpkin`（random_spread 间距 36/分离 6）→ 结构（10 个主世界群系、WORLD_SURFACE）→ 起始池 → 刚性单件 `pumkin_evil`（5×3×5）。模板为 25 草方块 + 6 草 + **1 只触发南瓜（中央 2,1,2）** + **8 根蜡烛**，无实体、无刷怪笼、无容器。

破坏回调链（Forge 1.20.1 语义，字节码核实）：

```text
ServerPlayerGameMode.destroyBlock（Forge 补丁）
├─ ForgeHooks.onBlockBreakEvent / blockActionRestricted(冒险) / onBlockStartBreak
├─ isCreative → removeBlock(pos,false) ─┐
└─ 生存 → removeBlock(pos,canHarvest) ──┤
                                        ▼
   BlockState.onDestroyedByPlayer（IForgeBlockState 默认）
   → Block.onDestroyedByPlayer（虚分发到 InfernalEvilPumpkinSBlock 覆盖）
   → super（IForgeBlock 默认：playerWillDestroy + 移除方块）
   → InfernalEvilPumpkinS...Procedure：凋灵召唤音 + 灵魂火粒子 ×2 组 + EntityType.spawn(SIR_PUMPKINHEAD)
```

| 路径 | 是否触发 | 依据 |
| --- | --- | --- |
| 生存挖掘 | 触发 | destroyBlock 非创造分支 → removeBlock |
| 创造挖掘 | 触发 | isCreative 分支同样走 removeBlock |
| 冒险模式 | 不触发 | blockActionRestricted 提前返回 |
| 精准采集 | 触发（方块保留） | 回调照常；掉落表无池，丝滑经 getCloneItemStack 保留 |
| 爆炸（TNT/苦力怕） | 不触发 | Level.destroyBlock 不调用该回调；类无 wasExploded 覆盖 |
| 活塞/Create 搬运 | 不触发 | removeBlock(移动)/setBlock 路径无该回调；方块可整体搬走后再挖 |
| 命令/流水/自然移除 | 不触发 | 不经 ServerPlayerGameMode 路径 |
| 重新放置 | 再次触发 | 丝滑/创造获得方块，放回再挖即再召；无冷却、无去重 |
| 多人同时触发 | 单方块只生效一次 | 世界状态原子；多结构或复制方块可各自召唤，无实例/全局去重 |

召唤过程只接收坐标，签名不含 Player：**无任何条件检查**（难度、游戏规则、维度、已有首领、玩家模式都没有）。音效在召唤前播放，召唤失败仍会响。`EntityType.spawn` 也不查和平难度。

## 2. 首领链与阶段

| 阶段 | 实体 | 关键行为（字节码核实） |
| --- | --- | --- |
| 一 | `sir_pumpkinhead`（160 血/9 攻/6 甲） | 逐刻：脚下草/土等转 `fel_soil_destructible`（setBlock 直写）；离地时 50%/tick 向 ±3 随机传送。受伤：魔力枯竭 200 刻门槛，至多 2 只 Mr. Pumpkin 仆从。**health<30**：discard 自己 + 召 FELSTEED + 召无马形态 + 真实闪电（addFreshEntity）+ setRaining(true) |
| 二 | `sir_pumpkinhead_without_horse` | 同样魔壤转化与传送。受伤：至多 1 只 Mr. Pumpkin。**health<20**：discard 自己 + 召 SIR_THE_HEADLESS + 召 PUMPKINHEAD + 图腾音 |
| 三 | `sir_the_headless` + `pumpkinhead` | 无头：fel_soil 转化 + 传送，无死亡钩子、无进度。南瓜头（远程怪）：`die()` 时向**直接击杀来源**（`DamageSource.getEntity`，须为 ServerPlayer）授予 `pumpkin_sir`（goal、+30 经验、每人一次），并 `setRaining(false)` |

- 阶段变化是“弃旧召新”，不经过死亡事件：**不产生掉落、不计击杀、不授进度**。最终击败只认 Pumpkinhead 的死亡。
- 粒子（灵魂火/动画火）与真实写入已分开记录：真实写入 = 实体召唤、魔壤转化、闪电、天气、进度。
- 仆从 Mr. Pumpkin 无数量上限（只有 10 秒门槛），且自带 `forge:any` 群系注入（主世界 NATURAL 已被现有守卫拦截，口袋内不受影响）。
- 自然生成 Sir Pumpkinhead 另受 `serPumpkinheadSpawn`/`seasonalEvents`/`halloweenEvent` 游戏规则 + **真实日历 10-25 至 11-05** + 群系门槛；破坏召唤路径全部绕过。
- 掉落：`entities/pumpkinhead.json`（灵魂弯刀、节日糖、唱片、魔灯、南瓜杖、糖果袋、闷烧余烬）**无任何代码或数据引用**；四个实体类都未覆盖 `getLootTable`，静态结论为无物品掉落（待实机确认无全局修饰器介入）。

## 3. 风险

| ID | 等级 | 风险 |
| --- | --- | --- |
| R1 | 高 | **重复触发**：方块可丝滑/创造反复放置-挖掘；无冷却、无去重、无已有首领检查；首领存活期间可再召。 |
| R2 | 高 | **重载/断线**：全链实体无 checkDespawn/持久化覆盖，按普通怪物消失；触发方块一次性；存档只存动画字段、无阶段进度。玩家离场后首领可能消失且实例内无法再触发。 |
| R3 | 中 | **地形**：魔壤（含带 BE 的 destructible 计数器，消费点未找到，待验）由 setBlock 直写，绕开桥接三层事件拦截。 |
| R4 | 中 | **闪电**：转阶段生成真实闪电，点火、伤害、铜/避雷针变化同样不被拦截。 |
| R5 | 中 | **天气**：setRaining 改所在维度 LevelData；DD 口袋共享维度时跨口袋影响待实机。 |
| R6 | 中 | **奖励**：只授直接击杀来源，弹射物/环境击杀可能漏授（待实机）；孤儿掉落表 → 无物品掉落；进度 isDone 去重，每人至多一次。 |
| R7 | 低 | **和平难度**：spawn 不查难度，和平也能召出，随后按原版规则消失。 |
| R8 | 低 | 召唤音在召唤前播放，失败仍响。 |

## 4. 三种处理对比与建议

| 方案 | 评价 |
| --- | --- |
| 保留原地 | 不建议作为口袋内容来源。主世界任意玩家可触发首领战，魔壤/闪电/天气写入主世界，进度在主世界可得，与“模组敌怪进探索口袋”边界冲突；主世界结构生成保持原状（不屏蔽）。 |
| 附属遭遇 | 可行但需配套：作为大型建筑口袋的附属小结构；R1～R6 全部适用，需实例账本记录已触发/已完成。 |
| 单独入口 | 可行但需配套：独立小岛口袋（5×3×5 结构需战斗场地预留），复用 `BicPilot` 固定验收门模式；首领每 tick ±3 传送需要口袋边界钳制（复用 P2 突变末影人的 `EntityUtil.teleportTo` 思路），否则会走出小岛。 |

**最小改动建议**（不下结论、不实现、不上线）：
1. 若将来接入，优先“附属或独立口袋 + 固定工程门”，触发方块保留在模板内由玩家破坏。
2. 一次性触发与离场消失：实例账本记录“已触发/首领存活/已完成”，重进不重复召唤；首领链三阶段映射同一遭遇（复用 `supreme_bonescaller` 的独立遭遇标识、`recordedDefeatedBossIds`、致命伤防跳阶段模式，但需把“弃旧召新”的三实体补身份绑定）；最终击败只记 Pumpkinhead 死亡一次。
3. 仆从额度：Mr. Pumpkin 接入共享 `liveSummons` 上限（幼年骷髅仆从模式）。
4. 地形与天气：决定是否拦截魔壤转化与闪电点火（新拦截点，现有三层不含 setBlock 直写与闪电），或接受口袋内变化并记录；天气改动需口袋内恢复或忽略（待实机确认 DD 口袋天气行为）。
5. 奖励：保留原生进度授予（实机验证远程击杀是否漏授）；掉落表按需由桥接补一次性结算，或接受无物品掉落。
6. 主世界原结构生成不动，正式池与自然入口不引用本结构。

## 5. 离线复现

JDK 17；`MOZU_BIC_JAR` 指向清单锁定原件；Forge 语义原件默认取项目 gradle-cache（可另设 `MOZU_FORGE_BINPATCHED_JAR` / `MOZU_FORGE_UNIVERSAL_JAR`）。

```text
node work/l13/pumpkin-review/audit-pumpkin-review.cjs            # 与已提交证据逐字段比对
node work/l13/pumpkin-review/audit-pumpkin-review.cjs --write    # 重建证据（显式才会写）
node --test work/l13/pumpkin-review/audit-pumpkin-review.test.cjs  # 9 项反例/契约
```

默认只读；缺少任一原件时脚本报错、活体测试跳过，不得视为通过。变更 BiC 或 Forge 版本需重新核对全部分支语义。9 项测试本轮全部通过（0 失败、0 跳过，含原件）。

## 6. 待验（无证据项，静态不能证明）

- 丝滑/创造破坏时的实际掉落行为；爆炸后触发方块是否留物品。
- 远程/环境击杀 Pumpkinhead 时进度是否漏授（`getEntity` 为弹射物）。
- DD 口袋维度下 setRaining 的实际表现与跨口袋影响；闪电在口袋内的点火与保护关系。
- `fel_soil_destructible` 的 destructible 计数器递减到 0 后的消费行为。
- 首领/仆从在玩家离场、断线、重载后的实际存亡；多人同场时召唤链与进度授予。
- 无掉落结论在完整模组组合（全局掉落修饰器）下的实际结果。
