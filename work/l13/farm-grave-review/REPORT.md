# Born in Chaos 1.7.5 农场与墓碑

2026-12-24 后续核验请见[村庄与 C1 小农场](../VILLAGE_FARM.md)。原件与分流组新生成农夫的认岗处理分开记录。下文保留原件审查历史。

2026-12-16 · [原件指纹、模板与调用路径](farm-grave-review.json) · [复核脚本](audit-farm-grave.cjs) · [回归测试](audit-farm-grave.test.cjs)

**2026-12-23 决定保留小农场，完整墓地迁入口袋。** 详见[职业房与空地率](../FIELD_EDITION.md)。以下为 12 月 16 日的原件审查。农场有农夫、工作站与原箱，墓碑有固定物品、进度及掘土交互。实际交易、事件频率和跨重载行为待合测。

## 农场

- `farm` 的单一池条目指向 `mini_ferma`，18×10×13，覆盖 meadow、plains、savanna、sunflower_plains，使用 WORLD_SURFACE 和 beard_thin。模板含一级平原农夫、南瓜之灵各一只，堆肥桶一个，无刷怪笼。
- 堆肥桶局部坐标为 (9, 1, 4)。农夫的 Brain 留有主世界 home (−1, 5, 310) 和 job_site (−5, 4, 305) 旧记忆。实机需看生成后记忆是否更新、能否认领工作站和补货。迁移前要先处理这项风险。
- 唯一箱子引用 `minecraft:chests/farm_drop`，无预装物品。原池 22 项总权重 592，其中金苹果 12。基础掷数 3 至 9，额外次数为 `floor(bonus_rolls × luck)`，加成系数取 0 至 3，幸运为零时没有额外次数。单项权重不能直接当作整箱获得率。

### 着火与入场

1. `pumpkin_spirit` 继承 Animal，注册分类却为 MONSTER。模板带 PersistenceRequired，目标任务含追踪 Monster 和受击反击。单靠分类不能推断对玩家的敌意。
2. `PumpkinSpiritEntity.baseTick` 调用原过程。服务端检测 `isOnFire()` 后在 ServerLevel 以 MOB_SUMMONED 尝试生成 `seared_spirit_not_despawn`。目标继承 Monster，注册 MONSTER，能索敌玩家。构造时设置持久化，`removeWhenFarAway` 返回 false，仅说明常规远距清退受限。
3. 非空结果用于设置朝向。返回空值也会跳到同一个原实体逻辑侧检查，正常服务端继续 discard。随后有雷声音效和 10 个岩浆粒子。这些反馈无法证明新实体成功入场。
4. Forge 47.4.10 的 `EntityType.m_262496_ → m_262455_` 先创建对象，非空才调用返回 void 的 `addFreshEntityWithPassengers`，最后返回创建的引用。循环中 `addFreshEntity` 可经 `PersistentEntitySectionManager.m_157538_` 因 EntityJoinLevelEvent 被取消而返回 false。**创建失败可能返回 null，入场被拒仍可返回非空对象。** 两条路径都可能失去原实体，原过程未回滚或重试。验收须查服务端实际实体。

## 墓碑与腐土

19 组结构各一块墓碑，合计 37 个预装箱。`gravecarrionexe` 另有预装酿造台和空木桶。`grave_mike_and_rory`、`grave_nino_4416`、`grave_the_gentleman_frog` 分别含蝾螈与蜜蜂、兔、蛙。18 组共 133 块腐土，唯一例外是 `grave_tem_187`，该模板箱内还记录了两份下界合金碎片。将来统一战利品时，固定堆栈需要单独评估，单调战利品表改不到这些物品。

### 触发顺序与奖励

19 个墓碑类和腐土类在 `onDestroyedByPlayer` 中先保存父方法结果，调用各自过程后原样返回。**父方法返回 false 仍会执行过程**，与 Forge 破坏事件在调用前取消有区别。过程没有检查工具或 willHarvest。

| 路径 | 毁墓进度 | 腐土额外分支 | 方块原表 |
| --- | --- | --- | --- |
| 生存玩家进入回调 | ServerPlayer 且未完成可获 | 检查 SURVIVAL | 仍取决于成功移除、能否采收和掉落规则 |
| 创造玩家进入回调 | 同样能进入进度检查 | 跳过 | 创造路径跳过通常采收 |
| Forge 事前取消破坏 | 未进入 | 未进入 | 该路径提前返回 |
| 爆炸直接破坏 | 不走玩家回调 | 不走玩家回调 | 进入掉落计算后再看衰减条件 |
| Create 6.0.8 机械手 | 假玩家类型满足 ServerPlayer，实际进度归属待验 | 取决于假玩家游戏模式 | 受事件、移除和采收判定影响 |

Create 的 `activateInner → tryHarvestBlock` 路径先过 Forge 事件检查，再可能调用方块玩家回调。DeployerFakePlayer 继承 FakePlayer，后者继承 ServerPlayer。不能由继承关系推定真实玩家得奖，也不能把该路径外推到钻头与移动结构。

- 毁墓过程读取 `born_in_chaos_v1:grave_ravager`，未完成才遍历剩余判据并尝试授予。原进度为 task，唯一判据为 minecraft:impossible，完成奖励 10 经验。正常已完成状态会跳过，跨玩家、撤销与重载另验。
- 腐土的 `getLightBlock` 返回 15，表示阻光值。没有据此认定发光。生存分支依次执行三次条件概率为 25% 的判定，前一步命中即退出，入场失败也不会转抽下一项。

| 结果 | 尝试概率 | 入场判定 |
| --- | ---: | --- |
| 蛆 maggot | 25% | MOB_SUMMONED，适用上文的引用与入场区别 |
| 腐肉 | 18.75% | ItemEntity，拾取延迟 10 刻，忽略 addFreshEntity 返回值 |
| 骨头 | 14.0625% | 同腐肉 |
| 无额外结果 | 42.1875% | 与方块本身的掉落分开 |

逐表核对 19 个墓碑及腐土，原表各一掷，产物分别为自身和泥土，无时运或精准采集分支。爆炸掉落中 DESTROY_WITH_DECAY 才写入半径。`survives_explosion` 在没有半径时通过，有半径时检查 `nextFloat() <= 1 / radius`。是否实际掉落还受方块破坏保护、事件和战利品修改器影响。

## 守卫边界与待验事项

- [主世界守卫](../bridge/src/main/java/dev/expedition/bridge/portal/OverworldSpawnGuard.java) 只拒绝主世界 NATURAL 非原版敌对怪，分类检查使用 MONSTER 或 Monster 子类。着火和掘土均为 MOB_SUMMONED，超出这条规则。Forge 的普通生成和刷怪笼路径均可构造 PositionCheck，不能以事件名推断来源。
- [口袋守卫](../bridge/src/main/java/dev/expedition/bridge/portal/InstanceSpawnGuard.java) 对识别出的受管实例、适用名册及召唤来源检查共享上限。maggot 已列入受管子怪，灼烧之魂未列入该集合。若将来迁移农场，需先决定转化成本与拒绝后的原实体处理。
- 自然生物上限统计会看持久化、分类和区块等条件。召唤来源本身不能证明一定免计。待集中验收时对照实际入场、附近数量与清退，核对农夫补货、机械手与真人的进度归属，以及预装箱跨重载状态。

## 离线复跑

用 JDK 17 配置 JAVA_HOME。指定 MOZU_BIC_JAR 或 MOZU_MODS_DIR，Create 默认同目录，也可用 MOZU_CREATE_JAR。Forge 默认读取仓库的 Gradle 缓存，允许 MOZU_FORGE_SRG_JAR 与 MOZU_FORGE_UNIVERSAL_JAR 指向对应原件。四份 JAR 均检查 SHA-256。

```text
node work/l13/farm-grave-review/audit-farm-grave.cjs
node --test work/l13/farm-grave-review/audit-farm-grave.test.cjs
```

默认只读对比，确认更新证据才给第一条加 `--write`。本轮有原件时 19 项全部通过，缺少 BiC 路径时仅 5 项通过、14 项跳过。未安装、未启动游戏。
