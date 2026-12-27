# 跨模组材料与工艺 · 0.3.0

2026-12-27 首批离线候选。沿用[双模板与材料身份设计](../../CROSS_MOD_PROPERTIES.md#双模板与背景板)。科技与神秘侧按用途协调成本，配方只检查材料和工序。未改变已有阶段判定、节点奖励、物品注册、L13 桥接和正式开关。

## 玩家能做什么

| 模块 | 新路线 | 成本与取舍 |
| --- | --- | --- |
| industrial_alloys | 动力搅拌器加热工作盆。金锭与银锭各 1 得琥珀金锭 2，铜锭与镍锭各 1 得康铜锭 2 | 沉浸工程合金窑和电弧炉已有同量产出。保留原产物 ID。黄铜已互通，未另加配方 |
| gear_alloys | 加热搅拌或电弧炉。4 深红铁锭、2 烈焰棒、1 岩浆膏得深红钢锭 1。4 蔚蓝银锭、2 金锭、1 末影珍珠得蔚蓝琥珀金锭 1 | 两组各有两条路线。按寂静装备手工配方计价。电弧炉基础配置 51200 FE、100 刻。4 枚主锭同槽，两种添加剂各一槽，同类叠在一起。保留寂静装备的专用复合工艺优势 |
| slate_processing | 动力辊压机在工作盆压制 8 份神化认可的深板岩和 1 宝石粉，得 8 宝石融合板岩 | 保留冒险模块条件。板岩可继续进入符石坯片工序。原有 6 坯片配 3 宝石粉或燧石产 7 符石的工业收益不变 |
| wire_weaving | 星纤维在左、钢线在右织造 300 刻，或等量加热搅拌。投入各 1 得钢织星线 1 | 两份单件配方与原钢板批量织造 600 刻等价。金属冲压机的线缆模具将 1 钢锭变为 2 钢线，动力锯切 1 钢板得 2 钢线。手剪板只得 1 根。依赖 steelwoven_fiber |
| dark_lining | 5 暗金属锭和 4 怪物皮在工作盆压成 1 暗金属护甲板。此板还可用作寂静装备衬里 | 衬里配置增加 0.5 护甲韧性和 0.05 击退抗性，后者为羊毛的一半。没有黏液弹跳或羊毛柔韧。保留四套原生锻造用途 |
| hemp_grip | 沉浸工程坚韧布料可制寂静装备握把 | 采掘速度乘区 mul1 为 0.18，维修效率乘区为 0.05，柔韧 I。偏向采掘，维修效率低于皮革与羊毛。没有额外攻速 |

装备参数为材料贡献，成品面板与多件叠加仍待实测。复用既有部件纹理与配色接口。六个模块在 [config.json](config.json) 中分别关闭后，相关配方、部件定义、指南页、提示及 JEI 信息一起退出构建。JEI 说明的总开关仍为 jei_information。关闭钢板批量模块须同时关闭单份工艺和依赖它的原有 JEI 模块。不要在已有部件装备的世界直接撤掉材料定义。

## 核验范围

[原件检查](materials.cjs)读取 Forge 47.4.10 和七个锁定模组 JAR，校验指纹。核对 22 个物品标签、两条原有星纤维工序、钢的锤制与冲压、机切与手剪、手工合成成本、冒险开关、既有盔甲锻造和部件槽。铜、铁、金板的两种原件都在各自 Forge 标签中，机器仍可产出不同物品，实际能否混用取决于下游配方。琥珀金与蔚蓝琥珀金、钢与深红钢各自保留独立身份。没有扩大全局标签，也没有新增运行时属性库。

检查器只比较所选原件的直接标签成员和静态工序。配方冲突筛查限同机型同字面输入，未覆盖自动压缩、不同标签交集、其他脚本和运行时回收。电弧炉数量检查还通过 javap 核对大小解析、消耗添加剂与输入计数的调用。配方允许交易所得原料，没有追加成就锁。

按 [依赖与构建](../../DEPENDENCIES.md) 准备资源提取缓存、JDK 17 与 Node。以下从仓库根执行。MOZU_MODS_DIR 指向锁定模组目录，MOZU_MODS 使用同一目录。MOZU_JEI_JAR 指向 JEI 15.24.0.151。Forge 通用包默认取项目现有缓存，可用 MOZU_FORGE_JAR 指定原件。

```powershell
node work/integration/build.cjs
node work/integration/verify.cjs
node work/integration/materials.cjs
node --test work/integration/materials.test.cjs work/integration/jei/verify-jei.test.cjs work/integration/localization/delivery.test.cjs work/l13/city-progression-review/audit.test.cjs work/l13/external-loot-review/external-loot.test.cjs
& ./work/integration/test-upgrade.ps1
```

<a id="field"></a>
## 下次低频合测

本轮只读预检的隔离基线是完整 0.2.1 加单独汉化。不要套用安装器历史默认路径。先确认实际实例、完整备份和游戏关闭。用显式路径运行下方预检，其他基线需先重新核对。

```powershell
& ./work/install-stage2.ps1 -InstanceRoot $IsolatedInstance -PreviousPackageRoot (Resolve-Path 'outputs/联动试用版-v0.2.1').Path -PackageRoot (Resolve-Path 'outputs/联动试用版-v0.3.0').Path -PreflightOnly -PreserveMatchingTranslations
```

本次保留 78 个文件，其中 18 个是单独交付且逐字节相同的简中资源，预计更新 5 个、新增 26 个。旧文件被编辑、同名新增脚本、哈希不符或额外启动脚本疑似重复注册都应停止。重复注册检查只识别直接写出的字面 ID，动态拼接和注释需要人工复核。保留的汉化不进入安装或回退变更集。当前仅做预检，未安装。

1. 下次授权测试后，将 [只读检查器](material-probe.cjs) 用 node work/integration/material-probe.cjs --emit 指定一个全新的临时 .js 文件。仅在隔离副本的 kubejs/server_scripts 使用，测试后撤下。默认全模块和神化冒险已启用时，每次登录检查 32 个标签成员、12 个主输入材料及部件集合、20 个配方及首个显示产出。只支持替代杆件的突变肢骨另验。用同一版本 node work/integration/material-probe.cjs --read 加本次日志路径核对最后一次完整登录。读取失败时先查脚本或 API 报错，不能直接推断注册失败。
2. 一次启动依次比对两种工作盆合金、两种高阶金属的双路线、两条钢线单件工艺。电弧炉先少 1 个添加剂，再补齐，核对实际扣量、产物、自动输入、JEI 和重载。对照钢板、手剪和机切，避免回收循环获利。
3. 压制板岩并接入坯片线，确认不会误耗为其他压缩配方。暗金属护甲板同时检查锻造和衬里。用同一工具比较羊毛、皮革与坚韧布料握把。旧装备和新装备存档重载后分别核对属性。以上均不能由模拟器替代。
