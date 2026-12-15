# 第三批简中补译与英文可见性审查交接（全包小模组）

2026-12-16。DS 第三批，基线 `6c3c66e`（main），与 Codex 并行开发（Codex：瞭望塔试点），
仅本地提交、未推送。模块扩至 **17 个命名空间、1,827 条补丁**。

## 复现

在仓库根目录，以 `MOZU_MODS_DIR` 指向实际 mods 目录（锁定 JAR 与 SHA-256 校验）：

```text
node work/integration/localization/inventory.cjs
node work/integration/localization/assemble-module.cjs
node work/integration/localization/verify-localization.cjs
```

- 修改 `src/` 下对应前缀文件；组装脚本验证全部 17 个命名空间后生成模块与回执；
  验证脚本只读并做反向断言。不执行会写 outputs 的打包命令，不启动游戏、不安装。

## 本批变更

1. **差集复算**：其余 19 个 JAR 原始差集 64 键（9 个机械动力空值 + 55 非空），与预估一致。
2. **新增 11 个命名空间**（curios/apotheosis/attributeslib/create/patchouli/placebo/
   cloth-config2/caelus/lostcities/tacz/geckolib），新增补丁 59 条。
3. **组装脚本扩展**：
   - `upstreamDupes` 重复键例外扩展：神化 comment_id（en 12 值 / zh 12 值，分节注释）、
     属性库 comment_id（各 2 值），值序列逐项锁定；`commentKeys` 集合跳过注释键。
   - `upstreamLatin` 同值拉丁豁免（en===zh 的单位/符号/罗马数字/命令字面量，逐键记录
     upstreamLatinKeys 证据）；神化 enchantment.level.* 按前缀 + 罗马数字值域锁定。
   - `upstreamFormat` 纯格式串豁免（上游 zh 已本地化的无汉字格式串，参数序列 checkArguments）。
   - `relaxedInherited`：tacz 加入（2 键颜色重构），与 EL 相同只校验参数与编码。
   - `fixUpstream` 新增 3 键：curios add/remove 占位符类型错位（运行时格式化异常风险）、
     create speed_controller 字面 99% 误计。
4. **验证脚本**：paths 扩至 17 个命名空间，新增第三批关键译文与豁免断言（罗马数字、
   RPM、message.tacz.pre 不进补丁等）。
5. **GeckoLib 核实**：字节码证据（GeckoLibMod 含 DISABLE_EXAMPLES_PROPERTY_KEY /
   geckolib.disable_examples / shouldRegisterExamples）表明示例内容默认注册，仅创造模式触达；
   据此补译 31 键并在报告标注条件。
6. 文档：TERMS.md 第九节、COVERAGE.md 第三批结果与可见性分类。

## 验证结果

- 17 命名空间全部通过：组装、回执一致、build 启停（78→95 文件，仅增 17 份语言资源）、
  路径冲突、占位符/颜色/失效键/覆盖检查、重复键值序列核对、同值豁免证据。
- 逐模组新增（delta）：curios 7、geckolib 31、placebo 6、apotheosis 3、attributeslib 3、
  create 3、patchouli 2、cloth-config2 1、caelus 1、lostcities 1、tacz 1；
  修正（fixedUpstream）：curios 2、create 1（另 EL 13、IE 1 为前批）。
- 前两批六份资源 1,768 条保持原值，原有校验未放宽（自写译文仍严格校验）。
- 全部 25 个 JAR 的非空英文键现已全部覆盖或显式豁免，无未处理缺键。

## 风险与未验证项

1. **GeckoLib 触达条件**：若启动脚本传 `-Dgeckolib.disable_examples=true`，示例内容不注册，
   31 条补丁成为无害死键（已按"默认注册"补译，实机合测时确认）。
2. **lostcities 生成器名**：L12 未实施，创建世界界面是否列出 lc_cavern 待实机确认。
3. **Placebo 赞助者开关**：普通玩家不可见，补译无害。
4. **硬编码英文**：不在语言文件范围内的硬编码提示（各模组代码内文本）仍待实机截图排查，
   本轮未扩大实施范围。
5. 实机验证（随低频合测）：切换简中核对 curios GUI、神化提示、机械动力信号、Patchouli
   指南书与 GeckoLib 创造模式物品栏；再切英文核对原文。

## 复现与提交范围

- 本轮改动仅 `work/integration/localization/` 与 `work/integration/modules/localization_zh_cn.json`；
  `CROSS_MOD_PROPERTIES.md` 的用户修改未触碰；未执行 push/merge/rebase 等操作。
