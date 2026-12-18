# JEI 兼容与物品信息页审查

2026-12-18 · Minecraft 1.20.1、Forge 47.4.10。隔离实例已有 JEI 原件。本轮构建只在工作区生成，客户端显示和无 JEI 启动均待合测。

## 可选依赖与加载路径

- 锁定 `jei-1.20.1-forge-15.24.0.151.jar`，SHA-256 为 `11ee21888d321a697a9c6c23a10520eeb78b7962e3f481a28bb23a2fa52667a5`。清单规范版本 15.24.0，实现版本 15.24.0.151。声明的 Forge [47.0,) 和 Minecraft [1.20.1, 1.20.2) 范围包含目标版本。单列此可选依赖，保留原模组清单指纹，不提交 JAR。
- KubeJS 2001.6.5-build.26、Rhino 2001.2.3-build.10。`BuiltinKubeJSForgePlugin.registerEvents` 先查 `ModList.isLoaded("jei")`，才注册 `JEIEvents`。`JEIPlugin` 负责转发回调，客户端缺少事件组时直接访问全局变量有报错风险。
- [构建器](../build.cjs)生成 `kubejs/client_scripts/expedition_jei.js`，以 `// requires: jei` 开头。`ScriptFileInfo` 在预加载时读取所需模组，缺失时跳过脚本。另用 `typeof JEIEvents` 保护事件注册。只订阅 `information`，不隐藏物品、不移除配方、不改服务器规则。
- `InformationJEIEventJS.addItem(Ingredient, Component[])` 调用 JEI 的 `IRecipeRegistration.addIngredientInfo(List, IIngredientType, Component[])`。锁定版本有对应签名。Rhino 对字符串与数组的实际转换、插件顺序和资源覆盖仍需实机确认。
- [jei_information](../modules/jei_information.json) 默认随联动包构建，依赖其引用的材料模块。关闭该模块后同时移除信息脚本和 JEI 的 3 条补译。只缺 JEI 原件时语言资源仍留在包内，脚本应跳过。

## 玩家能查到什么

14 个中文说明覆盖星纤维、钢织星线、符石坯片、暗金属锭及其碎片与堆、怪物皮、稳定织物、突变肢骨、神化石板、星尘、钢板和两种弹壳批次。说明直接写入中文，不跟随语言切换。原版工艺与模组分类按下表验收。

| 相关模组 | 原件中的线索 | 实机需核对 |
| --- | --- | --- |
| 机械动力 6.0.8、沉浸工程 10.2.0-183 | CreateJEI、IERecipeCategory 族 | 搅拌的加热条件、压制、压实、部署、冲压模具和电弧炉配方 |
| 寂静装备 3.6.7 | SGearJeiPlugin | 自定义材料适用部件、拆解与加工页 |
| 神化 7.4.8、神秘遗物 2.30.1 | 神化分模块插件、EnigmaticJEIPlugin | 冒险模块条件、返还宝石提示与成长材料 |
| TaCZ 1.1.8-hotfix2 | GunModPlugin | 两种弹壳的最终型号与数量，枪械工坊分类 |
| 维度门 5.4.4 | 找到 TesselatingReiCompat，未发现对应 JEI 插件 | 织造配方是否由其他兼容层显示，信息页能否独立说明摆法 |
| 混沌诞生、突变怪物 | 不依赖专用掉落分类 | 物品搜索、怪物名称、加工用途，不承诺击杀必掉 |

稳定织物由 4 个世界纤维摆成方形。星纤维横排为稳定织物、星尘、稳定织物，钢织星线横排为星纤维、钢板、星纤维，两种跨侧工艺均产出 2 个。说明页与加工配方各自验证，插件存在不能证明具体页面可见。

## 复核

按 [依赖清单](../../../DEPENDENCIES.md) 准备本地审查数据。设置 `MOZU_MODS_DIR` 指向锁定原件目录，`MOZU_JEI_JAR` 指向单个 JEI 文件，使用 JDK 17 和 Node。在仓库根运行以下检查。

```text
node work/integration/build.cjs
node work/integration/verify.cjs
node work/integration/localization/verify-localization.cjs
node --test work/integration/jei/verify-jei.test.cjs
```

[原件回归](verify-jei.test.cjs)核对 135 个英文键与 132 个已有中文键的准确差集、事件注册和 API 签名、稳定织物原配方。脚本在模拟环境覆盖有无事件对象两条路径。详见[低频合测安排](../../../NEXT_TASK.md)。
