# B4 · WDA 容器缺表处理

Minecraft 1.20.1、Forge 47.4.10、WDA 2.1.58。以 [Silent Gear 原件清单](silent-gear-review/silent-gear-review.json) 的 `wda.chestRefs.unresolved` 为原始证据，模板坐标保持原样。下文的“位置”按模板内单个方块实体计，重复拼装同一片段会产生多个实例位置。双箱的两半分别计数。

## 12 个旧名的处理

[原件回归](wda-loot-repair.test.cjs)读取 819 份模板、159 个模板池文件、39 个建筑起始池及既有六项结构修补，追踪正权重选件、拼图连接和回退池。静态可达只代表存在连接路径。地形、抽选、碰撞和处理器都可能影响实机结果。凯拉堡和灯塔的 `WDAGenericStructures` 把起始池交给 `ModifiedJigsawPlacement`，其余 37 个使用原版拼图结构。

下表前六行在三张候选图内，匹配时仅改新口袋里对应容器的待展开表名。表名统一省略 `dungeons_arise:chests/`，最后两行旧名使用 `orion_structures:chests/`。这些替代项均为本轮兼容选择，未找到原作者的旧表内容。

| 模板组 | 原表后缀 | 位置数 | 处理及依据 |
|---|---|---:|---|
| bandit_towers | desert_city_small | 1 | `bandit_towers/bandit_towers_barrels`。crossing_0 的木桶与 part_3 同局部坐标木桶对应 |
| bandit_towers | desert_city_medium | 2 | `bandit_towers/bandit_towers_supply`。crossing_1 与 part_2 同位置为补给箱，另一个同名旧箱沿用此选择 |
| bandit_towers | desert_city_big | 2 | `bandit_towers/bandit_towers_normal`。同层已有普通箱，避免按 big 增加两次含地图和钻石装备的宝藏抽取 |
| illager_fort | illager_fortress_small | 2 | `illager_fort/illager_fort_barrels`。两处均为木桶，同建筑已有 30 处原木桶表 |
| mushroom_house | mushroom_village/mushroom_village_weaponry | 1 | `mushroom_house/mushroom_house_normal`。同建筑普通箱包含原版村庄铁匠箱引用 |
| mushroom_house | mushroom_house/mushroom_house_barrel | 1 | `mushroom_house/mushroom_house_barrels`。同建筑其他底层木桶使用复数名 |
| illager_hall | pillager_palace_treasure | 6 | 有引用池，当前没有入口路径 |
| illager_hall | house_tower_treasure | 2 | 同上 |
| illager_hall | pillager_palace_supply | 1 | 同上，保留双箱两半独立记录 |
| mushroom_village_old | mushroom_village/mushroom_village_normal | 2 | 旧模板无直接池引用，现用 mushroom_village 不指向它 |
| greenwood_towers | greenwood_towers/greenwood_towers_barrels | 6 | 无直接池引用，不占用第三方命名空间 |
| greenwood_towers | greenwood_towers/greenwood_towers_treasure | 1 | 同上 |

后六行共 18 处暂不分配奖励。接回旧模板、增加可达路径或改变原件时，离线检查应失败并要求重新核对。原 WDA、第三方模组、主世界、玩家自建空间和旧实例均不注册全局别名。未调整正式掉率，也没有把未知空箱计作零收益。

[Enigmatic Legacy 交叉核对](enigmatic-loot-review/REPORT.md)确认强盗塔木桶和普通箱的替代表各有一次 1/38 的机会抽到沙漠神殿子表，涉及三个模板位置。其余四张替代表未连接 EL 的 25 张原版目标表。其他修改器和数据包仍可能介入。

## 首次生成和数据包优先级

[实现](bridge/src/main/java/dev/expedition/bridge/content/wda/WdaLootRepair.java)跟随实际入选的刚性片段旋转和口袋平移。仅接受同一 WDA 选择、建造中实例、正确维度和预留范围内的手工核对坐标。只记录本次成功写入的箱桶。原设备与通路检查通过后，随 INDEX 遍历已加载区块处理一次，既不额外载入区块也不枚举区块里的其他容器。

- 物理位置、单箱或木桶、原表名、未展开状态与种子类型均须吻合。保留结构实际写入的 64 位种子。使用原生 `setLootTable` 只改待展开引用，区块已标记待保存。未向库存写入物品，也不重抽已领奖励。
- 以当前服务器的 `getElement(LootDataType.TABLE,...)` 区分“无此表”和“有意留空”。已注册旧名优先。存在旧名资源但装载失败或被取消也不绕过。替代表须为已注册的同 ID 箱表，且生效资源的 SHA-256 与 WDA 原件一致。绑定时只核对顶层资源，嵌套表和全局修改器仍服从实际开箱时的整合包配置。
- 绑定结果在生成时决定，不回填旧存档。后装数据包提供旧名只影响还没执行此步的新箱位。已绑定的替代表在开箱前如被其他包修改，原生开箱仍会使用当时生效的内容。科技补给试点不覆盖三张图。递归核对没有命中已审查的八张 Silent Gear 注入目标，其他模组附加奖励仍需实测。

## 随建筑批次合测

无需单独启动。用已标记的隔离开发世界、权限 4、主世界平坦空地和新坐标，入口间距至少 8 格。三例使用已有入口命令，不需打开正式池、自然入口或科技补给包。默认种子按原件高度、区块 (0,0)、旋转及起始池权重顺序做过离线推演，实际组装、选件和开箱待验。

| 指令 | 默认种子 | 静态预期起始片段 |
|---|---:|---|
| `/expedition test entrance loot_house_i ~3 ~ ~` | 20261104 | mushroom_house_bottom_3 |
| `/expedition test entrance loot_fort_ii ~15 ~ ~` | 20261105 | illager_fort_part_0 |
| `/expedition test entrance loot_towers_iii ~27 ~ ~` | 20261107 | bandit_towers_crossing_0 |

1. 首次穿门后查服务端 `WDA loot site` 与实例 UUID。按位置、原表、候选表及结果归档。`REPAIRED` 为改绑成功，`ORIGINAL_LOADED` 保留已装载表，`ORIGINAL_RESOURCE` 要查原表装载情况，`SUBSTITUTE_UNAVAILABLE` 要查替代表是否变化，`CHANGED_SITE` 保持现场。汇总 `notWritten`、`notIndexed` 记录未实际写入和未索引的预期位置。未抽到的片段不计覆盖。
2. 开箱前在口袋里按日志的方块坐标执行 `/data get block X Y Z LootTable`。抽查入口、原有正常箱、木桶、单箱和通路。记录开箱实际产出，取走一件，重进和存档重启后确认不补发。原有的下界 `ember_fort` 与末地 `echo_towers` 可顺带覆盖同类位置。
3. 如有时间，在独立测试副本先提供同名空表并重载数据，再建一扇新门，确认旧名仍在。无需改动已生成实例。若原生奖励跨度过大，留给 B4 正式分级处理。

## 离线复核

仓库根目录运行 `node --test work/l13/wda-loot-repair.test.cjs`，原件来自 bridge/libs 与本地 ForgeGradle 缓存，或指定 MOZU_WDA_JAR、MOZU_MC_JAR。桥接工程运行 `gradlew.bat test --tests "*WdaLootRepairTest" --offline`。详见 [Java 用例](bridge/src/test/java/dev/expedition/bridge/content/wda/WdaLootRepairTest.java) 与 [构建回执](audit/wda-loot-repair-build.json)。
