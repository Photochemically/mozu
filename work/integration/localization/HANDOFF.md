# localization 工作区交接记录（第一批汉化，2026-12-15）

## 本批目标与完成情况

与 Codex 并行开发（Codex：L13 额外站位引擎）。本批负责全模组汉化缺口审查与第一批汉化补充，
独立工作区 D:\mozu，分支 main，起始提交 ba57295，全程未 push、未操作分支。

- ✅ 25 份模组审查资料缺口统计（全模组覆盖率报告）。
- ✅ 第一批翻译模块 `work/integration/modules/localization_zh_cn.json`（**未启用**，config.json 未改）。
- ✅ 统一术语表 TERMS.md、缺口报告 COVERAGE.md。
- ✅ 组装脚本 assemble-module.cjs、静态验证脚本 verify-localization.cjs（全部 PASS）。
- ✅ 本地提交（仅本轮允许文件），未推送。

## 文件清单（本轮允许写入范围）

```
work/integration/modules/localization_zh_cn.json   # 模块本体（resources 承载 3 个语言覆盖文件）
work/integration/localization/
├── assemble-module.cjs        # 从 src 组装模块 + 对照 mod-audit 校验
├── verify-localization.cjs    # 静态验证（assemble 内存两态 + 键/占位符/颜色码/路径/未授权检查）
├── TERMS.md                   # 统一术语表（含冲突与待定项）
├── COVERAGE.md                # 全模组覆盖率及缺口报告
├── coverage-report.json       # 机器可读覆盖报告（分析产物）
├── HANDOFF.md                 # 本文件
└── src/                       # 翻译源文件（9 个 JSON，按模组/类别拆分）
    ├── bic_zh_effects_gamerules.json
    ├── bic_zh_entities_advancements.json
    ├── bic_zh_blocks.json
    ├── bic_zh_items.json
    ├── bic_zh_spawneggs_groups.json
    ├── bic_zh_missing.json
    ├── dd_zh_a.json
    ├── dd_zh_b.json
    └── wda_zh.json
```

## 技术决策

1. **覆盖机制**：既有 `lang` 字段只能写 `kubejs/assets/expedition/lang/{locale}.json`（build.cjs
   固定命名空间），无法覆盖第三方模组。本批利用模块 `resources` 字段写
   `kubejs/assets/<modid>/lang/zh_cn.json`，**不修改 build.cjs**。KubeJS 资源包语义为整体替换，
   因此每个覆盖文件必须包含该模组 en_us 的全部键。
2. **底座合并**：覆盖文件 = 原 JAR zh_cn 中仍有效的键（保留可靠旧译）+ src 新译覆盖。
   DD 原 zh_cn 的 44 个无命名空间旧键为失效键，全部排除；其有效译文按新键名重新收录。
3. **空字幕键**：BiC 150 条 subtitles 键 en 值为空，译文保持空字符串（与原版行为一致），
   由组装脚本自动补齐，不在 src 手写。
4. **不覆盖可靠译文**：MM（112 键完整）本批不动；WDA 仅补 2 键英文残留；
   DD 保留「金门/石英门/裂痕/巨石/扭曲之门」等旧译名。
5. **模块未启用**：config.json 未改（本轮禁止范围），`localization_zh_cn` 默认关闭。
   Codex 审核后在 config.json 加 `"localization_zh_cn": true` 启用并重建 0.2.2+。
6. **验证不写 outputs**：verify 脚本用内存配置调用 `assemble()`（build.cjs 导出的纯函数），
   只读 mod-audit，绝不调用 `build()`。

## 验证结果（全部静态）

- BiC：1022/1022 键覆盖，占位符 0 异常，失效键 0。
- DD：506/506 键覆盖（排除 44 失效旧键），占位符 0 异常（含稳定印记 %d 顺序修正）。
- WDA：107/107 键覆盖（保留 105 原译 + 补 2），占位符 0 异常。
- assemble() 两态验证：默认配置（模块禁用）与临时配置（模块启用）均通过；
  启用态无路径冲突，既有 expedition zh_cn 不受影响。
- 未授权文件检查：工作区仅本轮允许文件 + 用户既有 CROSS_MOD_PROPERTIES.md 修改。
- 未启动 Minecraft、未安装资源、未写 outputs、未动 work/l13、未动 config.json 与其他模块。

## 未解决问题与后续建议

1. **术语冲突待定案**（TERMS.md 第五节）：WDA「疆盗/旅商/灾厄」vs 项目「山贼/商人/掠夺者」；
   DD「次元门」vs 项目「维度门」；MM「僵尸突变体」vs 项目「突变僵尸」；amalgam「汞齐」译名。
   定案后如需统一 WDA/MM 译名，须整体替换覆盖文件并重跑验证。
2. **第二批缺口**（COVERAGE.md 第三节）：silent-gear 249、IE 60、EnigmaticLegacy 28、geckolib 31 等。
3. **硬编码英文**：语言文件无法覆盖（BiC 部分告警、DD 旧 GUI 文本），需实机截图排查。
4. **启用与实机验证**：模块启用后需在客户端核对：中英文切换、颜色码渲染、长描述换行、
   成就标题/地图名称显示、命令提示。由 Codex 统一安排合并与推送。
5. **BiC 键名笔误**：`gamerule.theappearanceofthe_nightmare_stalker` 的值实为感染钻石生成，
   已在注释与术语表记录，不影响翻译。

## 复现命令

```
cd work/integration/localization
node assemble-module.cjs        # 重跑组装（src -> modules/localization_zh_cn.json）
node verify-localization.cjs    # 全部静态检查
```
