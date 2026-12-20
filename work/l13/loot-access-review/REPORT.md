# B4 自动化访问与双箱首开

2026-12-20 · DS 基于 `9267e43` 提交 `b966e75`，合并复核包含 `54d2f70` 的[整栋结算](../loot-budget/settlement/REPORT.md)。只做静态核对、编译和离线回归，未启动游戏。

**以原容器首次实际填充为准。** 在符合条件的已登记箱位，玩家打开、漏斗读槽和机械模拟读取共用一笔结算。无玩家时仍要扣除实际入槽物资。神化追加宝石另有玩家条件，不能把无宝石理解为没有填箱。后来的玩家不补抽，也不为自动化另留一笔奖励。

## 检查对象与边界

[审查脚本](audit.cjs)核实 1.20.1 joined SRG、Forge 47.4.10 的补丁版 SRG、Create 6.0.8、Apotheosis 7.4.8 与 WDA 2.1.58 的指纹。[结果](results.json)列出路径、模板坐标与待测风险。方法名采用本版 SRG 或模组原名。下表指服务器上仍有待展开战利品表，且实际到达所列分支的容器。箱盖遮挡、锁定、观察者权限、机械过滤、区块状态和其他模组拦截均可能改变能否到达该分支。

| 访问 | 核实的路径 | 首次填充影响 |
| --- | --- | --- |
| 玩家开单箱或桶 | `m_7208_` 通过检查后取 `Inventory.player` | 展开当前箱表，带玩家与运气 |
| 玩家开双箱 | `ChestBlock$2$1.m_7208_` 先检查两半，再分别向两个箱实体传入玩家 | 每个未展开半箱独立填充，已经展开的一半不会重抽 |
| 单纯查询容量 | 箱桶 `m_6643_` 返回 27，组合库存求和。标准 `InvWrapper.getSlots` 和 `getSlotLimit` 不读物品 | 不触发 |
| 读取或改槽 | `isEmpty`、`getItem`、`removeItem`、`removeItemNoUpdate`、`setItem` 都直接传 null 给 `m_59640_` | 可触发无玩家填充。`clearContent` 不走该调用 |
| 比较器 | `ComparatorBlock.m_7312_` 经方块状态 `m_60674_` 调 `m_6782_`，箱和桶最终到 `AbstractContainerMenu.m_38938_` 逐槽 `getItem` | 成功取得完整组合库存时可展开两半 |
| 破坏后原容器撒落 | 换为不同方块进入 `m_6810_`，调用 `Containers.m_19002_ → m_18986_ → getItem` | 读取被移除位置，不能据此推断另一半必然展开。桥接是否仍认得原方块实体需实测 |
| Forge 漏斗 | `HopperBlockEntity.m_155552_` 优先尝试 `VanillaInventoryCodeHooks.extractHook`，来源有能力时逐槽模拟提取 1 件，条件满足才真正提取。回退路径 `m_59354_` 先读后移除 | 探测就可能填箱，无需搬出物品。漏斗自身调用解包不能证明上方来源已展开 |
| 标准能力包装 | `InvWrapper.extractItem` 数量为零提前返回，正数量先读再判断模拟。`insertItem` 空栈提前返回，非空栈先读已有物品 | 模拟可提前填箱，无实际搬运。此结论限核对过的包装器 |
| Create 机械臂 | `getDistributableAmount` 模拟，`collectItem` 实取，`ArmInteractionPoint.extract` 转交物品处理器 | 标准箱桶读槽可提前填箱，`getSlotCount` 单查槽数不会 |
| Create 漏斗、溜槽 | `FunnelBlockEntity` 经 `InvManipulationBehaviour.extract`，`ChuteBlockEntity.handleInput` 按模式提取，`ItemHelper.extract` 读取槽位并可模拟提取 | 进入实际读槽分支才有影响。未覆盖移动结构、虚拟库存或自定义处理器 |

## 结算时序

1. `RandomizableContainerBlockEntity.m_59640_` 先取表，随后把 `f_59605_` 清空，再构造参数并调用 `LootTable.m_287188_`。所以桥接在填箱时检查到仍有 `LootTable` 字段会拒绝该来源。不能靠保留标记等玩家稍后再开，原表已经展开。
2. 无玩家的标准路径只传位置，不加玩家运气及 `THIS_ENTITY`。神化 `GemLootModifier.doApply` 还要通过表匹配和概率检查。`GemLootPoolEntry.findPlayer` 依次查四个上下文键，均未找到玩家才返回 null，此时原列表直接返回。玩家站在附近不会自动加入上下文。只对这一追加来源作结论，其他来源仍可能产生宝石。
3. Forge 全局修改器完成后，原版先找空槽，`TechSupplyFillMixin` 在拆栈分槽前接入 `GemFill.before`，正常与溢出返回时都调用 `GemFill.after` 和 `TechSupplyPilot.afterFill`。宝石追加由 `GemAppendMixin` 按单次 `LootContext` 记录。只对符合来源检查的箱位结算。其他机制若直接写入物品或走自定义填箱，不能仅凭此挂点保证覆盖。
4. WDA 放置记录实际写入的坐标，按区块去重，先修旧表再索引每个箱位。双箱没有合并成一张凭据。两半可以属于同一实例但使用不同表、种子与权重。`CompoundContainer.getItem` 按槽选半箱，`isEmpty` 在前半非空时短路。玩家之后打开可能只展开另一半。不能要求一次菜单只出现一笔日志。
5. `playerContext` 仅表示 `THIS_ENTITY` 是玩家类型，不能用来锁定触发设备或真人。没有通过来源检查的填充保留原生行为，不保证入账。维持原有自动化和共享箱规则，不拦截探测。

## 模板核对

按同一模板内的朝向、左右配对、相邻坐标和每半表名检查。统计为文件内记录，模板可能轮换、拼接或重复放置。

| 模板目录 | 文件 | 单箱 | 桶 | 双箱对数 | 两半不同表 | 无表箱桶 | 旧表位置 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| bandit_towers | 26 | 37 | 48 | 7 | 4 | 6 | 5 |
| shiraz_palace | 42 | 62 | 66 | 0 | 0 | 6 | 0 |

强盗塔 `bandit_towers_roof_terminator_0.nbt` 含 4 对普通表与宝藏表混合的双箱。`crossing_5`、`part_0` 和上述屋顶另各有 1 对普通表双箱。另有 5 个[旧表位置](../WDA_LOOT_REPAIR.md)需在索引前处理。宫殿未见预设左右半箱，不能排除拼接或玩家改造发生变化。

## 低频合测与复算

沿用[整栋合测步骤](../loot-budget/settlement/REPORT.md)。先留一对双箱作玩家首开对照，另一对接漏斗或机械臂。查 `Gem pilot half` 同一实例的两处坐标、`side`、`expectedPeer`、`table` 与 `signed`，再逐位置核对首次填充、物资与宝石扣款。邻居坐标来自本半箱的方块状态，不会读取相邻区块，单条记录不证明对侧已签发。没有双箱样本就标未观测。重载后查同坐标不重抽。比较器和破坏各用不同未开原箱，留意来源失效、先前方块更新和额外触发。

按[依赖说明](../../../DEPENDENCIES.md)准备 JDK 17、Node 和原件，设置 `MOZU_MODS` 指向锁定模组目录。可单独指定 `MOZU_MC_SRG_JAR`、`MOZU_FORGE_SRG_JAR`、`MOZU_CREATE_JAR`、`MOZU_APO_JAR`、`MOZU_WDA_JAR`。在仓库根目录执行以下检查，需重建结果时才给第一条命令追加 `--write`。

```text
node work/l13/loot-access-review/audit.cjs
node --test work/l13/loot-access-review/audit.test.cjs
```
