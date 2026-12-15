// assemble-module.cjs
// 把 localization/src/*.json 组装为 work/integration/modules/localization_zh_cn.json。
// 只写 modules/localization_zh_cn.json 与本目录下的分析产物，不触碰其他文件。
'use strict';
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.join(__dirname, '..', '..', '..');
const SRC = __dirname;
const MODULE_OUT = path.join(ROOT, 'work', 'integration', 'modules', 'localization_zh_cn.json');
const AUDIT = path.join(ROOT, 'work', 'mod-audit');

// 模组命名空间 -> 审查资料 JSON 文件名
const AUDIT_FILES = {
  born_in_chaos_v1: 'born_in_chaos_[Forge]1.20.1_1.7.5.json',
  dimdoors: 'dimdoors-5.4.4-1.20.1-forge.json',
  dungeons_arise: 'DungeonsArise-1.20.x-2.1.58-release.json'
};
const SRC_FILES = {
  'bic_zh_effects_gamerules.json': 'born_in_chaos_v1',
  'bic_zh_entities_advancements.json': 'born_in_chaos_v1',
  'bic_zh_blocks.json': 'born_in_chaos_v1',
  'bic_zh_items.json': 'born_in_chaos_v1',
  'bic_zh_spawneggs_groups.json': 'born_in_chaos_v1',
  'bic_zh_missing.json': 'born_in_chaos_v1',
  'dd_zh_a.json': 'dimdoors',
  'dd_zh_b.json': 'dimdoors',
  'wda_zh.json': 'dungeons_arise'
};

function readJson(file) {
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function loadAudit(ns) {
  const data = readJson(path.join(AUDIT, AUDIT_FILES[ns]));
  const en = JSON.parse(data[`assets/${ns}/lang/en_us.json`]);
  const existing = {};
  const zhPath = `assets/${ns}/lang/zh_cn.json`;
  if (data[zhPath] !== undefined) existing.zh = JSON.parse(data[zhPath]);
  return { en, existing };
}

// 占位符集合：%s %d %1$s %2$s %3$s %(与 Java Formatter 一致的格式)
const PLACEHOLDER_RE = /%(?:[1-9]\$)?[sd]/g;
function placeholders(s) {
  const out = [];
  const re = /%(?:[1-9]\$)?[sd]/g;
  let m;
  while ((m = re.exec(s)) !== null) out.push(m[0]);
  return out.sort().join(',');
}

function validateTranslations(ns, translations, en) {
  const problems = [];
  const missing = [];
  for (const [key, enValue] of Object.entries(en)) {
    if (!(key in translations)) {
      missing.push(key);
      continue;
    }
    const zhValue = translations[key];
    if (typeof zhValue !== 'string') { problems.push(`${key}: 译文不是字符串`); continue; }
    const enPh = placeholders(enValue);
    const zhPh = placeholders(zhValue);
    if (enPh !== zhPh) problems.push(`${key}: 占位符不一致 en=[${enPh}] zh=[${zhPh}] (en="${enValue}")`);
  }
  // 未在 en_us 中出现的键（可能失效或误写）
  const stale = Object.keys(translations).filter(k => !(k in en));
  return { problems, missing, stale };
}

function main() {
  // 1. 汇总 src 翻译，按命名空间归组
  const perNs = {};
  for (const [file, ns] of Object.entries(SRC_FILES)) {
    const data = readJson(path.join(SRC, 'src', file));
    for (const [key, value] of Object.entries(data)) {
      perNs[ns] ||= {};
      if (key in perNs[ns]) throw new Error(`src 重复键 ${key} (${file})`);
      perNs[ns][key] = value;
    }
  }

  // 2. 对照 mod-audit 校验并补空字幕
  const report = { namespaces: {} };
  const resources = {};
  for (const ns of Object.keys(AUDIT_FILES)) {
    const { en, existing } = loadAudit(ns);
    // 底座：原 JAR 自带 zh_cn 中仍然有效的键（保留可靠旧译，失效旧键名不进入覆盖文件）
    const base = {};
    for (const [key, value] of Object.entries(existing.zh || {})) {
      if (key in en) base[key] = value;
    }
    const zh = { ...base, ...(perNs[ns] || {}) };
    // 补空字幕键：en 值为空的字幕键，译为保持一致也写空
    for (const [key, value] of Object.entries(en)) {
      if (value === '' && !(key in zh)) zh[key] = '';
    }
    // 跳过 en_us 中作者误置的 'zh_cn' 键（值为空且不属于翻译体系），保持原文一致
    if ('zh_cn' in zh && !('zh_cn' in en)) delete zh.zh_cn;
    const { problems, missing, stale } = validateTranslations(ns, zh, en);
    report.namespaces[ns] = {
      enKeys: Object.keys(en).length,
      translated: Object.keys(zh).filter(k => k in en).length,
      missingCount: missing.length,
      missing,
      stale,
      problems
    };
    // 该命名空间未翻译的键不出现在覆盖文件中，由原 JAR 自带或后续批次处理
    resources[`kubejs/assets/${ns}/lang/zh_cn.json`] = zh;
  }

  // 3. 生成模块
  const module = {
    id: 'localization_zh_cn',
    title: '全模组简体中文补译（第一批：混沌诞生 / 次元门 / 地牢浮现）',
    requires: ['born_in_chaos_v1', 'dimdoors', 'dungeons_arise'],
    dependsOn: [],
    resources,
    lang: {}
  };
  fs.mkdirSync(path.dirname(MODULE_OUT), { recursive: true });
  fs.writeFileSync(MODULE_OUT, JSON.stringify(module, null, 1) + '\n', 'utf8');

  // 4. 写入覆盖率报告（分析产物）
  fs.writeFileSync(path.join(SRC, 'coverage-report.json'), JSON.stringify(report, null, 1) + '\n', 'utf8');

  // 5. 摘要
  let total = 0, missingTotal = 0, problemsTotal = 0;
  for (const [ns, r] of Object.entries(report.namespaces)) {
    total += r.translated;
    missingTotal += r.missingCount;
    problemsTotal += r.problems.length;
    console.log(`${ns}: en=${r.enKeys} 已译=${r.translated} 缺失=${r.missingCount} 失效键=${r.stale.length} 问题=${r.problems.length}`);
    for (const p of r.problems.slice(0, 10)) console.log('  ! ' + p);
  }
  console.log(`合计已译 ${total} 键，缺失 ${missingTotal} 键，占位符/格式问题 ${problemsTotal} 项。`);
  if (problemsTotal > 0) { console.error('存在格式问题，请修正 src 后重跑。'); process.exitCode = 1; }
}

main();
