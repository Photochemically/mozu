# 非 WDA 建筑迁移审查

2026-12-15 · [清单与证据](structure-migration-review.json) · [现有 BiC 隔离试点](../EXTERNAL_STRUCTURES.md)

建议优先用神化针叶塔做单塔隔离对照。三座已开发的 BiC 建筑另行验收。本次没有新增生产条目，没有屏蔽任何原生生成，所有迁移决定仍须核对实际玩法。

| 建筑 | 建议 | 影响与下一步 |
| --- | --- | --- |
| 神化针叶塔 | 优先试点 | 普通箱、无 TNT。先验证展示框处理器、维度宝石池、原箱和重载 |
| 神化繁茂塔 | 第二批候选 | 普通箱，复用同类处理器，核对不同布局 |
| 神化主塔、沙塔 | 条件候选 | 陷阱箱、书架与 TNT 竖直相邻。先对照原塔开箱结果 |
| IE 五职业村庄房 | 保留原地 | 25 间为村庄池注入件，保留原工作站、交易与礼物来源 |
| BiC 猎犬丘 | 暂缓 | 笼生普通猎犬要求主世界。先做原生放置判定对照 |
| BiC 火井 | 暂缓 | 等 P3 萤火写火拦截与熔岩对照通过 |
| BiC 农场 | 保留原地 | 村民与工作站有用途，另审南瓜精灵着火转化 |
| BiC 地狱南瓜 | 暂缓 | 挖掘触发首领，需核对重复触发、奖励与存档状态 |
| BiC 墓碑 | 保留原地 | 19 组有固定物品、成就和腐土交互。单独入池收益有限 |

## 神化塔

Apotheosis 7.4.8 的四条结构链各指向一个刚性单件。结构集、结构、起始池和处理器列表均要求冒险模块。按各自群系标签划分并排除海洋。间距 26 区块，主塔分离值 15，其余为 20。高度图为 `WORLD_SURFACE_WG`，地形适配为 `beard_thin`。四个结构集未引用 `boss_1.nbt`，其他入口未在此核实。

- 主塔 9×31×9、沙塔和繁茂塔 9×25×9、针叶塔 11×25×11。每塔有四个物品展示框、一只引用 `apotheosis:chests/tome_tower` 的箱子。原模板无刷怪笼、预置敌怪、拼图块或命令方块。
- `ItemFrameGemsProcessor.processEntity` 经 `writeEntityNBT` 调用 `GemRegistry.createRandomGemStack`，用维度筛选并写入物品。箱表另有随机宝石、附魔书和词缀装备候选。表内词缀条目限定 uncommon 至 rare，这一限制不覆盖其他全局掉落修饰器。实际展示框内容和抽取结果待实机。
- 主塔与沙塔各有四块 TNT。模板原坐标 (6,19,5) 为陷阱箱，正下 (6,18,5) 为书架，再下 (6,17,5) 为 TNT。1.20.1 的 `TrappedChestBlock.getDirectSignal`、`TrappedChestBlockEntity` 邻居更新与 `TntBlock` 信号检查表明，无额外红石线也存在引爆风险。按有陷阱设计对照，暂不判定实机是否引爆。
- 试点应为神化单列受限处理器，并保留模块关闭时的拒绝路径。先比较原生针叶塔与口袋样本中四框内容、旋转、开箱、回程和重载，再考虑其他塔。屏蔽结构会减少主世界的宝石与词缀来源，需先核对成长路线。正式难度和分级奖励未定，不能仅据本表限制某一等级或移除四塔。

## 沉浸工程村庄职业房

Immersive Engineering 10.2.0-183 的 `Villages.onTagsUpdated` 在 `SERVER_DATA_LOAD` 分支调用 `addToPool`，通过 `TemplatePoolAccess` 访问模板池。村庄池添加与 `Villages$Registers` 的 POI 及职业注册是两条路径。未核实运行时配置和其他模组对村庄池的最终影响。

五种村庄各有电工、工程师、枪匠、机械师、裁缝五间房。对应工作站依次为 circuit_table、turntable、workbench、craftingtable、shader_banner。每间有两只 IE 货箱，引用 `immersiveengineering:chests/engineers_house`，没有预置实体或刷怪笼。唯一拼图块的名称为 `minecraft:building_entrance`，平原和沙漠指向各自街道池，其余三个群系指向空池。取消注入可能减少自然工作站，无法由此断言五种职业绝迹。五份村庄英雄礼物表另有注册，建议保留整条村庄路径。

## Born in Chaos 1.7.5

结合[全量结构集清单](../audit/bic-structures.json)排除商队、瞭望塔、黑暗塔共 8 个变体，其余 23 个结构集逐一核对。

### 猎犬丘

沙漠 5×4×5，三只常驻 `dread_hound_not_despawn`，一个以普通 `dread_hound` 为当前实体的笼，后续候选为空，无战利品箱。以下三条路径分开验收。

1. 常驻猎犬由模板放置。本版实体类没有直接调用普通猎犬的放置谓词。是否能成功插入、重载保留须实测。
2. 普通猎犬与领袖在放置注册的 `lambda$init$0` 中调用 `DreadHoundSpProcedure`。其返回值依赖游戏规则、亮度、主世界维度和群系等条件，见[维度审核](../audit/dimension-spawn-map.json)。该笼未提供自定义生成规则。1.20.1 `BaseSpawner.serverTick` 默认路径检查 `SpawnPlacements.checkSpawnRules`，静态预计口袋维度会被拒绝。应分开记录笼的激活、尝试、拒绝和实际入场。仅在确认阻断后评估实例内专门适配，保留其他维度原规则。
3. 领袖的初始化和受击回调各有两处召普通猎犬的调用。调用点数量不代表每次必出两只。模板、笼与两种猎犬类没有提供受击或死亡会召来领袖的直接证据。若以后主动安排领袖，另计召唤预算和跨口袋归属。

体量偏小，打通刷怪笼后优先考虑作为大型建筑的附属遭遇。暂不移除沙漠原生成。

### 火井、农场、南瓜和墓碑

- 火井 10×8×10。群系引用 `#stronghold_biased_to`，未据此认定靠近要塞。8 格熔岩、3 只常驻萤火、1 只 `minecraft:chests/firewell_d` 箱。暗金属等为随机候选。萤火死亡过程有方块写入，P3 已做离线拦截。待测实际写火、粒子、熔岩和重载。
- 农场 18×10×13，预置农夫、堆肥桶和南瓜精灵，箱表为 `minecraft:chests/farm_drop`。南瓜精灵继承 Animal，模板当前生命 60，类中基础最大生命 66。目标包含 Monster，另有受击反击。着火后服务端更新过程尝试召出 `seared_spirit_not_despawn` 并移除原实体。须先审此路径对村民、怪物限制与奖励的影响。
- 地狱南瓜 5×3×5。触发方块旁有 8 格蜡烛。玩家破坏回调播放音效、发出灵魂火粒子并尝试召唤 Sir Pumpkinhead。检查的过程内没有直接放置灵魂火方块的调用。后续需验证首领自身行为及重复结算。
- 19 组墓碑均有 1～2 个预装物品的箱子。`gravecarrionexe` 另有存货酿造台。3 组共含 4 种动物，蝾螈与蜜蜂在同一组。19 个墓碑类的玩家破坏回调引用毁墓进度过程。18 组含腐土，例外为 `grave_tem_187`。腐土破坏过程有随机召蛆和掉落路径。原地保留这些交互，未断言它们是材料或成就的唯一来源。

## 离线复核

使用 JDK 17，设置 `JAVA_HOME` 与 `MOZU_MODS_DIR` 指向本机 JDK 和符合 `work/mod-audit/manifest.json` 的模组目录。在仓库根目录运行以下两条命令。

```text
node work/l13/structure-review/audit-structure-migration.cjs
node --test work/l13/structure-review/audit-structure-migration.test.cjs
```

默认只读，显式指定 `--write` 才重建本目录的清单。schema 2 共 28 条，神化四塔逐条记录、IE 25 间合并一条、BiC 23 条。检查版本指纹、结构引用、NBT 和局部字节码调用。手工核对的分支条件与玩法判断仍需在模组升级后复审。缺少模组目录时原件测试跳过，不能视为完成。未运行 Minecraft。
