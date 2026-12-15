# 第一批简中补译交接

2026-12-15。DS 初版 `801fb79` 经复核修正。模块已在源码配置中启用，只对下一次整包构建生效。未安装，未实机。见[覆盖清单](COVERAGE.md)、[术语表](TERMS.md)和[机器回执](coverage-report.json)。

## 复现

在仓库根目录运行下列命令。用实际 mods 目录替换占位路径，或通过环境变量 `MOZU_MODS_DIR` 指定。脚本直接读取本地 JAR 并校验仓库锁定的 SHA-256。无需提交 JAR、原始资源或本机路径。

```text
node work/integration/localization/inventory.cjs "<mods目录>"
node work/integration/localization/assemble-module.cjs "<mods目录>"
node work/integration/localization/verify-localization.cjs "<mods目录>"
node work/integration/build.cjs
```

- 修改 `src/` 下的译文。组装脚本会先验证三个模组，再生成 `../modules/localization_zh_cn.json` 与本目录的覆盖回执。验证脚本只读，比较源码、模块与报告，检查同文件及跨文件重复键、漏译、参数、颜色和既有译文，验证开关前后仅增减三份语言资源。不要直接修安装目录。
- 标准 Forge 1.20.1 的 ClientLanguage 按资源栈追加各包语言键。补丁只包含新增或纠正的条目。用户资源包、其他模组或 KubeJS 的实际优先级仍需实测。
- 下次低频合测时在隔离客户端选简体中文，核对铁制和石英维度门、稳定织物、裂隙钥匙、混沌诞生护符和刷怪蛋、WDA 机械巢穴进度及另一个已有中文的 WDA 进度。再切英语核对原文，避免把语言包加载失败当作缺键。
- 后续按非空缺键复核下一批，合并前用完整联动检查验证整包。Git 改动范围由交接时单独核对，验证脚本不依赖特定分支、用户文件或工作区干净状态。
