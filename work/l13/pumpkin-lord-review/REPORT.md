# 领主南瓜头 Lord Pumpkinhead 首领链离线兼容审查

2026-12-15 · 只读审查 · [机器证据](pumpkin-lord-review.json) · [核查脚本](audit-pumpkin-lord.cjs) · [反例测试](audit-pumpkin-lord.test.cjs)

锁定原件：Born in Chaos 1.7.5（清单指纹）、Forge 1.20.1-47.4.10 SRG（默认掉落路径）。未安装、未开游戏、未改任何游戏配置。复用 [爵士审查](../pumpkin-review/REPORT.md) 的 inspect/checkResident/checkTransition/ordered 与 Forge 破坏、掉落、天气语义，不重复已证结论。

## 先看结论

- 领主与爵士是**两条独立首领链**，触发、实体、阶段、进度、掉落全部分开。领主由**转化药剂** `born_in_chaos_v1:transmuting_elixir` 对两种地狱南瓜（`infernal_evil_pumpkin` / `infernal_evil_pumpkin_s`）右键触发：`useOn` → 消耗一份 → 写空气 → 召唤 `lord_pumpkinhead`。
- 药剂过程 `shrink(1)` 先于写方块与召唤，且 `setBlock(AIR)` 结果被丢弃：**移除失败仍消耗并照常召唤**；生成返回 null 只跳过朝向设置。无难度/维度/冷却/已有首领检查。同一药剂还有 5 条普通方块转化分支（不召唤）。
- 首领链三阶段（阈值 30 / 20）：领主 → 弃旧召新 → 无马领主 + 领主梦魇马 + **3 道真实闪电** → 无头骑士 + **领主头颅**。**只有击杀领主头颅**（`lord_pumpkinhead_head`）授 `pumpkin_lord` 进度并清雨；无头骑士、主身、无马形态死亡均无进度、无掉落。
- 五战斗实体全部强制持久；五仆从（Mrs Pumpkin/Pumpkin Bomb/Pumpkin Bruiser/Pumpkin Dunce/Senor Pumpkin）不持久。地形写入用 **`fel_soil`（普通方块，无方块实体）**，与爵士的 `fel_soil_destructible`（带 BE 计数器）不同。

## 1. 触发条件追踪（转化药剂）

`TransmutingElixirItem.useOn (m_6225_)` → `TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute(LevelAccessor, x, y, z, ItemStack)`。

过程签名不含 Player。分支结构（7 条 if-else，字节码核实）：

| 分支 | 目标方块 | 消耗 | 写入 | 召唤 |
| --- | --- | --- | --- | --- |
| 1–2 | `infernal_evil_pumpkin` / `infernal_evil_pumpkin_s` | `shrink(1)` | `setBlock(AIR, 3)` | **`LORD_PUMPKINHEAD`** + 凋灵召唤音 + 小丑攻击音 + INTOXICATIND_BOMB_PART 粒子 |
| 3 | 粗金块 | `shrink(1)` | 远古残骸 | 无 |
| 4 | 黑曜石 | `shrink(1)` | 哭泣黑曜石 | 无 |
| 5 | 紫水晶块 | `shrink(1)` | 钻石块 | 无 |
| 6 | 黏液块 | `shrink(1)` | 蜜块 | 无 |
| 7 | 铁块 | `shrink(1)` | 暗金属块 | 无 |

关键语义（反例测试锁定）：

- **消耗**：`ItemStack.shrink(1)` 无条件，先于 `setBlock` 与 `EntityType.spawn`。受保护位置写空气失败时，药剂已消耗且领主照常生成。
- **移除失败**：`LevelAccessor.m_7731_(pos, AIR, 3)` 返回值被 `pop` 丢弃，不检查是否真移除。
- **生成尝试 vs 实际加入**：`EntityType.spawn(LORD_PUMPKINHEAD, MOB_SUMMONED)` 内部 create + addFreshEntity（爵士审查已核对 Forge SRG：`m_262496_ → m_262455_ → ServerLevel.m_47205_`）。返回 null 仅跳过朝向设置，音效/粒子仍播放。
- **门槛**：无难度、维度、游戏规则、冷却、已有首领、玩家/模式检查。`useOn` 对任意方块返回 `SUCCESS`（非目标方块也摆手，但不 shrink）。

## 2. 首领链与伴生实体

| 阶段 | 实体（注册名） | 钩子（类.方法） | 关键行为 |
| --- | --- | --- | --- |
| 一 | `lord_pumpkinhead`（666 血 / 20 攻 / 12 甲 / 26 跟随） | `LordPumpkinheadEntity.baseTick → PriObnovlieniiTikaSushchnosti`；`hurt → PriRanieniiSushchnosti`；无 die | health<30 → discard + 召 `lords_felsteed` + `lord_pumpkinhead_withouta_horse` + **3×真实闪电** + `setRaining(true)`；脚下自然方块转 `fel_soil` |
| 二 | `lord_pumpkinhead_withouta_horse` | `finalizeSpawn → WithoutaHorsePriNachalnomPrizyvieSushchnosti`；`baseTick → LordPumpkinheadTic`；`hurt → LordPumpkinheadhit`；无 die | health<20 → discard + 图腾音 + 召 `lord_the_headless` + `lord_pumpkinhead_head`；同样转 `fel_soil` |
| 三 | `lord_pumpkinhead_head`（最终） | `baseTick → HeadPriObnovlieniiTikaSushchnosti`；`hurt → Headhit`；**`die → LordPumpkinheadDed`** | 授 `pumpkin_lord`、清雨、凋灵死亡音；默认掉落 `entities/lord_pumpkinhead_head` |
| 三 | `lord_the_headless`（伴生） | `baseTick → HeadlesP`（与爵士无头骑士共用）；`hurt → LordTheHeadlessPriRanieniiSushchnosti`；无 die | 转 `fel_soil` + 传送；无进度、无掉落 |
| 坐骑 | `lords_felsteed` | `baseTick → FelsteedPar`；`hurt → LordsFelsteedPriRanieniiSushchnosti` | 一转二时与无马形态并排生成 |

- **伴生仆从**：主领主受伤召 7 处（Mrs Pumpkin×1、Pumpkin Bomb×1、Pumpkin Bruiser×1、Pumpkin Dunce×2、Senor Pumpkin×2），门槛 health<40 + 自定义效果 BLOCK_BREAK/CURSEOFTHE_BOAT + 原版抗性；无马形态 5 处（各×1），门槛 health<20 且 <最大生命-10；头受伤 1 处（Pumpkin Bomb）。**无实例总量上限**。与爵士的 MAGIC_DEPLETION + Mr Pumpkin 不同。
- **死亡取消**：`LordPumpkinheadHeadEntity.die` 先 `super.die()` 再调用进度过程（传入 `damageSource.getEntity()`）。Forge `onLivingDeath` 取消死亡后父类提前返回，子类仍授进度——与爵士同病。进度不能替代实例完成记录。
- **掉落**：Forge 默认掉落路径 `getDefaultLootTable() = 命名空间:entities/注册名`（复用爵士审查已核对的 `EntityType.m_20677_`）。只有 `lord_pumpkinhead_head.json` 存在，其余四实体（主身/无马/无头/坐骑）无掉落文件 → 不掉落。头掉落 8 件：soulbane、pumpkinhandgun、magical_holiday_candy(25–50+抢夺)、lord_pumpkinheads_lamp(0–1)/hat_helmet(权重19)、pumpkin_bullet(20–30)、bagof_candy×3、smoldering_infernal_ember(15–30, 权重1)。

## 3. 与 Sir Pumpkinhead 的差异（桥接须区分）

| 维度 | 爵士 Sir | 领主 Lord |
| --- | --- | --- |
| 触发 | 玩家破坏 `infernal_evil_pumpkin_s`（onDestroyedByPlayer） | 转化药剂 useOn 两种南瓜（shrink + 写空气 + 召唤） |
| 阶段一 | 160 / 9 / 6 | 666 / 20 / 12 |
| 一转二 | 1×真实闪电 | **3×真实闪电** |
| 地形 | `fel_soil_destructible`（带 BE 计数器） | `fel_soil`（无 BE） |
| 最终击败 | 击杀 `pumpkinhead` | 击杀 `lord_pumpkinhead_head` |
| 仆从 | Mr Pumpkin | Mrs Pumpkin / Pumpkin Bomb / Pumpkin Bruiser / Pumpkin Dunce / Senor Pumpkin |
| 持久化 | 主身 + Mr Pumpkin 非持久 | 五战斗实体全持久，五仆从非持久 |
| 进度 | `pumpkin_sir`（goal +30） | `pumpkin_lord`（challenge +90） |
| 掉落 | pumpkinhead 表 | lord_pumpkinhead_head 表（8 件） |

## 4. 桥接需要识别的注册名、类、方法与调用顺序

注册名：物品 `born_in_chaos_v1:transmuting_elixir`；方块 `infernal_evil_pumpkin`、`infernal_evil_pumpkin_s`；实体 `lord_pumpkinhead`、`lord_pumpkinhead_withouta_horse`、`lord_pumpkinhead_head`、`lord_the_headless`、`lords_felsteed`。

```text
TransmutingElixirItem.useOn (m_6225_)
 → TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute
   → 识别两种南瓜 → ItemStack.shrink(1) → setBlock(AIR, 3) → EntityType.spawn(LORD_PUMPKINHEAD, MOB_SUMMONED)
 → LordPumpkinheadEntity.baseTick (m_6075_) → PriObnovlieniiTikaSushchnosti：health<30 → discard + spawn lords_felsteed + lord_pumpkinhead_withouta_horse + 3×闪电 + setRaining(true)
 → LordPumpkinheadWithoutaHorseEntity.baseTick (m_6075_) → LordPumpkinheadTic：health<20 → discard + spawn lord_the_headless + lord_pumpkinhead_head
 → LordPumpkinheadHeadEntity.die (m_6667_) → LordPumpkinheadDed：授 pumpkin_lord + setRaining(false)
```

桥接接入时按此映射三阶段实体到同一遭遇（类似 `supreme_bonescaller`），最终击败只认 `lord_pumpkinhead_head` 死亡；三阶段弃旧召新需在召唤点补身份绑定，仆从接入共享 `liveSummons` 上限。

## 5. 风险

| ID | 等级 | 风险 |
| --- | --- | --- |
| LR1 | 高 | **消耗/触发错配**：shrink 先于写入与召唤，setBlock 结果丢弃；南瓜可重放再转化，无冷却无去重。 |
| LR2 | 高 | **重载/断线**：五实体强制持久但阶段弃旧召新、无阶段进度字段；触发南瓜被写空气一次性移除，断线后阶段链可能断裂。 |
| LR3 | 中 | **地形**：`fel_soil` setBlock 直写（无 BE），绕开桥接三层事件拦截。 |
| LR4 | 中 | **闪电**：一转二 3 道真实闪电（比爵士多两道），点火/伤害/铜与避雷针变化不被拦截。 |
| LR5 | 中 | **天气**：setRaining 改所在维度 LevelData；DD 口袋共享维度时跨口袋影响待实机。 |
| LR6 | 中 | **奖励/死亡取消**：进度只授直接击杀来源（弹射物/环境可能漏授）；die 不复查 Forge 取消；进度不能替代实例完成。 |
| LR7 | 低 | 和平难度也能召出，随后按原版消失。 |
| LR8 | 低 | useOn 对任意方块返回 SUCCESS（非目标方块也播放动画，不 shrink）。 |

## 6. 离线复现

JDK 17；`MOZU_BIC_JAR` 指向清单锁定原件；Forge SRG 默认取项目 gradle-cache（可设 `MOZU_FORGE_SRG_JAR`）。

```text
node work/l13/pumpkin-lord-review/audit-pumpkin-lord.cjs            # 与已提交证据比对
node work/l13/pumpkin-lord-review/audit-pumpkin-lord.cjs --write    # 重建证据
node --test work/l13/pumpkin-lord-review/audit-pumpkin-lord.test.cjs  # 7 项反例/契约
```

默认只读；缺原件时脚本报错、活体测试跳过，不得视为通过。7 项测试本轮全部通过（0 失败、0 跳过，含原件）。

## 7. 待验（无证据项，静态不能证明）

- 创造模式药剂是否真消耗（`useOn` 传入 `getItemInHand`，shrink 对创造持有栈的实际效果）。
- 写空气失败（受保护位置）时领主是否仍在口袋内生成、药剂是否确已扣除——需实机对照。
- 远程/环境击杀领主头颅时进度是否漏授；Forge 取消最后一击时进度是否误授。
- DD 口袋维度 setRaining 的实际表现与跨口袋影响；3 道闪电在口袋内的点火与保护关系。
- 五实体离场/断线/重载后的实际存亡与阶段链恢复；多人同场时召唤链与进度授予。
- 头掉落 8 件在完整模组组合（全局掉落修饰器）下的实际结果。
