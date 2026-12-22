# 客户端资源兼容核验

2026-12-22。混沌诞生 1.7.5 的四份动作文件各有一个动作被 GeckoLib 4.8.4 跳过。在锁定原件上用同一解析器复现了 4 次单独减号导致的 MolangException。日志只给动作名，离线结果能解释同名报错，实际加载仍需对照。

| 动作文件 | 片段 | 仅修正缺值的分量 |
| --- | --- | --- |
| babyskeleton、babyskeletondeamon、boneimp | idle | 尾巴 4 秒处 Y 轴回到循环起点 0° |
| scarletpersecutor | attack | 0.8333 秒处右臂、左臂 X 轴沿用 0.5 秒姿势，分别为 -81°、-85° |

末帧角度是基于原有动作的修复选择。工具检查首帧及前一姿势，精确替换这 5 个值，再对照完整 JSON。通过反射复现每段原始失败，修复后由 GeckoLib 的公开反序列化入口加载四份文件，核对所有 16 段动作名。测试仅用 JDK 17，不启动游戏或写入实例。

## 本地复现

设置 `MOZU_MODS_DIR` 指向锁定原件目录，`JAVA_HOME` 指向 JDK 17。默认从官方启动器的 libraries 和仓库本地 ForgeGradle 缓存读取依赖，也可设置 `MOZU_MC_LIBRARIES` 和 `MOZU_FORGE_SRG_JAR`（Forge 1.20.1-47.4.10 SRG）。运行时从已核对的 GeckoLib 取内嵌 mclib，退出时清理该临时文件。

```text
node work/integration/client-repair/gecko.cjs check
node work/integration/client-repair/gecko.cjs prepare
```

`check` 只核验。`prepare` 通过同一核验后在忽略的 `work/l13/bridge/build/` 下生成新的资源包文件夹。本地包含第三方原件的修订内容，仅供本机验证，不入库、不随整合包分发。更新任一模组版本后应重新审查，勿沿用旧包。

下次合测按需把输出文件夹放入隔离实例的 resourcepacks 并置顶启用。只看启用后新一轮资源加载的日志，核对原有 3 次 idle 和 1 次 attack 异常是否消失。能遇到对应实体时再观察动作衔接。关闭该包即可回到原资源。当前未安装、未实机。

## 其余线索

- 混沌诞生 `models/custom/icysweetness.json` 引用含大写字母的父模型。尚未找到有效父资源，先不猜测替代路径。
- 神秘遗物 `textures/item/3d/alt textures/` 含空格。另有路径有效的同名贴图，未确认异常影响实际物品。覆盖同名资源也无法消除原件扫描时的非法路径。
- 沉浸工程 `metal_ingot_uranium` 和混沌诞生 `dimanim` 的 16×16 贴图配有越界动画帧。后续核对是否缺帧，保留原绘制内容，不为消除警告直接改写上游文件。
