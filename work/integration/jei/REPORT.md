# JEI 兼容与物品信息系统 · 兼容性审查

2026-12-18。本批为整合包新增**可选** JEI 联动：仅补充物品信息页（information），不改配方、战利品、物品属性或游戏平衡。JEI 是新增可选依赖，单独记录；现有原件审查基线（`work/mod-audit/*`、`work/l13/audit/*`）保持不变，不因本批放宽任何旧版校验。

本报告全部结论来自对锁定 JAR 的离线字节码 / 索引 / 配方 JSON 检查，未启动游戏、未安装、未实机。静态验证范围与限制见文末。

## 一、版本与依赖核实（真实 API）

| 项 | 值 | 核实方式 |
| --- | --- | --- |
| Minecraft | 1.20.1 | 项目既定 |
| Forge | 47.4.10 | 项目既定 |
| JEI | 15.24.0.151（`jei-1.20.1-forge-15.24.0.151.jar`） | `META-INF/mods.toml`、`MANIFEST.MF` |
| KubeJS | 2001.6.5-build.26 | `work/mod-audit` 指纹 + `reference-versions.json` |
| Rhino | 2001.2.3-build.10 | 同上 |

JEI `mods.toml` 声明的依赖：

- `forge` `[47.0,)` 强制 → 与 Forge 47.4.10 相容。
- `minecraft` `[1.20.1, 1.20.2)` 强制 → 与 1.20.1 相容。

JEI `MANIFEST.MF` 的 `Specification-Version` 与 `Implementation-Version` 均为 `15.24.0(.151)`，与文件名一致。JEI JAR 的 SHA-256 指纹为 `11ee21888d321a697a9c6c23a10520eeb78b7962e3f481a28bb23a2fa52667a5`（隔离实例 `D:\臭名昭著怪先生\L13隔离测试\mods` 中的锁定副本，只读检查）。JEI 仅依赖 Forge 与 Minecraft，**无**对其他内容模组的强制依赖，作为可选客户端模组不会改写服务端规则。

## 二、KubeJS 的 JEI 集成接口（字节码核实）

KubeJS 2001.6.5-build.26 内置 JEI 集成（`dev/latvian/mods/kubejs/integration/forge/jei/`），与本批直接相关的是：

- `JEIEvents`：事件组，`EventGroup.of("JEIEvents")`，含 `INFORMATION` 事件处理器（`GROUP.client("information", …)`）。
- `InformationJEIEventJS`：构造入参 `mezz.jei.api.registration.IRecipeRegistration`；方法
  - `addItem(Ingredient, Component[])` → 内部调 `IRecipeRegistration.addIngredientInfo(List<ItemStack>, VanillaTypes.ITEM_STACK, Component...)`。
  - `addFluid(Object, Component[])`、`addForType(IIngredientType<T>, Object, Component[])` 本批不用。
- `JEIPlugin implements mezz.jei.api.IModPlugin`：在 JEI 运行时回调里按 `EventHandler.hasListeners()` 判断后 post 事件。

关键结论（支撑“无 JEI 时正常”的边界）：

1. `JEIEvents.register()`（即 `EventGroup.register()`）只在 `JEIPlugin` 内被调用，而 `JEIPlugin` 由 JEI 加载。**未安装 JEI 时事件组不注册**，脚本里 `JEIEvents.information(...)` 只是挂了一个永不触发的监听，不抛异常、不影响其它脚本。
2. `JEIEvents` 静态初始化只引用 `EventGroup` 与 `EventHandler`，对 `InformationJEIEventJS` 等类仅用 `ldc` 取 Class 常量，**不会**在无 JEI 时触发 `mezz.jei.*` 类加载。
3. 脚本写法（本模块生成物）：`JEIEvents.information(event => { event.addItem('<item id>', ['行1','行2']) })`。字符串参数由 KubeJS 包装成 `Ingredient` 与 `Component[]`。

因此信息页脚本是**纯客户端、可选**的：有 JEI 时显示，无 JEI 时静默空操作。

## 三、各模组 JEI 展示能力矩阵

通过各锁定 JAR 的 `*.index.txt` 检索 JEI 插件类（`*JEIPlugin*`、`compat/jei` 等）得出：

| 模组 | 版本 | JEI 集成 | 本包相关配方/内容的展示 |
| --- | --- | --- | --- |
| Create | 6.0.8 | 有（`CreateJEI` + 22 个 category） | `mixing`（MixingCategory）、`compacting`（BasinCategory）、`pressing`（PressingCategory）、`deploying`（DeployingCategory）**原生展示** |
| Immersive Engineering | 10.2.0-183 | 有（`IERecipeCategory` 族） | `arc_furnace`（ArcFurnaceRecipeCategory）、`metal_press`（MetalPressRecipeCategory）**原生展示** |
| Silent Gear | 3.6.7 | 有（`SGearJeiPlugin`：Compounding / GearCrafting / MaterialGrader / Salvaging） | 材料定义、部件、合成、拆解**原生展示**；自定义 `silentgear_materials/*.json` 走同一展示 |
| Apotheosis | 7.4.8 | 有（adventure/ench/garden/potion/spawn/village 六插件） | 符石、宝石、强化**原生展示** |
| Enigmatic Legacy | 2.30.1 | 有（`EnigmaticJEIPlugin`） | 星尘等物品与其原生配方**原生展示** |
| TaCZ | 1.1.8-hotfix2 | 有（`GunModPlugin`：GunSmithTable / AttachmentQuery） | 弹药与枪械工坊**原生展示** |
| Born in Chaos | 1.7.5 | 无独立 JEI 插件 | 原生 `minecraft:*` 配方走 JEI 原版分类；怪物掉落物本身无独立信息页 |
| Dimensional Doors | 5.4.4 | **仅有 REI 兼容（`TesselatingReiCompat`），无 JEI 插件** | `dimdoors:shaped_tesselating`（织造台配方）**不会出现在 JEI** |

### 三分法结论

- **原生已支持**：`create:mixing/compacting/pressing/deploying`、`immersiveengineering:arc_furnace/metal_press`、`minecraft:crafting_*`、`minecraft:smithing_transform`、Silent Gear 材料/部件、Apotheosis 符石、Enigmatic Legacy、TaCZ 工坊。
- **需要补充展示**：
  1. `dimdoors:shaped_tesselating`（星纤维、钢织星线的“维度织造”路线）——DD 只做了 REI，装了 JEI 后该织造配方不可见，须由信息页写明。
  2. 跨模组“来源 → 加工 → 用途 → 阶段”的连贯说明——各模组 JEI 只展示单条配方，不解释跨模组成长链（如“星尘 → 星纤维 → 钢织星线”）与阶段门槛，须由信息页补中文说明。
- **静态无法确定**（记录，不阻塞，不猜测）：
  1. 各模组 JEI 分类对“条件配方”（`apotheosis:module=adventure`）在冒险模块关闭时的隐藏行为——需实机切换模块确认。
  2. JEI 信息页与各模组自带信息页（如 Silent Gear 材料等级器、神化宝石说明）并存的视觉排版，需实机截图确认。
  3. `addItem` 以 `Ingredient` 传入，若某物品 ID 在运行时缺失（模块未启用且依赖链被手动破坏），JEI 的降级表现需实机确认（静态已保证依赖链完整，见 verify）。

## 四、现有自定义配方的展示路径

| 配方 | type | JEI 展示 |
| --- | --- | --- |
| 暗金属 9 碎片 → 1 堆 | `create:compacting` | Create BasinCategory 原生 |
| 暗金属堆 → 锭 | `immersiveengineering:arc_furnace` | IE ArcFurnace 原生 |
| 星纤维（织造） | `dimdoors:shaped_tesselating` | **不显示**（DD 无 JEI）→ 信息页补 |
| 星纤维（搅拌） | `create:mixing` | Create MixingCategory 原生 |
| 钢织星线（织造） | `dimdoors:shaped_tesselating` | **不显示** → 信息页补 |
| 钢织星线（搅拌） | `create:mixing` | Create MixingCategory 原生 |
| 符石坯片（压制/冲压） | `create:pressing` / `immersiveengineering:metal_press` | 原生 |
| 符石量产（新生/除名） | `create:mixing` | Create MixingCategory 原生 |
| 弹药（压制/装填） | `create:compacting` / `create:deploying` | 原生 |

## 五、审查发现（重名 / 图标 / 无用途 / 汉化 / 来源追溯）

- **重名配方**：未发现。所有新增配方 ID 唯一（`expedition:…` 命名空间，`build.cjs` 的 `write` 重复路径校验会拒绝同 ID）。跨模组同义输入（如 `forge:plates/steel`）是既有设计，非重名。
- **缺失图标**：实际注册的 5 个自定义物品（`expedition_astral_fiber`、`expedition_steelwoven_fiber`、`expedition_sigil_blank`、`expedition_pistol_casing_batch`、`expedition_rifle_casing_batch`）均有 16×16 贴图（`assets/items/*.png`）。`endgame_goal.png` 为终局预留贴图，无对应物品/配方，**不产生**无用途物品（仅一张被 `endgame_art` 模块安装的预留纹理，已有说明）。
- **无用途物品**：未新增。信息页只引用既有物品与既有配方，不新注册物品。
- **错误汉化**：信息页为独立中文字符串（不走 `localization_zh_cn` 语言键），用词对照 [术语表](../localization/TERMS.md)：稳定织物、世界纤维、暗金属、符石、星纤维、钢织星线、突变肢骨、怪物皮均一致；模组名沿用统一译名（维度门 / 神秘遗物 / 寂静装备 / 机械动力 / 沉浸工程 / 神化 / 混沌诞生 / 突变怪物 / TaCZ）。
- **无法追溯的加工来源**：审查范围内每条信息页的“来源/加工”都能回溯到 `work/integration/modules/*.json` 的既有配方或既有结论（星尘来自末地城宝箱见 `CROSS_MOD_PROPERTIES.md` 已实读 JAR）。未引入任何“凭空可获得”的说明。

## 六、JEI 作为新增可选依赖的记录

- JEI 只用于 `jei_information` 模块（`requires: ["jei", …]`，`dependsOn` 现有材料模块）。
- 模块默认在 `config.json` 开关内，可独立关闭（关闭后不生成 `kubejs/client_scripts/expedition_jei.js`）。
- 无 JEI 时：脚本仍生成但不触发（见第二节），整合包原有配方、战利品、成长进度、语言包全部照常。
- 本批**不**新增第三方 JAR 进仓库（`.gitignore` 已忽略 `*.jar`）；JEI JAR 由 Codex 装入隔离实例 `mods`，本端只读检查，不再次安装、不提交。
- 保留既有原件审查基线：`work/mod-audit/*.index.txt`、`reference-versions.json`、`verify.cjs` 的旧校验一律不变，仅追加 JEI 相关新校验。

## 七、静态验证范围与限制

已验证（离线）：JEI/KubeJS 版本与依赖、`JEIEvents.information` 真实签名、`addItem`→`addIngredientInfo` 调用链、各模组 JEI 插件存在性、DD 无 JEI 但有 REI、全部自定义物品 ID 在锁定 JAR 索引中存在、信息页用词与术语表一致。

未验证（待集中实机验收）：JEI 界面实际显示与排版、条件配方在模块关闭时的隐藏、无 JEI 时的静默空操作、信息页与各模组自带页并存效果。这些不阻塞本批交付，随下一次隔离启动合并验收（步骤见 `NEXT_TASK.md`）。
