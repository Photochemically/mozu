# 跨维度安全返回与自然入口选址（2026-12-12 实现批次，静态交付）

依据 FORMAL_TIERS.md「实施前审查：主世界硬编码改动点」的 17 项清单，按先 C（旧档与锚点）→ B（返回链路）→ A（入口放置）→ D（分配与保护）的顺序实现。三维度门型权重复用 Codex 已入库的 `DimensionDoorProfile`，未重新设计；余烬/回响门方块未注册，其候选位置本轮跳过放置并保留尝试记录，待 Codex 注册后接入。

## 第一阶段：跨维度安全返回

### 来源锚点（per-player）

- `PortalRecord.bindReturnAnchor` 允许任意非空维度的锚点（Site 已携带 dimension，序列化格式不变）。旧档主世界锚点按主世界解释，重载无需迁移。
- `TravelOperation` 移除"锚点必须主世界"的构造校验；返回方向（非 entering、非 living）的落点必须位于**锚点维度**，进图方向仍必须落在 `dimdoors:dungeon_pockets`，边狱落点仍为 `dimdoors:limbo`。
- 多人隔离：锚点本就按玩家 UUID 分记（`returnAnchors`），两名玩家可分别绑定不同来源维度与入口；死亡、断线、重启时旅程账本（TravelLedger）按既有语义保留 PREPARED 操作，重试不重抽结果。

### 返回落点与回退

- `ManagedTransit.leave` 改调 `SafeLanding.source(player, anchor, seed)`，按锚点维度分派：
  - 主世界：原行为完全保留（3×3 区块搜索 + 出生点 5 格半径回退）。
  - 下界：3×3 区块搜索，落点额外要求**熔岩净距**（脚下一格、脚部与头部一格内、下方两格内无熔岩）；失败后扩大到 5×5 区块再搜（来源维度内安全回退），仍无则保留传送记录、允许稍后重试（玩家原地不动）。
  - 末地：3×3 区块搜索，落点额外要求**3×3 实心地面**（防止落在岛缘孤块上坠入虚空）；失败后同样扩大搜索再回退。
  - 未知维度：保守拒绝，保留记录。
- 边狱分流 `ManagedTransit.divert` 按锚点维度写 DD 的玩家 rift 指针（`setOverworldRift` 接收完整 Location，DD 5.4.4 中该字段的唯一公开消费方是管理命令，无主世界假设——已反编译核对）；边狱落点、边狱概率（3%/2%、5%/3%）、金门零概率与关闭机制、玩家自建空间规则均未改动。

### 存档兼容

- `ExpeditionSavedData` schema 6 → **7**：
  - 新键 `NaturalPolicies`（按维度保存 pin 的策略列表）与 `PendingChunks`（按维度保存待处理区块，避免不同维度同坐标区块键碰撞）。
  - 读旧档：schema 4～6 的 `NaturalPolicy` 与 `PendingNaturalChunks` 按主世界解释；schema 1～3 无自然入口数据。旧档保存后即以 schema 7 新格式写出。
  - attempts 集合仍全局（候选 UUID 跨维度唯一），校验放宽为"有 attempts 必有至少一份 pin 策略"。
- 诊断快照 `StateAuditSnapshot` reportSchema 1 → 2：participant 锚点字段改 `sourceAnchor`，同时保留 `overworldAnchor` 旧字段名（值相同），旧解析器不破。

## 第二阶段：跨维度自然入口与安全选址

### 计划与队列（三维度分别管理）

- 新增 `SourceDimensions`（维度字符串、白名单、计划盐）。
- `NaturalEntryPlan` 构造新增维度参数；**主世界盐为 0，候选布局逐字节不变**（既有 pending/attempt 与已放门兼容，由测试锁定）；下界/末地使用各自盐从同一世界种子推导独立布局，不与主世界共享候选。
- 门型：主世界继续从配置权重抽样（行为不变）；下界/末地从 `DimensionDoorProfile` 权重抽样，槽 0 为余烬/回响专属门——候选 `type=null`、`door=EMBER/ECHO`，放置时跳过（attempt 已消耗、位置保留），不进入未注册方块路径。
- `NaturalEntryEvents`：observed/queues/pin 标记改为 (server, dimension) 键，三个受管维度的 ChunkEvent 分别监听、分别入队；每 tick 每维度至多处理一个候选区块，主世界节奏不变；间距检查与"已放门过近"检查均限同维度。
- `NaturalEntryConfig`：`policy(dimension)` 按维度构造——主世界用配置权重，下界/末地用 profile 权重（region/min/max/distance 仍共用配置）；各维度策略在存档中独立 pin，不互相覆写。

### 选址规则

- `NaturalEntranceSite.safeForDimension(level,pos,dimension)`：共同保守检查（3×3 实心地面、三格空气、无岩浆块/仙人掌/细雪/营火、无结构引用、世界边界与已加载区块）不变；下界/末地追加：
  - **下界**：5×5 实心平台（门体+进出站位）；门柱 0..3 层与平台下方第二格无熔岩；至少一个主方向连续 8 格可步行实心地面（`NETHER_OPEN_GROUND_HORIZON`），熔岩海上的孤块、细柱与孤立小平台不满足。
  - **末地**：仅外岛（|x|>1024 或 |z|>1024，`END_MAIN_ISLAND_RADIUS`）；5×5 实心平台（远离岛缘）；门周围 5 格半径、-1..3 层内无折跃门方块。
  - 纯判定核心（`netherClearAt`/`endClearAt`）泛型化并参数化危险判定，活动世界适配层与测试夹具共用同一逻辑；检查只读已加载区块，不强制加载、不留区块加载票。
- `NaturalEntranceFactory`/`ManagedEntrancePlacement`：入口 Site 按实际维度记录；放置校验改三维度白名单 + 按维度地形检查；入口写许可与保护登记复用既有 `ManagedBlockWrites`/`EntranceWritePolicy`。
- `ManagedBlockWrites.protectedPosition` 白名单扩为三主维度 + 地牢维度；`NaturalGenerationRules.suppress` 扩为三主维度（enabled 时同时抑制三处的 DD gateway 与 WDA 自然结构）。

### 分配与恢复

- `WdaBuildQueue` 与 `NativeRoomProvider` 的口袋虚拟位置基准改按入口维度取源世界（DD 虚拟网格按源世界分区，已反编译核对 `VirtualLocation` 携带 world 字段、`DimensionalRegistry.pocketRegistry` 按世界分目录），深度 +1 语义与主世界平行；门入口在哪个维度，其口袋 rift 链就指回哪个维度。
- `StateAuditCommands` 的入口核对按入口维度取对应 ServerLevel（`server.overworld().getGameTime()` 仍是服务器时间，保持）。

## 验证

- 新增测试：SourceDimensionsTest（3）、CrossDimensionAnchorsTest（7）、NaturalEntranceSiteRulesTest（7）、SafeLandingRulesTest（2）、NaturalEntryPlanTest +5、NaturalEntryPersistenceTest +4、NaturalGenerationRulesTest +1、StateAuditSnapshotTest +1；schema 断言 6→7 的既有测试同步更新。
- 全量 **601 项测试通过，0 失败、0 错误、0 跳过**（原 572 + 本批净增 29），Gradle 编译、jar、reobfJar 成功。
- 未安装、未启动游戏、未启用正式候选池与自然入口。余烬/回响门方块注册、模型、动画、粒子与贴图归 Codex；本批仅保留候选槽位与跳过语义。

## 已知限制

- 下界开阔地面步数（8）与末地主岛半径（1024）为保守初值，待样例调校。
- 返回落点的下界/末地扩大搜索为 5×5 区块（80×80），阈值待实机观察。
- 专属门候选跳过=位置保留；若正式接入时希望立即补齐历史位置，需要迁移（本轮不做，避免改变已 pin 布局）。
- 诊断验收门（AcceptanceCommands/AcceptanceFixtures/GoldEntranceFactory）仍限主世界，跨维度诊断门待需要时扩展。
