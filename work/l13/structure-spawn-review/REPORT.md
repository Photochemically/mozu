# 建筑迁入口袋后的刷怪可行性审查（猎犬丘 / 瞭望塔 / 黑暗塔 / 火井 / 农场）

日期：2026-12-15。基线 `3846d46`。范围：只读核对锁定的 BiC 1.7.5 字节码、DD 5.4.4 维度 JSON、1.20.1 SRG 映射原版字节码（ForgeGradle 缓存的 `joined-1.20.1-20230612.114412-srg.jar`）与桥接现有源码。神化塔由 Codex 负责，不在本范围。判定分四类：**可放行 / 可能被拒绝 / 确定被拒绝 / 证据不足**。本轮不改任何游戏逻辑。

- 复跑：`MOZU_BIC_JAR=<锁定 BiC jar> [MOZU_DD_JAR=<锁定 DD jar>] node work/l13/structure-spawn-review/audit-structure-spawn.cjs`（无参数即与已提交清单逐字段比对）。
- 测试：`MOZU_BIC_JAR=… MOZU_DD_JAR=… node --test work/l13/structure-spawn-review/audit-structure-spawn.test.cjs`（22 项全过：10 纯逻辑反例 + 11 BiC 事实 + 1 DD 事实；缺 JAR 时 jar 用例跳过）。
- 清单：`structure-spawn-review.json`（schema 1）。标注：**已核实**＝字节码/数据可复现；**推断**＝依据充分但未逐条还原；**待实机**＝需游戏内确认。

## 一、笼生路径的原版事实（已核实，锁定的 1.20.1 SRG 字节码）

- `BaseSpawner.m_151311_`（serverTick）：无 `custom_spawn_rules` 时逐候选位置调用 `SpawnPlacements.m_217074_(type, level, SPAWNER, pos, random)`——**即实体注册的放置谓词对笼生生效**；带 `custom_spawn_rules` 时只查块光/天光区间与和平难度（谓词被绕过）。
- `SpawnPlacements.m_217074_`：**无放置注册的实体直接放行**（data==null→true）。
- `BaseSpawner.m_253144_`/`m_151350_`：**候选表（SpawnPotentials）非空时只按候选加权抽取，current 仅作无候选回退**；每次成功出怪后重新按候选抽取。⇒ 瞭望塔顶笼（current=不安之魂，候选=恼鬼）**实际只出恼鬼**，不安之魂从不生成；底笼（无候选）才出不安之魂。
- 笼生不查全局怪物上限；`MaxNearbyEntities=6`（同类 AABB 计数）、`RequiredPlayerRange=16`、和平难度下非友好笼整批跳过。三座建筑 12 个笼全部 `count 4 / nearby 6 / range 16 / delay 200-800`，均无 custom_spawn_rules。

## 二、口袋环境事实（已核实）

- 口袋维度 `dimdoors:dungeon_pockets`，生成器 `dimdoors:blank`，**固定群系 `dimdoors:dangerous_black_void`**（DD 维度 JSON；DD 与桥接代码均不改写群系）。维度类型 `fixed_time:6000`（**永久正午**）、`has_skylight:true`。
- 桥接 `InstanceSpawnGuard.spawnPlacement` 只拦 NATURAL（名册）；**笼生（SPAWNER）与模板预置完全走原生**。`summon` 只拦截暗塔三个唤骨者过程召唤的受管子体（`TowerSummons`）。BiC 自身无任何刷怪事件处理器或自定义笼类。

## 三、逐建筑判定

### 猎犬丘（mound_of_hounds）——笼生确定被拒绝，预置可放行，召唤链在口袋不触发

| 来源 | 判定 | 依据 |
| --- | --- | --- |
| 模板预置 3×`dread_hound_not_despawn` | **可放行** | 无放置注册、无召唤挂点、按距离不消失（覆写 removeWhenFarAway，已核实） |
| 笼生 `dread_hound`（无候选） | **确定被拒绝** | 谓词 `DreadHoundSpProcedure`：游戏规则 DREADHOUNDSPAWN ∧ 亮度（露天≤4/封闭=0）∧ 群系非 deep_dark/mushroom_fields ∧ **维度==主世界** ∧ 群系∈is_overworld/terralith 标签。口袋维度确定不满足（已核实） |
| 自然生成 | **确定被拒绝** | BiC 注入 `dread_hound@forge:any` 使口袋群系出现候选，但同一谓词维度检查拒绝；桥接名册未列 → 双重拒绝 |
| 召唤链 | **口袋内不触发** | 方向已核实为**领袖召猎犬**（`DireHoundLeaderEntity` 受伤挂 `DireHoundLeadercallProcedure`、tick 挂 `DirehoundleaderspawnProcedure`，均 MOB_SUMMONED 生成普通猎犬；死亡挂 `big_boy`）。**普通/不消失猎犬无任何召唤挂点**。领袖只靠自然生成（谓词同猎犬→口袋拒绝）或转化药水；丘内未预置领袖 ⇒ 无领袖可召 |
| 结论 | 口袋版猎犬丘 = 3 只预置猎犬，笼与召唤链均失效 | 与原世界的持续遭遇明显缩水 |

### 瞭望塔（lookout_tower）——底笼拒绝，顶笼只出恼鬼，中笼按亮度

| 来源 | 判定 | 依据 |
| --- | --- | --- |
| 预置 4 怪（守门骑士×1、腐烂僵尸×2、蜘蛛×1） | **可放行** | 模板实体，不经生成检查 |
| 底笼 (4,10,4) `restless_spirit`（无候选） | **确定被拒绝** | 谓词非主世界分支只允许灵魂沙峡谷；口袋群系不符（已核实） |
| 中笼 (10,25,3) spider→spider | **可能被拒绝（亮度）** | 原版谓词要求黑暗；塔身部分开窗（候选格 22/49 露天），口袋永久正午下露天格约半数概率被拒、室内格放行 ⇒ 有效但减产 |
| 顶笼 (3,31,6) restless→vex | **可放行**（实际只出恼鬼） | 候选轮换语义：候选表非空→只按候选抽取，恼鬼 NO_RESTRICTIONS+任意亮度规则 ⇒ 口袋永久白昼无影响 |
| 结论 | 口袋版瞭望塔出怪 = 预置 4 + 蜘蛛笼 + 恼鬼笼；不安之魂不产 | P2 白昼退场守卫仍覆盖工程门投放的不安之魂，与本塔笼无关 |

### 黑暗塔（dark_tower）——两个 BiC 笼拒绝，六笼有效，首领与召唤受管

| 来源 | 判定 | 依据 |
| --- | --- | --- |
| 预置 11 怪（含常驻高阶唤骨者） | **可放行** | 模板实体；首领绑定独立遭遇 `bic_dark_tower_supreme`（桥接） |
| 笼 (14,2,12) `baby_skeleton`（无候选） | **确定被拒绝** | 谓词非主世界分支只允许灵魂沙峡谷/平原；口袋群系不符（已核实） |
| 笼 (6,9,8) `decrepit_skeleton`（无候选） | **确定被拒绝** | 同上 |
| 笼 zombie / spider / cave_spider / stray（各带同种候选） | **可能被拒绝（亮度），本塔实际可放行** | 原版黑暗谓词；塔内 12 个笼候选格 0/49 露天（全封闭）⇒ 口袋永久白昼不穿透，常态出怪（已核实无发光方块） |
| 笼 vex→vex | **可放行** | 任意亮度规则 |
| 首领受伤召唤（3 个 BiC 过程） | **可放行（受管）** | `TowerSummonsMixin` 重定向至 `TowerSummons.spawn`：实例/亲子/边界/碰撞校验，`baby_skeleton_minion`+`bone_imp_minion` 共享额度 4，五级总限 20（补刷+受管召唤，不截笼） |
| 说明 | "笼生幼年骷髅不占额度"在口袋内无实际对象（该笼不产怪）；转阶段不占额度、按原流程 | 不影响验收 |

### 火井（firewell）——纯预置建筑

| 来源 | 判定 | 依据 |
| --- | --- | --- |
| 预置 3×`firelight_not_despawn` | **可放行** | 模板实体；死亡写火由 P3 口袋内拦截（非刷怪问题） |
| 自然生成 | **确定不产** | BiC 注入萤火仅限绯红森林/下界荒地；口袋群系无候选；名册未列 |
| 笼/召唤/转化 | 无 | 模板无笼；萤火无召唤/转化挂点 |

### 农场（mini_ferma）——预置+一个转化路径

| 来源 | 判定 | 依据 |
| --- | --- | --- |
| 预置 农夫村民+堆肥桶、`pumpkin_spirit` | **可放行** | 模板实体 |
| 自然生成 南瓜精灵 | **确定不产** | 无 add_spawns 注入、无放置注册也无候选来源 |
| 转化 | **可放行（未受管）** | 南瓜精灵 tick 过程：着火（isOnFire）→ MOB_SUMMONED 生成 `seared_spirit_not_despawn` 并 discard 原体（已核实）。该怪敌对、无地形写入挂点，但**不占现有受管额度**——建议后续纳入观察 |

## 四、最小兼容方案（只影响目标实例与生成来源，不改游戏逻辑）

1. **猎犬丘（推荐）**：迁移实例首次生成时，仅对该口袋的笼方块实体覆写 `SpawnData` 实体为 `dread_hound_not_despawn`（同家族、无放置谓词、与预置三只一致）。效果：笼生恢复，出怪受 MaxNearbyEntities=6 自限；不动原结构 NBT、结构集与其他实例。备选：桥接为口袋内 `dread_hound` 笼生加一次性谓词豁免（改动更重）；或接受现状（内容缩水）。
2. **瞭望塔**：保持现状。底笼不产怪不影响验收（预置 4 + 蜘蛛笼 + 恼鬼笼）；若日后需要不安之魂压力，走预算投放（P2 守卫已覆盖），不覆写笼。
3. **黑暗塔**：保持现状。两笼不产怪，六笼+预置 11 怪+受管首领链已足够；若实机密度不足再评估 baby_skeleton 笼的实例级覆写（需先审替代实体，暂不建议）。
4. **火井 / 农场**：无需改。南瓜精灵着火转化建议列入口袋人口快照观察项。

## 五、待实机项目

- 猎犬丘：预置 3 猎犬存活与不消失；笼在口袋内确无出怪（对照主世界沙漠同笼出怪）；若启用方案 A，笼生恢复且不超过 6 只。
- 瞭望塔：顶笼首轮与后续均为恼鬼（对照字节码轮换语义）；中笼蜘蛛在永久白昼+开窗塔内的实际出怪率；底笼不出怪。
- 黑暗塔：八笼逐笼观测（两个 BiC 笼应无产出）；受管召唤额度、五级总限 20 与转阶段不占额度的实机表现。
- 农场：南瓜精灵着火转化的实机触发与 seared_spirit 入账（目前未受管）。
- 证据不足项：笼生候选格在口袋实际亮度的逐格复算（字节码结论为静态推导）；not_despawn 猎犬与 MaxNearbyEntities 的长期共存行为。

## 六、未确认/边界

- 领袖猎犬的召唤仅由领袖发起；口袋内无领袖来源（自然被谓词拒绝、丘内未预置），故召唤链在口袋**不触发**而非"被拦截"。
- 全部生成类游戏规则（含五个相关 SPAWN 开关）默认值 true（字节码核对注册调用）。
- 桥接 `TowerSummons.summoned` 以 MOB_SUMMONED 类型识别受管候选，`dread_hound`/`seared_spirit` 等非受管子体落袋自由加入、不入额度。
