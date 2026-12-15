# 建筑迁入口袋后的刷怪笼兼容方案（五笼）

2026-12-15，基线 `48df865`。只读复用 [刷怪审查](../structure-spawn-review/REPORT.md) 的清单与 [路径核对工具](../structure-spawn-review/verify-spawner-paths.cjs)，逐笼给出最小作用范围的离线兼容方案。**未写任何游戏运行逻辑**，未改桥接、配置、实例或存档。判定依据区分：**已核实**＝锁定的 Forge/Apotheosis/BiC/DD 字节码或数据可复现；**待实机**＝需游戏内确认。

- 复跑：`MOZU_MODS_DIR=<锁定 mods 目录> node work/l13/structure-spawn-compat/audit-structure-spawn-compat.cjs`（无参数即与已提交清单逐字段比对）。
- 测试：`MOZU_MODS_DIR=… node --test work/l13/structure-spawn-compat/audit-structure-spawn-compat.test.cjs`（16 项全过：11 纯逻辑反例 + 5 jar 事实；缺 JAR 时 jar 用例跳过）。
- 清单：`structure-spawn-compat.json`（schema 1，含验证回执）。

## 一、先修正轮换模型（已核实）

上一轮"候选表非空只按候选抽取、current 永不生成"是错的。锁定的 1.20.1 字节码（并经 `verifyForge` 对具名 Forge 47.4.10 包逐序列校验）：

1. `BaseSpawner.load` 先读 `Delay`，再把 **`SpawnData` 写入当前项（nextSpawnData）**，最后读 `SpawnPotentials`。
2. `serverTick`：`Delay==-1` 时才先重抽候选；**BiC 五个目标笼模板 `Delay=0` → 首次尝试即当前实体**。
3. 重置（`delay()`，重抽候选）只在 **成功一批 / 附近同类≥MaxNearbyEntities / 实体类型缺失** 时发生；**仅放置谓词反复失败不会重置**。
4. 推论：口袋内瞭望塔顶笼若不安之魂一直失败，就**永远停在不安之魂、恼鬼不参与**；这与"塔顶笼要分开记录首次与后续怪种"的合测要求一致。神化 `SpawnerLogicExt` 同语义（`failedPlacementAdvancesPool:false`、`initialDelayMinusOneResets:true` 已核实）。

## 二、三种方案比较

| 方案 | 内容 | 结论 |
| --- | --- | --- |
| A 仅适配原始维度/群系条件 | 让口袋满足原谓词（维度=主世界 / 群系=灵魂沙峡谷或平原） | **全部不可行**：猎犬丘谓词硬性要求维度=主世界，无法按实例适配；改岛群系为平原/灵魂沙峡谷会破坏桥接名册注入目标 `dangerous_black_void` 与自然补刷假设，且灵魂沙峡谷是下界群系 |
| B1 实例内替换候选（换实体） | 把笼的当前项换成其他实体 | **不推荐**：猎犬丘唯一可用变体 `dread_hound_not_despawn` 不随距离消失→累积（禁止把常驻变体当无限补刷）；不安之魂/衰朽骷髅无同内容变体；`baby_skeleton_minion` 是受管仆从 ID（共享额度），不能放笼 |
| **B2 当前项加自定义生成规则（推荐）** | 实例内只给该笼的 `SpawnData` 写 `custom_spawn_rules`（block 0..0、sky 0..4） | 原版与神化两条路径都优先读该规则（`SpawnData.m_186574_`→块光/天光区间，已核实），**保留普通实体与原版距离消失**；区间与口袋固定白昼下原始谓词的可通过集合一致且不更宽 |
| C 保留原笼+有限遭遇 | 笼保持惰性，另按预算投放有限怪物 | 可行但需先过实体预算审查（dread_hound 未审；不安之魂属 P2 隔离），且失去可再生笼。作为 B2 的回退 |

## 三、五笼建议

| 笼 | 建议 | 最小作用范围 | 依据（API/字节码） | 保守失败 | 需实机确认 |
| --- | --- | --- | --- | --- | --- |
| 猎犬丘 (2,0,3) 普通猎犬 | **B2** | 该实例首次生成时只改这一个笼的 `SpawnData.custom_spawn_rules` | `DreadHoundSpProcedure` 谓词要求维度=主世界（已核实）；自定义规则旁路谓词；普通猎犬无持久化覆写→原版距离消失 | 补丁前核对当前项/空候选/无已有规则；不匹配→跳过，笼保持惰性（现状） | 笼出普通猎犬、距离消失、重载保留、神化 tile 读取规则；DREADHOUNDSPAWN 不再门控该笼（记录偏差） |
| 瞭望塔 (4,10,4) 不安之魂 | **B2** | 同上，单笼 | 非主世界分支仅允许灵魂沙峡谷（已核实）；灯笼照亮 18/49 候选格→自动折减到黑暗格 | 同上 | 出怪、白昼退场被 P2 守卫抑制、距离消失、灯笼区折减 |
| 瞭望塔 (3,31,6) 不安之魂→恼鬼 | **B2（只写当前项，候选表不动）** | 同上，单笼 | `Delay=0`→首批=当前项（已核实）；补丁使当前项成功→重置→恼鬼按原版黑暗规则参与（开窗区折减） | 同上；候选表原样保留轮换语义 | 首批确为不安之魂、重置后恼鬼、开窗区折减、重载保留 |
| 黑暗塔 (14,2,12) 幼年骷髅 | **B2** | 同上，单笼 | 非主世界回退仅灵魂沙峡谷/平原（已核实）；塔内 0/49 亮、0/49 露天→干净出怪；笼 ID≠受管仆从 ID，额度无关 | 同上 | 出怪、与首领召唤链并存、重载保留 |
| 黑暗塔 (6,9,8) 衰朽骷髅 | **B2** | 同上，单笼 | 同上；掉落 bone+shattered_skull（低阶） | 同上 | 出怪、重载保留 |

补丁规格（全部五笼）：`custom_spawn_rules = {block_light_limit:{0..0}, sky_light_limit:{0..4}}`。理由：口袋固定正午，露天格天光 15→被 sky 上限拒绝（与原始谓词一致）；封闭格天光 0、块光≤0（block 0..0）→与原谓词"封闭须全暗"一致。**不更宽、不放行原始谓词会拒绝的位置**。

## 四、评估维度（逐笼已入清单）

- **神化改造**：`ApothSpawnerTile` 读档走原版 load；`SpawnerLogicExt.checkSpawnRules` 优先读自定义规则（已核实）；五笼原件无 `ignore_conditions/ignore_light` 改造；silk 等级配置（`spawnerSilkLevel`）搬运笼时保留 tile NBT。
- **搬运及复制**：silk-touch 搬运保留补丁；非 silk 破坏即销毁，无复制路径；搬到主世界的笼保持保守区间（不会在原谓词不允许处生成）。
- **数量累积**：全部用普通实体（无持久化覆写→距离消失）；`MaxNearbyEntities=6` 是单次尝试的 AABB 检查而非总限（已核实）→累积由距离消失约束；**不使用任何常驻变体**。
- **战利品滥刷**：猎犬=monster_skin/flesh/gnawed_bones（低阶）；不安之魂=chain+ethereal_spirit（中阶，标注刷取面）；幼年骷髅无掉落表；衰朽骷髅=bone+shattered_skull（低阶）。无进度关键材料。
- **存档重载**：`custom_spawn_rules` 是 `SpawnData` 编解码字段→随 tile 存档；补丁只在首次生成写入，重进不重放、不复制。
- **其他模组否决**：自定义规则跳过 `SpawnPlacements.checkSpawnRules`（谓词+放置事件层），但 **Forge `checkSpawnPositionSpawner` 仍在两条路径后触发**（PositionCheck 事件+Mob.checkSpawnRules+checkSpawnObstruction，binpatched 字节码已核实）→ 其他模组保留否决权；和平检查在分支之前。**无全局 ALLOW、无按位置猜测来源**（补丁按 结构集+笼坐标+当前项内容 三重核对，仅作用于目标实例）。

## 五、风险与待实机

- 偏差记录：自定义规则旁路谓词后，对应游戏规则（DREADHOUNDSPAWN 等）不再门控该笼；默认全开，改动罕见。
- 顶笼轮换依赖"首批成功后重置"——实机须确认首批确为不安之魂（而非重抽恼鬼），这是本轮模型修正的关键验收点。
- 瞭望塔灯笼折减使不安之魂只出在黑暗格；合测时记录实际出怪频率。
- 神化 `ignore_light/ignore_conditions` 若被玩家后加改造，自定义规则会被旁路或放宽——原件无改造，合测前不启用改造路径。
- 本方案是离线设计，实施由 Codex 在既有试点管线内完成（不改游戏逻辑、不全局放行）。
