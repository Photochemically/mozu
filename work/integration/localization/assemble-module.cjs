// Build the optional zh_cn overlays from reviewed sources and the pinned local mod JARs.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const {archive} = require('../../l13/audit-lib.cjs');
const manifest = require('../../mod-audit/manifest.json');
const modulePath = path.join(__dirname, '../modules/localization_zh_cn.json');
const reportPath = path.join(__dirname, 'coverage-report.json');
const sourceDir = path.join(__dirname, 'src');
const groups = {
  born_in_chaos_v1: {jar: 'born_in_chaos_[Forge]1.20.1_1.7.5.jar', prefix: 'bic_zh_'},
  dimdoors: {jar: 'dimdoors-5.4.4-1.20.1-forge.jar', prefix: 'dd_zh_'},
  dungeons_arise: {jar: 'DungeonsArise-1.20.x-2.1.58-release.jar', prefix: 'wda_zh.'}
};
// The original artist credits, proper name and literal command stay in en_us.
const original = new Set([
  'item.born_in_chaos_v1.ai', 'item.born_in_chaos_v1.serpumpkinhead_m.desc',
  'item.born_in_chaos_v1.anluka_doors.desc', 'item.dimdoors.creepy_record.desc',
  'item.dimdoors.white_void_record.desc', 'item.dimdoors.they_stare_back_record.desc',
  'commands.fabricconvert.usage'
]);

function parseJson(text, label) {
  text = text.replace(/^\uFEFF/, '');
  const data = JSON.parse(text);
  // JSON.parse silently keeps only the last key. Tokenize complete strings so escaped
  // quotes, braces inside values and escaped spellings of an existing key are safe.
  const stack = [];
  for (const [token, string] of text.matchAll(/("(?:\\.|[^"\\])*")\s*:?|[{}]/g)) {
    if (token === '{') stack.push(new Set());
    else if (token === '}') stack.pop();
    else if (token.endsWith(':')) {
      const key = JSON.parse(string);
      if (stack.at(-1).has(key)) throw Error(label + ' duplicate key ' + key);
      stack.at(-1).add(key);
    }
  }
  if (!data || typeof data !== 'object' || Array.isArray(data)) throw Error(label + ' expected an object');
  return data;
}
const read = file => parseJson(fs.readFileSync(file, 'utf8'), file);
const encode = data => JSON.stringify(data, null, 1) + '\n';

function checkedJar(dir, pin) {
  if (!dir) throw Error('Set MOZU_MODS_DIR or pass the local mods directory as argument 1');
  if (!pin || path.basename(pin.file) !== pin.file) throw Error('Invalid mod pin');
  const jar = archive(path.join(dir, pin.file));
  if (jar.sha256 !== pin.sha256.toLowerCase()) throw Error('Wrong JAR fingerprint for ' + pin.file);
  return jar;
}

function languages(jar, ns) {
  const get = locale => {
    const key = 'assets/' + ns + '/lang/' + locale + '.json';
    if (locale === 'zh_cn' && !jar.names.includes(key)) return {};
    return parseJson(new TextDecoder('utf-8', {fatal: true}).decode(jar.read(key)), key);
  };
  return {en: get('en_us'), zh: get('zh_cn')};
}

function placeholders(value) {
  // Implicit arguments consume their own counter. Explicit positions may be reordered.
  let next = 1;
  const refs = [];
  for (const [, literal, index, kind] of value.matchAll(/%(?:(%)|(?:(\d+)\$)?([sdif])|)/g)) {
    refs.push(literal ? '%%' : kind ? (index || next++) + ':' + kind : '%');
  }
  return refs.sort().join(',');
}
function validate(key, en, zh) {
  if (typeof en !== 'string' || typeof zh !== 'string' || !zh.trim() || /[\u0000\uFFFD]/.test(zh))
    throw Error(key + ' empty, invalid or damaged translation');
  if (!/\p{Script=Han}/u.test(zh)) throw Error(key + ' untranslated text');
  if (placeholders(en) !== placeholders(zh)) throw Error(key + ' format argument mismatch');
  const colors = value => (value.match(/§.?/gu) || []).join('');
  if (colors(en) !== colors(zh)) throw Error(key + ' color or style sequence changed');
}
function overlay(ns, {en, zh}, translations) {
  const delta = Object.create(null);
  const counts = {englishKeys: Object.keys(en).length, sourceEmpty: 0, originalText: 0, inheritedChinese: 0, written: 0};
  for (const key of Object.keys(translations)) {
    if (!Object.hasOwn(en, key)) throw Error(ns + ' stale key ' + key);
    if (typeof translations[key] !== 'string' || !translations[key].trim()) throw Error(key + ' empty translation');
    if (Object.hasOwn(zh, key) && zh[key] !== en[key] && zh[key] !== translations[key])
      throw Error(key + ' overwrites a bundled translation');
  }
  for (const [key, source] of Object.entries(en)) {
    if (source === '') {
      if (Object.hasOwn(translations, key)) throw Error(key + ' authored empty key');
      counts.sourceEmpty++;
      continue;
    }
    if (original.has(key)) {
      if (translations[key] !== source) throw Error(key + ' original credit or command changed');
      counts.originalText++;
      continue;
    }
    const translated = Object.hasOwn(translations, key) ? translations[key] : zh[key];
    validate(key, source, translated);
    if (zh[key] === translated) counts.inheritedChinese++;
    else { delta[key] = translated; counts.written++; }
  }
  return {delta, counts};
}

function assembleModule(dir) {
  const tables = Object.fromEntries(Object.keys(groups).map(ns => [ns, Object.create(null)]));
  for (const file of fs.readdirSync(sourceDir).filter(f => f.endsWith('.json')).sort()) {
    const ns = Object.keys(groups).find(id => file.startsWith(groups[id].prefix));
    if (!ns) throw Error('Unknown localization source ' + file);
    const entries = read(path.join(sourceDir, file));
    for (const [key, value] of Object.entries(entries)) {
      if (Object.hasOwn(tables[ns], key)) throw Error(file + ' duplicate key ' + key);
      tables[ns][key] = value;
    }
  }
  const resources = {}, report = {namespaces: {}};
  for (const [ns, group] of Object.entries(groups)) {
    const jar = checkedJar(dir, manifest.find(p => p.file === group.jar));
    const {delta, counts} = overlay(ns, languages(jar, ns), tables[ns]);
    resources['kubejs/assets/' + ns + '/lang/zh_cn.json'] = delta;
    report.namespaces[ns] = {file: group.jar, sha256: jar.sha256, ...counts};
  }
  return {definition: {id: 'localization_zh_cn', title: '简体中文补译（混沌诞生、维度门、地牢浮现）',
    requires: Object.keys(groups), dependsOn: [], resources, lang: {}}, report};
}

if (require.main === module) {
  const {definition, report} = assembleModule(process.argv[2] || process.env.MOZU_MODS_DIR);
  // Finish validating all inputs before touching either output.
  fs.writeFileSync(modulePath, encode(definition));
  fs.writeFileSync(reportPath, encode(report));
  console.table(report.namespaces);
}
module.exports = {assembleModule, checkedJar, languages, manifest, parseJson, validate, overlay, modulePath, reportPath, read, encode};
