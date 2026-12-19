# B4 战利品自动化访问与双箱首开专项审查

2026-12-19 · 基线 `9267e43`（`main`）。静态审查：只读核对 1.20.1 原版字节码（joined SRG jar）、桥接源码（`TechSupplyFillMixin`/`GemFill`/`TechSupplyPilot`/`GemAppendMixin`/`GemScopeMixin`）与 Apotheosis 原件。不启动游戏、不改实例、不改桥接源码。

**一句话结论**：1.20.1 的战利品在 `RandomizableContainerBlockEntity.unpackLootTable`（`m_59640_`）里展开，玩家打开走 `createMenu → unpackLootTable(player)`（带运气与 THIS_ENTITY），而**漏斗、比较器、破坏、Create 机械等自动化路径经 `Container` 访问方法以 `null` 玩家触发首次填充**（无运气）。双箱是两个独立 `ChestBlockEntity`，各自持有独立 LootTable，**每半各填充一次**。现有 `TechSupplyFillMixin` 挂在 `LootTable.fill`（覆盖所有路径），`GemAppendMixin` 挂在神化 `GemLootModifier.doApply`（只玩家路径触发）。

## 一、战利品填充路径（已验证）

`RandomizableContainerBlockEntity`（普通箱/双箱/木桶的基类）通过 `m_59640_`（`unpackLootTable`）→ `LootTable.m_287188_`（`fill`）展开战利品，并在填充后把 `LootTable` 字段置空（只填一次）。`m_59640_` 的调用者有两类：

| 调用者 | 方法 | 玩家 | 触发 |
| --- | --- | --- | --- |
| 玩家打开 | `m_7208_`（`createMenu`） | 是（运气 + THIS_ENTITY） | 是 |
| 自动化（5 个访问方法） | `m_7983_` isEmpty / `m_8020_` getItem / `m_7407_` removeItem / `m_8016_` removeItemNoUpdate / `m_6836_` setItem | 否（`aconst_null`） | 是 |

容量查询 `m_6643_`（`getContainerSize`）**不解包**（纯返回 27，无 `m_59640_` 引用）；`clearContent` 不解包。木桶不重定义访问方法，继承同一套行为。

## 二、各访问类型是否触发首次填充

| 访问方式 | 调用路径 | 是否触发首开 | 玩家上下文 | 状态 |
| --- | --- | --- | --- | --- |
| 玩家打开 | createMenu → unpack(player) | 是 | 是 | 已验证 |
| 漏斗抽取 | 箱子 removeItem → unpack(null) | 是 | 否 | 已验证（HopperBlockEntity + 访问方法） |
| 比较器读取 | getItem → unpack(null) | 是 | 否 | 推断（比较器经 Container.getItem） |
| 破坏掉落 | dropContents → removeItemNoUpdate → unpack(null) | 是 | 否 | 推断（dropContents 经 removeItemNoUpdate） |
| Create 机械访问 | IItemHandler(InvWrapper) → getItem/removeItem/setItem → unpack(null) | 是 | 否 | 推断（Forge InvWrapper 标准行为，具体方法待实测） |
| 容量查询 getContainerSize | 不解包 | 否 | — | 已验证 |
| isEmpty 查询 | unpack(null) | 是 | 否 | 已验证 |

**关键区分**：`getContainerSize`（纯容量）不触发填充，但 `isEmpty` 会触发（它要先展开才能知道是否有货）。Create 的容量探测若走 `getContainerSize` 不触发；若走 `isEmpty`/`getItem`（含 `simulate` 的抽取）会触发——`InvWrapper.extractItem(simulate=true)` 仍先调 `getItem`。

## 三、模拟提取、容量查询与结算

- **容量查询**（`getContainerSize`）不消耗战利品、不触发结算。
- **模拟提取**（`IItemHandler.extractItem(simulate=true)`）仍会先 `getItem` → 触发 `unpackLootTable(null)` → **提前消耗首次填充**，但不会真正取走物品。
- **isEmpty** 会触发填充。

因此自动化在玩家首开之前“探测”容器（尤其 Create 的模拟抽取）就会把 `LootTable` 置空，之后玩家再打开**不会重抽**。

## 四、双箱两半分别填充

`ChestBlock` 用 `DoubleBlockCombiner` 把两个 `ChestBlockEntity` 组合成单个 `Container`；每个 `ChestBlockEntity` 都继承 `RandomizableContainerBlockEntity`，**各自持有独立 `LootTable` 与 seed**。因此：

- `LootTable.fill` 每半各触发一次，`GemFill`/`TechSupply` 钩子每半各执行一次。
- 现有 `GemFill.before` / `TechSupplyPilot.afterFill` 按 `box.getBlockPos()` 逐位置戳记，**不会重复结算**（每半一个独立戳记）。
- **风险**：若索引阶段只戳记了双箱的“主半”，另一半会漏记；若两半都被戳记但某一半 `getBlockEntity(pos)!=box` 校验失败，会警告跳过。需要确认结构实际是否生成双箱及索引是否覆盖两半。

## 五、现有 Mixin 注入位置与兼容建议

| Mixin | 挂点 | 覆盖范围 | 玩家门控 |
| --- | --- | --- | --- |
| `TechSupplyFillMixin` | `LootTable.fill`（`m_287188_`）前后 | 所有开箱路径（玩家 + 自动化） | 否（奖励在 index 阶段已预决定，`afterFill` 只兑现） |
| `GemAppendMixin` | 神化 `GemLootModifier.doApply` | 神化宝石追加 | 是（`findPlayer` 为空直接返回） |
| `GemScopeMixin` | `LootContext` 挂 `GemFill.Scope` | 跨修饰器/填充共享单次宝石账单 | — |

**兼容结论**：两者在不同层（原版 `LootTable.fill` vs 神化 `GemLootModifier.doApply`），不冲突。

**核心风险与建议**：

1. **自动化空运气（中）**：自动化路径以 null 玩家填充，导致首开战利品无运气、无 THIS_ENTITY；若自动化先于玩家，宝石修饰器 `findPlayer` 为空 → **不追加宝石，但 LootTable 已置空 → 玩家后续打开不补发**。建议：首开前阻断自动化访问，或在 `GemFill`/`TechSupply` 钩子里区分“玩家首开”与“自动化首开”，自动化首开时保留首开标记待玩家真正打开再结算。
2. **双箱半箱（中）**：每半独立填充，按位置戳记不重复，但要求索引阶段覆盖两半。建议：索引阶段对每个 `BlockPos` 独立戳记，`afterFill` 的 `getBlockEntity(pos)==box` 校验保留。
3. **容量查询与模拟提取（低）**：`getContainerSize` 安全、`isEmpty`/`getItem` 危险。建议：自动化侧避免在首开前用 `isEmpty`/模拟抽取探测箱子。
4. **宝石玩家门控（低）**：宝石只玩家路径生成，自动化首开不吃宝石但会“吃掉”首开。建议在首开接入点统一按玩家判定。

## 已验证 / 推断 / 待实测

- **已验证（字节码）**：`unpackLootTable` 五访问方法 null 玩家 + `createMenu` 玩家；`getContainerSize` 不解包；`HopperBlockEntity` 引用 `unpackLootTable`；`ChestBlock` 使用 `DoubleBlockCombiner`；`GemLootModifier.doApply` 依赖 `findPlayer`；两个 Mixin 挂点。
- **推断**：比较器/破坏/Create 的具体调用链（基于原版与 Forge 标准行为，未逐一验字节码）。
- **待实测**：WDA 结构是否实际含双箱；Create 机械访问具体调用的 Container 方法；破坏掉落是否触发首开；自动化首开吃掉宝石的实机复现。

## 复算

仓库根目录，Node 17 + JDK 17（`JAVA_HOME` 指向 JDK 17）。`MOZU_MC_SRG_JAR` 默认本地 joined SRG jar，`MOZU_APO_JAR` 默认 `C:/mods/Apotheosis-1.20.1-7.4.8.jar`：

```text
node work/l13/loot-access-review/audit.cjs --write   # 显式重建 results.json
node work/l13/loot-access-review/audit.cjs           # 只读比对，漂移即失败
node --test work/l13/loot-access-review/audit.test.cjs
```

测试 9 项全通过（0 跳过）：字节码（null 玩家解包、容量不解包、漏斗/双箱/宝石 findPlayer）、访问矩阵、注入点、风险清单、结果复算、缺原件即失败。
