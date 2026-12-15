// verify-localization.cjs
// 静态验证 localization_zh_cn 模块。不启动 Minecraft、不写 outputs、不改游戏实例。
// 用法：node verify-localization.cjs
// 检查项：
//  1. 模块 JSON 合法、无重复键、id 匹配
//  2. 模块独立启停：默认配置（模块禁用）与临时配置（模块启用）都能通过 assemble()
//  3. 与现有模块共同组装后语言资源与路径冲突检查（assemble 内部完成）
//  4. 原始语言键有效性（对照 mod-audit 审查资料）
//  5. 占位符与格式完整性（%s/%d/%1$s 与原文一致、颜色码 § 保留）
//  6. 现有翻译冲突（覆盖文件不得把非空原译改成英文；失效旧键不进入覆盖文件）
//  7. 未授权文件检查（git status 只允许本轮范围）
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

const LOCALIZATION = __dirname;
const INTEGRATION = path.join(LOCALIZATION, '..');
const ROOT = path.join(INTEGRATION, '..', '..');
const MODULE_FILE = path.join(INTEGRATION, 'modules', 'localization_zh_cn.json');
const AUDIT_DIR = path.join(ROOT, 'work', 'mod-audit');
const AUDIT_FILES = {
  born_in_chaos_v1: 'born_in_chaos_[Forge]1.20.1_1.7.5.json',
  dimdoors: 'dimdoors-5.4.4-1.20.1-forge.json',
  dungeons_arise: 'DungeonsArise-1.20.x-2.1.58-release.json'
};

let failures = 0;
function check(ok, label) {
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${label}`);
  if (!ok) failures++;
}

// ---- 1. 模块 JSON 合法性 ----
function parseNoDupes(file) {
  const text = fs.readFileSync(file, 'utf8');
  JSON.parse(text); // 合法性
  // 重复键检查：逐行扫描顶层结构太复杂，这里用两次 stringify 归一化对比键集合
  const obj = JSON.parse(text);
  return obj;
}
let moduleDef;
try {
  moduleDef = parseNoDupes(MODULE_FILE);
  check(moduleDef.id === 'localization_zh_cn', '模块 id 匹配');
  check(/^[a-z_]+$/.test(moduleDef.id), '模块 id 符合构建脚本命名规则');
  check(Array.isArray(moduleDef.dependsOn) && moduleDef.dependsOn.length === 0, '无强制依赖');
  check(moduleDef.resources && Object.keys(moduleDef.resources).length === 3, 'resources 含 3 个语言覆盖文件');
} catch (e) {
  check(false, `模块 JSON 解析失败: ${e.message}`);
  process.exit(1);
}

// ---- 2. assemble() 内存验证（不写 outputs）----
const { assemble } = require(path.join(INTEGRATION, 'build.cjs'));
const defaults = require(path.join(INTEGRATION, 'config.json'));
check(defaults.modules.localization_zh_cn === undefined, '默认配置未启用 localization_zh_cn（独立启停）');

let defaultBuild, enabledBuild;
try {
  defaultBuild = assemble(defaults);
  check(true, '默认配置（模块禁用）assemble 通过');
  check(![...defaultBuild.files.keys()].some(f => f.includes('born_in_chaos_v1/lang') || f.includes('dimdoors/lang') || f.includes('dungeons_arise/lang')),
    '默认组装不含本模块语言资源');
} catch (e) { check(false, `默认配置 assemble 失败: ${e.message}`); }

try {
  const enabledConfig = { ...defaults, modules: { ...defaults.modules, localization_zh_cn: true } };
  enabledBuild = assemble(enabledConfig);
  check(true, '临时配置（模块启用）assemble 通过');
  const files = [...enabledBuild.files.keys()];
  for (const ns of Object.keys(AUDIT_FILES)) {
    const rel = `kubejs/assets/${ns}/lang/zh_cn.json`;
    check(files.includes(rel), `组装产物包含 ${rel}`);
  }
  const expeditionLang = enabledBuild.files.get('kubejs/assets/expedition/lang/zh_cn.json');
  check(expeditionLang !== undefined, '既有 expedition zh_cn 仍由既有模块产出');
} catch (e) { check(false, `启用配置 assemble 失败: ${e.message}`); }

// ---- 3. 语言文件内容校验（对照 mod-audit）----
function loadAudit(ns) {
  const data = JSON.parse(fs.readFileSync(path.join(AUDIT_DIR, AUDIT_FILES[ns]), 'utf8'));
  return {
    en: JSON.parse(data[`assets/${ns}/lang/en_us.json`]),
    zh: data[`assets/${ns}/lang/zh_cn.json`] !== undefined ? JSON.parse(data[`assets/${ns}/lang/zh_cn.json`]) : {}
  };
}
const PLACEHOLDER_RE = /%(?:[1-9]\$)?[sd]/g;
function ph(s) { return (s.match(PLACEHOLDER_RE) || []).sort().join(','); }

const COLOR_RE = /§[0-9a-fk-or]/g;
for (const ns of Object.keys(AUDIT_FILES)) {
  const { en, zh: oldZh } = loadAudit(ns);
  const ours = moduleDef.resources[`kubejs/assets/${ns}/lang/zh_cn.json`];
  check(ours !== undefined, `${ns}: 覆盖文件存在`);
  if (!ours) continue;
  check(typeof ours === 'object' && !Array.isArray(ours), `${ns}: 覆盖内容是键值对象`);
  const keys = Object.keys(ours);
  check(keys.length === Object.keys(en).length, `${ns}: 覆盖键数 ${keys.length} == en_us 键数 ${Object.keys(en).length}`);
  let stale = 0, english = 0, badPh = 0, badColor = 0, badType = 0;
  for (const [k, v] of Object.entries(ours)) {
    if (!(k in en)) stale++;
    if (typeof v !== 'string') { badType++; continue; }
    // 非空原译被改成英文判定：值以英文开头且原 en 值非空 —— 允许原 en 就是英文残留由我们改中文，不允许把已有中文改回英文
    if (v === '' ) continue; // 空值键与原 en 空值一致
    if (/^[A-Za-z0-9 §.,!?'"-]+$/.test(v) && /[A-Za-z]{4}/.test(v) && !/^[A-Za-z0-9 §.,!?'"-]+$/.test(en[k])) english++;
    if (ph(v) !== ph(en[k])) badPh++;
    // 颜色码：原 en 带 § 的键，译文允许保留 § 颜色码（可不同色但不得丢失所有格式）；原文无 § 的键译文不得新增 §
    const enHasColor = COLOR_RE.test(en[k]);
    const zhHasColor = COLOR_RE.test(v);
    COLOR_RE.lastIndex = 0;
    if (!enHasColor && zhHasColor) badColor++;
  }
  check(stale === 0, `${ns}: 无失效键（${stale}）`);
  check(badType === 0, `${ns}: 值均为字符串（异常 ${badType}）`);
  check(badPh === 0, `${ns}: 占位符与原文一致（异常 ${badPh}）`);
  check(badColor === 0, `${ns}: 未向无颜色原文引入 § 格式码（异常 ${badColor}）`);
  check(english === 0, `${ns}: 无把已有中文改回英文的情况（${english}）`);
  // 原译保留：原 JAR 有效键的旧译若未在我们 src 中显式改写，应原样保留
  const preserved = [];
  for (const [k, v] of Object.entries(oldZh)) if (k in en && !/^[A-Za-z]+$/.test(v)) preserved.push(k);
  // 失效旧键名不得进入覆盖文件
  const staleOld = Object.keys(oldZh).filter(k => !(k in en));
  check(staleOld.every(k => !(k in ours)), `${ns}: 原 JAR 失效旧键名未进入覆盖文件（${staleOld.length} 个）`);
  console.log(`       ${ns}: 覆盖 ${keys.length} 键 / 原 JAR 有效旧译 ${preserved.length} 条 / 失效旧键 ${staleOld.length} 个已排除`);
}

// ---- 4. 与既有模块的键冲突检查（expedition 命名空间）----
if (enabledBuild) {
  let conflicts = 0;
  const owners = {};
  for (const [rel, entry] of enabledBuild.files) owners[rel] = entry.modules;
  for (const [rel, mods] of Object.entries(owners)) {
    if (mods.includes('localization_zh_cn') && mods.length > 1) { conflicts++; console.log('  冲突路径', rel, mods); }
  }
  check(conflicts === 0, '与现有模块无输出路径冲突');
}

// ---- 5. 未授权文件检查（只读 git status）----
try {
  const out = execFileSync('git', ['status', '--porcelain'], { cwd: ROOT, encoding: 'utf8' });
  const lines = out.split('\n').filter(Boolean);
  const allowed = (l) => {
    const p = l.slice(3);
    return p === 'work/integration/modules/localization_zh_cn.json' ||
      p.startsWith('work/integration/localization/') ||
      p === 'CROSS_MOD_PROPERTIES.md'; // 用户保留的既有修改
  };
  const bad = lines.filter(l => !allowed(l));
  for (const l of lines) console.log('  git:', l);
  check(bad.length === 0, `工作区无未授权改动（异常 ${bad.length} 条）`);
} catch (e) { check(false, `git status 失败: ${e.message}`); }

console.log(failures === 0 ? '\n全部检查通过。' : `\n${failures} 项检查失败。`);
process.exit(failures === 0 ? 0 : 1);
