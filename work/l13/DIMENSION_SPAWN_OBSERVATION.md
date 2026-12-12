# 下界与末地自然刷怪观测系统

2026-12-12 · 代码端静态交付。实现 `DimensionSpawnWatch` + `DimensionSpawnTrace`（diagnostics），复用 `PocketSpawnWatch/PocketSpawnTrace` 的逐次尝试管线与结局分类，并扩展 `NaturalSpawnObservationMixin` / `SpawnAdditionObservationMixin`。未安装、未实机；正式候选池与自然入口关闭；未改动任何平衡参数、未清空任何模组注入。

## 1. 观测范围与默认关闭

- 窗口按**维度白名单**（默认 `minecraft:the_nether` + `minecraft:the_end`），可选 `--biome` 与 `--entity` 过滤。每份统计按 **维度 × 群系 × 实体 ID × 类别** 分桶，另含**生成来源**（NATURAL 逐次记录；非 NATURAL 位置检查按来源计数）。
- 只有 4 级管理员在**显式标记的可丢弃开发存档**（`expedition-development-world.json`）里执行 start 才激活。未激活时所有挂接只做一次 null 检查后返回，不读世界、不分配对象。
- 所有监听**只读**：不改事件结果、不改候选列表、不写世界（契约测试钉扎）。观测运行与未观测运行的游戏逻辑完全一致。

## 2. 命令

| 命令 | 作用 |
| --- | --- |
| `/expedition test natural start [维度 ...] [--biome id] [--entity id]` | 开始观察；无维度参数时默认下界+末地 |
| `/expedition test natural stop` | 结束窗口（待定尝试按现状落定） |
| `/expedition test natural status` | 摘要：范围、服务端刻区间、类型检查数、成功生成数 |
| `/expedition test natural export` | 导出完整 JSON 报告到 `expedition_reports/natural-spawn-<uuid>.json`（不关闭窗口，可多次导出） |

同一时刻只允许一个自然观测窗口；口袋观测窗口（`/expedition test respawn`）与之独立、可并存。

## 3. 统计字段与归因

### 3.1 一次 NATURAL 尝试的观测点（来自锁定 Forge 1.20.1 字节码核实）

1. **类别尝试** `categoryAttempts`：`NaturalSpawner.spawnCategoryForPosition(MobCategory, ServerLevel, BlockPos)` 入口。此后先做位置搜索、找玩家、距离/出生点/自然刷怪允许检查。
2. **候选表快照** `candidateLists`：`LevelEvent.PotentialSpawns` 事件里读取实际表（实体、权重、组大小），按 (tick, 位置, 类别) 去重（`mobsAt` 每次选择跑两次、区块生成跑一次）。**权重是观测时刻的表值，不是生成概率。**
3. **抽取** `selections` / `emptySelections`：`getRandomSpawnMobAt` 返回非空或空。空=水环境 0.98 丢弃或空表。
4. **类型检查** `typeChecks`：候选进入 `isValidSpawnPostitionForType`。结局分类沿用口袋分类法：
   - `BEFORE_PLACEMENT`：未到 SpawnPlacementCheck（类别/距离/canSpawnMobAt/落点类型检查先失败）；
   - `NATIVE_PREDICATE`：放置谓词（BiC 的自定义过程）本身返回 false；
   - `OTHER_PLACEMENT_DENIAL`：SpawnPlacementCheck 被某监听器 DENY（**无法指认具体监听器**）；
   - `AFTER_PLACEMENT`：谓词与事件都通过但类型检查仍失败（无碰撞 AABB 等）；
   - `BEFORE_POSITION`：过了类型检查但没到位置检查（生成谓词/实体创建失败）；
   - `POSITION_RULES`：位置检查失败且无 DENY 票（脱刷距离、遮挡等回退规则）；
   - `OTHER_POSITION_DENIAL`：PositionCheck 被 DENY（同样不指认监听器）；
   - `FINALIZE_CANCELLED / JOIN_CANCELLED / ADD_FAILED / ADD_UNCONFIRMED / SPAWNED / ADDED_OUTSIDE`：与口袋分类一致，`addEntity` 返回值为最终写入证据。
5. **选择缺口** `selectionGap` = 类别尝试 − 抽取（含空抽）= 在候选表滚动前死亡的尝试（位置搜索/玩家/距离/出生点/自然允许规则）。**不拆解内部原因**（如实记录限制）。
6. **非 NATURAL 位置检查** `nonNaturalPositionChecks`：按来源（SPAWNER/STRUCTURE/CHUNK_GENERATION/RAID/…）× 实体计数，把刷怪笼与结构预置与自然生成分开。

### 3.2 每次尝试的证据字段

tick（该维度游戏刻）、维度、群系、类别、实体、来源、x/y/z、`maxLocalRawBrightness`、`canSeeSkyAbove`（+1 格天空可见，与 BiC 谓词同款读数）、`distanceToPlayerSquared`、placementDefault（谓词结果）、placementSpawnType、finalPlacementVote、finalPositionVote、outcome；成功时保留 UUID。

### 3.3 已记录的归因限制（报告 limitations 字段逐条列出）

- 选择缺口内部原因不可分；候选表快照含区块生成路径的列表查询（已去重，去重表有界，极端情况下可能丢弃个别列表）；事件 DENY 不指认监听器；亮度在类型检查钩子采样一次，与谓词读数是同一 tick 同位置的近似；`--entity` 过滤时空抽不计数，selectionGap 是上界。

## 4. 与既有机制的隔离（已验证/静态论证）

- **口袋独立补刷**：不读口袋状态、名册或 DD 注册表；`dangerous_black_void` 不在默认维度白名单。
- **BiC 原始群系注入、神化强化、口袋名册**：全部保留，本轮无任何权重/规则改动。
- **主世界守卫** `OverworldSpawnGuard`：语义不变；观测不设任何票。
- **建筑自带怪/刷怪笼/结构/袭击/转化/命令**：非 NATURAL 路径不进入逐次尝试管线，仅按来源计数。

## 5. 验证

- 全量 Gradle build 通过：**565 项测试，0 失败、0 错误、0 跳过**（原 540 + 本批 25：DimensionSpawnTraceTest 10、NaturalObservationArgsTest 9、DimensionSpawnHookContractTest 6；另修订 PocketSpawnHookTest 支持 void 目标处理器）。
- 契约测试钉扎：PotentialSpawns / SpawnPlacementCheck 事件面、NaturalSpawner 四个目标方法签名、LevelReader 亮度/天空读数、观测监听器不调用任何变更方法、mixin 六处注入点存在；PocketSpawnHookTest 对 `m_151612_`（3 参 spawnCategoryForPosition）与 `m_220429_`（getRandomSpawnMobAt）在 TSRG 映射中的存在性逐项核对。
- JAR `expedition-dimdoors-bridge-0.3.0-dev.jar`：976291 字节，SHA-256 `fae370001e55b7a808e0b98cb1d9bcceacc87833c9afb9be32ab5db54baaab01`。未安装、未实机。

## 6. 下一轮集中实测方案（本轮不开游戏）

### 6.1 前置

- 隔离实例安装本批桥接（指纹如上）；`expedition-development-world.json` 标记存档；正式候选池与自然入口保持关闭；停用旧 `pocket-creeper-control/deny` 与 `l13-natural-respawn-test` 数据包（同 2026-12-11 步骤），保留维度高度包。
- 每个样区统一：普通难度、创造模式站位、自然刷怪开启、观察 ≥10 分钟并记录站位坐标与玩家距离。

### 6.2 样区（每个样区 start→记录→stop→export 一轮）

| 样区 | 关注 |
| --- | --- |
| 下界荒地 nether_wastes | 骨妖/火光（无光照门）候选与入场；僵尸猪灵/恶魂基线 |
| 玄武岩三角洲 basalt_deltas | 骨妖；恶魂/岩浆怪基线 |
| 绯红森林 crimson_forest | 火光；猪灵家族基线 |
| 诡异森林 warped_forest | 幻影苦力怕（w8）候选、谓词、事件拒绝与入场；原版末影人 |
| 灵魂沙峡谷 soul_sand_valley | 八种 BiC 骷髅系 + 唤骨者；原版骷髅/恶魂基线（首轮补测） |
| 末地主岛 the_end | 负例：幻影苦力怕候选表存在但空间条件应为 0（对照外岛） |
| 末地外岛中型岛屿 end_midlands | 幻影苦力怕候选、抽中、遮荫落点、成功入场与 UUID；末影人基线 |
| 末地城周边（可选） | `nonNaturalPositionChecks` 里 CHUNK_GENERATION/结构来源的潜影贝与结构怪 |

### 6.3 判定

- 每样区报告含 `categoryAttempts`、`candidateLists`（真实表与权重）、`selections`（分实体）、`typeChecks`、`outcomes` 分布、`selectionGap` 与非 NATURAL 计数；
- 末地中型岛屿成功判据：幻影苦力怕 `SPAWNED>0` 且 `finalPositionVote!=DENY`，末影人 `SPAWNED>0`；主岛判据：幻影苦力怕 `typeChecks=0` 且 `selections=0`（其空间条件在主岛不通过 → 顶多出现在候选表，不应有抽中后的类型检查）；
- 诡异森林判据：幻影苦力怕 `NATIVE_PREDICATE` 与 `SPAWNED` 都有记录（黑暗处通过谓词）；
- 所有样区：`nonNaturalPositionChecks` 用于把结构/刷怪笼来源与自然生成分开，出现异常来源单列排查。

### 6.4 口袋回归

- 在同一启动中用 §7.5 步骤在二级营地跑僵尸 ALLOW / 苦力怕 DENY 对照，确认观测系统挂接未改变名册行为（`/expedition test respawn start/stop` 与 `audit snapshot` 输出与 2026-12-11 结论一致）。
- 剩余名册等级、多人、整体平衡仍留后续轮次。

## 7. 交接

文档入口：本文件；实现 `DimensionSpawnWatch/DimensionSpawnTrace`、`NaturalObservationArgs`；命令在 `AcceptanceCommands` 的 `/expedition test natural`；监听器注册于 `ExpeditionBridge`。证据与复现同仓库约定（不随源码上传运行日志、存档与安装回执）。
