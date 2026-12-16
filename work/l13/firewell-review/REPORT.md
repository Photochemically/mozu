# Born in Chaos 1.7.5 火井与萤火离线兼容审查

2026-12-16 · [结构、资源指纹和映射](firewell-review.json) · [原件核查](audit-firewell.cjs) · [反例测试](audit-firewell.test.cjs) · [P3 工程门](../SPECIAL_MOB_COMPAT.md)

**结论**　火井体积小，但自带三只常驻敌怪和八格熔岩源，不能按无怪功能建筑豁免。本轮暂保留原有生成规则，未将火井加入正式池。优先评估把它放在其他大地牢里作为一处附属遭遇。迁入前须处理熔岩、三只常驻怪的预算和箱子等级。现有萤火测试门只覆盖普通变体的营地战斗。

## 火井的资源链

- 原件 `structure_set/firewell` 通过 `structure/firewell`、`template_pool/firewell` 指向单一 `firewell.nbt`。随机分布间距 65、最小分隔 9、盐值 2021465820。结构使用 `WORLD_SURFACE`、`beard_thin` 和群系标签 `#stronghold_biased_to`。该标签不能证明靠近要塞，也不能代替整合包的实际生成检查。
- 模板 10×8×10，776 条方块记录。处理器忽略结构方块。无原版刷怪笼，预置 3 只 `firelight_not_despawn`，均为 `PersistenceRequired=1`、`Health=15`、`DeathTime=0`。位置详见证据。模板实体加载和自然刷怪走不同路径。
- x、z 各 4～5，y 为 1～2 的 8 格熔岩均为 `level=0`。移开围挡后可能流动。Forge SRG 的 `LavaFluid.m_213812_` 在火焰规则下有两条经 `fireFluidPlaceBlockEvent` 写方块的路径，`FireBlock.m_213897_` 另有传播路径。实际结果还取决于邻块、刻更新、游戏规则和事件处理。P3 死亡写火拦截不覆盖这些路径。
- (6,1,5) 的箱子引用 `minecraft:chests/firewell_d`，没有预填 `Items`。1 个池，21 条目，基础权重合计 651，火尘 `fire_dust` 为 100。按 `LootPool.m_79053_`，基础 5～10 掷，另加 ⌊0～3 的加成取值 × 幸运值⌋。幸运为 0 时没有额外掷数。权重并非最终开箱概率，尚未计入整合包覆盖与全局掉落修改。

## 两种萤火的行为

| 路径 | 锁定原件的证据 |
| --- | --- |
| 普通 `firelight` | 该 `forge:add_spawns` 条目指向绯红森林和下界荒地，权重 15，每组 1～3。注册 `ON_GROUND`、`MOTION_BLOCKING_NO_LEAVES` 和读取 `FIRELIGHTSPAWN` 的谓词。远距消失沿用 Mob 默认判断。未据此推断实际补刷率 |
| 常驻 `firelight_not_despawn` | 模板预置，构造设置持久标志，远距移除判定返回 false。普通变体的群系条目不包含它 |
| 受伤与环境 | 两者对 `IN_FIRE`、`FALL`、`DRAGON_BREATH` 返回 false，其他交给父类。每刻共用的过程在水、雨或气泡柱判断成立时请求 1 点通用伤害。实际扣血还受无敌帧等影响 |
| 攻击点燃 | `FirelightDProcedure` 从 `LivingAttackEvent` 取得受击实体和伤害来源实体。来源须为任一萤火，受击者须为玩家、Monster 或 Mob。受击者正在格挡时跳过。偏移 63 的 `aload_1` 将**受击者**传给 `setSecondsOnFire(2)`。火焰保护、已有着火时间等会改变最终表现。这次调用不写方块 |

## 死亡、取消与重载

1. Forge `LivingEntity.die` 的取消分支可提前返回。基础刻另按生命是否耗尽及世界是否允许执行死亡刻判断，无需先有正数 `DeathTime`。只取消死亡事件且不恢复生命，不能保证不写火。
2. 两变体在 `tickDeath` 内先递增死亡计时，恰好等于 20 才依次调用移除（KILLED）、经验处理、共享死亡过程。经验数量仍取决于原生条件。两者都委托父类读写 `DeathTime`，静态验证不保证卸载、崩溃或重载时事件恰好结算一次。
3. 共享过程的 `ServerLevel` 条件只包住 3 个 LAVA 粒子。分支于偏移 37 汇合，检查下方 (x,y−1,z) 的 `canOcclude()`，成立时在 (x,y,z) 尝试一次 `setBlock(FIRE,3)`。该方法没有直接写熔岩、伤害或音效调用。客户端另有距离判断，是否短暂显示残火尚待实机确认。

## 保护范围与验收

`FirelightDeathFireGuardMixin` 对两种萤火共享的写火调用做重定向。发行原件和仅改调用名的开发映射对照均用 Sponge Mixin 验证过一次命中，粒子调用和下方条件在先。开发对照没有运行完整客户端。

- `SpecialMobEvents.firelightWrite` 只在服务端、写入 FIRE、目标在 DD 地牢维度且目录查得带 `PocketIdentity` 的口袋时返回 false。其余交还原方法，不保证写入成功。判断依据是目标位置，不验证来源归属，也不能据此证明所有跨袋影响均已隔离。
- 受抑制时全局 `spawnGuard.specialMobFamilies.fireKept` 递增。只有 `ownerAt` 另能定位实例时，`portals[].specialMobWindow.FIRE_KEPT` 才会递增。按本次观测窗口比较增量。
- 下次低频合测用 `camp_firelight_iii` 与 `camp_firelight_iv` 对照格挡、受击者着火、下方为空气和整石的死亡结果。核实服务端方块、客户端残影、粒子及两层计数。另在具备条件时验证死亡取消配合回血、死亡中途重载、常驻变体、真实火井的密度、流动、引燃和开箱。不要把营地通过当作火井迁入验收。

## 复核

使用 JDK 17 的 `javap`。设置 `MOZU_BIC_JAR` 或 `MOZU_MODS_DIR`，Forge 1.20.1-47.4.10 SRG 默认取项目构建缓存，也可用 `MOZU_FORGE_SRG_JAR` 指定。脚本校验两件原件的 SHA-256，缺失时主检查失败。测试如跳过原件组不能记作通过。

```text
node work/l13/firewell-review/audit-firewell.cjs
node --test work/l13/firewell-review/audit-firewell.test.cjs
```

只在明确更新证据时给主检查加 `--write`。本批 Node 报告 36 项通过，含原件组父项，零跳过。反例在内存中替换真实指令、模板或桥接条件。未启动游戏或改动实例。
