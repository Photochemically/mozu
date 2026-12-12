# 下界与末地自然刷怪观测

2026-12-12 修订，导出格式 `reportSchema: 2`。仅在已标记的隔离开发世界中使用。未改 BiC、神化、主世界守卫、口袋名册或生成权重。

## 进档崩溃及复测

- **复现**　9c9e94d 在主世界加载已保存实体时，Forge 事件总线尝试把 DimensionSpawnWatch 的监听器强制转换为 PocketSpawnWatch 的监听器。无需执行观测命令即可触发，停服回调也报错。
- **原因**　EventBus 6.0.5 生成的包装类名只使用包名、监听类短名、方法名和事件短名。两个同包嵌套类都叫 Events，导致 joining、position、reload、stopped 同名。两个 tick 的事件类型不同。
- **修复**　改用 PocketSpawnEvents 和 DimensionSpawnEvents。SpawnWatchListenerTest 使用实际 Forge 命名函数复现冲突，再创建并调用两组未开启窗口的监听器。新旧 JAR 对照均有 15 个监听类、44 项订阅，冲突从 4 降至 0。离线调用未覆盖完整 ModLauncher 和真实事件对象。
- **下一次启动**　进入原隔离测试存档，先确认主世界实体正常加载。执行下方 start、status，完成样区观测、stop 和 export，再按原计划复测营地。退回主菜单后检查停服日志，重进确认 schema 7 持久化。未完成前不判通过。

## 1. 用途与操作

默认未开启。继承 `/expedition test` 的 4 级权限和 `expedition-development-world.json` 校验。每台服务器同时只有一个自然观测窗口，和单实例口袋观察相互独立。启动时不要求玩家身处目标维度，只有实际发生的刷怪流程能产生样本。

| 指令 | 作用 |
| --- | --- |
| `/expedition test natural start` | 同时观测已加载的下界与末地，保留所有实体，适合收集原版对照 |
| `/expedition test natural start minecraft:the_end --biome minecraft:end_midlands --entity born_in_chaos_v1:phantom_creeper` | 限定一次专项观察。维度可列多个，群系与实体各可选一个 |
| `/expedition test natural status` | 显示范围、服务端刻、类型检查和成功入场总数，提示计数截断 |
| `/expedition test natural stop` | 停止观察并结算尚无终局的尝试。停止不依赖聊天回显是否开启 |
| `/expedition test natural export` | 将当前快照写入存档的 `expedition_reports/natural-spawn-<uuid>.json`。不会停止，可重复导出 |

切换窗口前先 stop、export。重新 start 会替换已停止的窗口。全服数据包重载会关闭观察，服务器关闭会释放窗口，退出前记得导出。多次导出的同一窗口报告是累计值，不能直接相加。

## 2. 抽取与类型检查的区别

锁定 Forge 47.4.10 中，`spawnCategoryForChunk` 直接调用六参数 `spawnCategoryForPosition`（`m_47038_`）。三参数 `m_151612_` 不在常规区块刷怪调用链上。修订版在六参数方法首尾记录每次位置搜索。一次搜索可能抽取多次，一次抽取可能在多个落点做类型检查。分组统计如下。

| 字段 | 含义 |
| --- | --- |
| `categoryAttempts[].attempts` | 按搜索起点所在维度、群系和类别计数 |
| `searchesWithoutSelectionCall` | 本次搜索结束前从未进入抽取方法。直接跟踪调用，废弃旧的差值 `selectionGap` |
| `selectionCalls` | 按抽取位置统计进入并返回的抽取次数，可能跨越起点群系 |
| `emptySelections`、`selectionCallsWithoutTable` | 未抽出实体、未查询到表的调用数。两者可能重叠，例如水生类别提前返回 |
| `otherSelections` | 使用实体过滤时实际选中了其他实体的次数 |
| `candidateLists` | 只在 `getRandomSpawnMobAt` 内记录 `mobsAt` 经 Forge 处理后的返回表。排除成员位置复核，保留原顺序、重复条目、权重、最小和最大组大小。即使过滤实体也保留整张表作为背景 |
| `entities[].listSnapshotsPresent` | 包含目标实体的抽取表次数，同表重复条目只计一次，独立抽取即使同刻同位置也分别计数 |
| `selections`、`typeChecks` | 按实际抽取位置和检查位置分别统计，类别来自刷怪管线。同组成员可能跨群系。某群系有检查而无抽中时先核对相邻群系 |
| `nonNaturalPositionChecks` | 单列非 NATURAL 位置事件，按维度、检查位置群系、实体和来源汇总。只读已加载位置。没有经过该事件的结构直写等路径可能不可见，不能用它证明入场 |

无截断的同一抽取位置分组中，`selectionCalls` 应等于该组各实体 `selections` 合计加 `emptySelections` 和 `otherSelections`。不要跨阶段用减法反推缺失原因。

## 3. 逐次尝试与证据

`entities` 按维度、群系、实体和类别汇总。类型检查开始时读取游戏刻、位置、局部亮度、上方一格天空可见性、玩家距离平方。放置事件必须匹配 NATURAL、维度、坐标和实体类型。记录默认谓词和最终事件票。实体创建后跟踪同一对象，最终依据服务端 `addEntity` 返回值分类。

| 终局 | 可支持的结论 |
| --- | --- |
| BEFORE_PLACEMENT | 未到放置事件，例如距离、成员表复核或地面不合格 |
| NATIVE_PREDICATE | 默认谓词失败，最终为 DEFAULT |
| OTHER_PLACEMENT_DENIAL、OTHER_POSITION_DENIAL | 对应事件最终 DENY，不能由这一票推断具体监听器 |
| AFTER_PLACEMENT | 已过放置阶段但仍未通过类型检查，例如碰撞 |
| BEFORE_POSITION | 通过类型检查但未进入后续实体位置检查，例如局部能量限制或未创建实体 |
| POSITION_RULES | 位置检查失败且没有 DENY 票 |
| FINALIZE_CANCELLED、JOIN_CANCELLED | 观察到生成取消标志或入场事件被取消 |
| ADD_FAILED、ADD_UNCONFIRMED | 对象未写入或未取得写入结果，后者保留未知 |
| ADDED_OUTSIDE | 已写入，但维度或落点与原尝试不一致 |
| SPAWNED | 本次尝试的同一实体在目标维度和落点被服务端接受 |

最近 32 次尝试和 32 个成功 UUID 用于抽查，每个实体分组另留 `lastSpawn`。最后一条成功样本可用于核对 UUID、位置和票，即使后续产生许多拒绝。零次类型检查仅表示无该落点的检查证据。只有表中确有该实体、抽取发生且目标未抽中时，才能说明本窗口该分组“在表未抽中”。

## 4. 范围与开销

未开启窗口时回调提前返回。观察不修改事件票、列表或随机数。启用期间有记录与序列化开销，尚未实测 TPS。实体分组上限 2048、列表快照种类上限 256，类别和非自然分组各限 2048。任何超限均标记 `truncated` 并给出丢失记录数，总检查和总入场独立累计。遇到截断不能据缺行判定未生成，应缩小范围复测。只覆盖服务端主线程的对应管线，不推断独立脚本、嵌套替换实体或模组内部随机条件。

## 5. 静态验证

2026-12-12 复核 `b6fc271`（原 565 项）并修正后，JDK 17 离线定向测试 61 项通过。全量 Gradle `build` 含编译、测试、`jar` 和 `reobfJar` 成功，120 个测试类共 572 项，失败、错误、跳过均为 0。当前 JAR 993939 字节，SHA-256 `c2c9acee53464c57f5c7bb230a0a7e9e66e7f1ddb80ff2d4b5ace9453c316b42`。未安装、未启动游戏。

测试核对常规刷怪调用点的实际描述符、开发与生产映射、抽取与复核路径、跨群系和多抽、重复条目、过滤、溢出与口袋观测契约。测试不替代实机 Mixin 应用和同服多玩家验证。

## 6. 下一轮隔离合测

保留维度高度包，确认旧对照数据包已停用。保持正式池和自然入口关闭。使用普通难度、创造模式、自然刷怪开启。先执行 §1 的无过滤 start，按计划到达样区，记录各站起止刻和站位。目标是一次启动收集多个群系，首轮每个代表样区计划观察约 10 分钟。若需要严格的分时段数据，每站单独 stop、export 后再 start。未能覆盖的样区后续补足。

- **末地主岛负例**。幻影苦力怕存在于全群系注入中，可以抽中并接受类型检查。若到达自身谓词，应看到原生拒绝，预期同组 `SPAWNED=0`。未抽中、仅在放置前被拒或报告截断时不能判定谓词验证通过。出现实际入场时查位置、相邻群系和事件票。
- **末地外岛中型岛屿、诡异森林正例**。分别核对幻影苦力怕和原版末影人的 `SPAWNED` 与 `lastSpawn`。同时观察拒绝原因，不要求所有终局均出现。原版末地无天空光，露天无光位置也可采样。
- **其他下界样区**。灵魂沙峡谷观察八种 BiC 候选与原版骷髅、恶魂。下界荒地和玄武岩三角洲检查骨妖，荒地与绯红森林检查火光。区分自然入场与现存数量。
- **可选结构对照**。末地城附近单列非自然来源，不要求结构预置潜影贝必经位置事件。
- **口袋回归**。按 [主世界守卫 §7.5](OVERWORLD_SPAWN_GUARD.md#formal-roster-preflight) 原指令，复查二级营地苦力怕 DENY / 12 与僵尸 ALLOW / 100，导出目标实例的口袋快照。自然报告不替代单口袋证据。

暂不据静态权重下调怪物。其他名册等级、多人和整体平衡仍待验收。
