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
  dungeons_arise: {jar: 'DungeonsArise-1.20.x-2.1.58-release.jar', prefix: 'wda_zh.'},
  silentgear: {jar: 'silent-gear-1.20.1-3.6.7.jar', prefix: 'sg_zh_'},
  immersiveengineering: {jar: 'ImmersiveEngineering-1.20.1-10.2.0-183.jar', prefix: 'ie_zh_'},
  enigmaticlegacy: {jar: 'EnigmaticLegacy-2.30.1.jar', prefix: 'el_zh_'}
};
// The original artist credits, proper name and literal command stay in en_us.
const original = new Set([
  'item.born_in_chaos_v1.ai', 'item.born_in_chaos_v1.serpumpkinhead_m.desc',
  'item.born_in_chaos_v1.anluka_doors.desc', 'item.dimdoors.creepy_record.desc',
  'item.dimdoors.white_void_record.desc', 'item.dimdoors.they_stare_back_record.desc',
  'commands.fabricconvert.usage',
  // 寂静装备：等级专名（F~MAX 评分体系，保留拉丁）与纯占位符模板
  'stat.silentgear.grade.MAX', 'stat.silentgear.grade.SSS',
  'item.silentgear.custom_gem',
  'stat.silentgear.grade.A', 'stat.silentgear.grade.B', 'stat.silentgear.grade.C',
  'stat.silentgear.grade.D', 'stat.silentgear.grade.E', 'stat.silentgear.grade.S', 'stat.silentgear.grade.SS',
  // 寂静装备：纯格式串与上游拟声（zh_cn 已本地化或无需翻译）
  'command.silentgear.stats.info.format', 'command.silentgear.stats.info.formatPart',
  'item.silentgear.repair_kit.material', 'item.silentgear.blueprint.slingshot.desc',
  'misc.silentgear.key', 'misc.silentgear.spaceBrackets', 'misc.silentgear.tooltip.material.keyHint',
  'stat.silentgear.armorFormat', 'stat.silentgear.displayFormat', 'stat.silentgear.durabilityFormat',
  'trait.silentgear.displayFormat',
  // 沉浸工程：涂装专名与作者彩蛋（上游 zh_cn 与 en_us 同值，保留原文）
  'desc.immersiveengineering.flavour.revolver.superchief',
  'desc.immersiveengineering.info.shader.details.bipride',
  'item.immersiveengineering.shader.name.rosequartz', 'item.immersiveengineering.shader.name.argo',
  'item.immersiveengineering.shader.name.sunstrike', 'item.immersiveengineering.shader.name.locus',
  'item.immersiveengineering.shader.name.felix', 'item.immersiveengineering.shader.name.sharkface',
  'item.immersiveengineering.shader.name.dragonsbreath', 'item.immersiveengineering.shader.name.hawk',
  'item.immersiveengineering.shader.name.eyas', 'item.immersiveengineering.shader.name.magnum',
  'item.immersiveengineering.shader.name.fox', 'item.immersiveengineering.shader.name.vaulttec',
  'item.immersiveengineering.shader.name.sponsor', 'item.immersiveengineering.shader.name.massfusion',
  'item.immersiveengineering.shader.name.lususnaturae', 'item.immersiveengineering.shader.name.vanguard',
  'item.immersiveengineering.shader.name.regal', 'item.immersiveengineering.shader.name.harrowed',
  'item.immersiveengineering.shader.name.taken', 'item.immersiveengineering.shader.name.ikelos',
  'item.immersiveengineering.shader.name.angelsthesis', 'item.immersiveengineering.shader.name.sutherland',
  'item.immersiveengineering.shader.name.exia', 'item.immersiveengineering.shader.name.crimsonlotus',
  'item.immersiveengineering.shader.name.dominator', 'item.immersiveengineering.shader.name.warbird',
  'item.immersiveengineering.shader.name.matrix', 'item.immersiveengineering.shader.name.twili',
  'item.immersiveengineering.shader.name.usurper', 'item.immersiveengineering.shader.name.ancient',
  'item.immersiveengineering.shader.name.glacis', 'item.immersiveengineering.shader.name.phoenix',
  'item.immersiveengineering.shader.name.radiant', 'item.immersiveengineering.shader.name.hollow',
  'item.immersiveengineering.shader.name.microshark', 'item.immersiveengineering.shader.name.n7',
  'item.immersiveengineering.shader.name.normandy', 'item.immersiveengineering.shader.name.omnitool',
  'item.immersiveengineering.shader.name.kindled', 'item.immersiveengineering.shader.name.darkfire',
  'item.immersiveengineering.shader.name.erruption', 'item.immersiveengineering.shader.name.terra',
  'item.immersiveengineering.shader.name.waaagh', 'item.immersiveengineering.shader.name.astartes',
  'item.immersiveengineering.shader.name.netherforged',
  'item.immersiveengineering.shader.name.transpride', 'item.immersiveengineering.shader.name.enbypride',
  'item.immersiveengineering.shader.name.gaypride', 'item.immersiveengineering.shader.name.lesbianpride',
  'item.immersiveengineering.shader.name.bipride', 'item.immersiveengineering.shader.name.acepride',
  // 沉浸工程：语言元数据与本地化格式串（上游 zh_cn 已适配）
  'language', 'language.code', 'language.region',
  'desc.immersiveengineering.info.fluidStored', 'desc.immersiveengineering.info.ift',
  'desc.immersiveengineering.info.percent', 'desc.immersiveengineering.flavour.fluidStack',
  // 神秘遗物：本地化注释、颜色码对照页、乱码效果页、格式码、数值与 JoJo 梗标题
  'gui.enigmaticlegacy.blazing_core__COMMENT',
  'gui.enigmaticlegacy.blazing_core_bar_offsetX', 'gui.enigmaticlegacy.blazing_core_bar_offsetY',
  'book.enigmaticlegacy.entry.lore_inscriber.page.11',
  'book.enigmaticlegacy.entry.lore_inscriber.page.15',
  'book.enigmaticlegacy.entry.lore_inscriber.page.16',
  'book.enigmaticlegacy.entry.astral_dust.heading.1',
  // 神秘遗物：上游 zh_cn 有意留空/保留的分段句柄与格式片段（不覆盖、不补译）
  'tooltip.enigmaticlegacy.void', 'tooltip.enigmaticlegacy.paragraph', 'tooltip.enigmaticlegacy.subformat',
  'tooltip.enigmaticlegacy.tilt', 'tooltip.enigmaticlegacy.theCube22', 'tooltip.enigmaticlegacy.code6',
  'tooltip.enigmaticlegacy.codeD', 'tooltip.enigmaticlegacy.enigmaticAmulet3',
  'tooltip.enigmaticlegacy.extradimensionalEyeX', 'tooltip.enigmaticlegacy.extradimensionalEyeY',
  'tooltip.enigmaticlegacy.extradimensionalEyeZ', 'tooltip.enigmaticlegacy.oceanStone3',
  'tooltip.enigmaticlegacy.voidPearl14', 'tooltip.enigmaticlegacy.etheriumArmorSetBonus6',
  'tooltip.enigmaticlegacy.infernalShield11', 'tooltip.enigmaticlegacy.theInfinitum10',
  'tooltip.enigmaticlegacy.enderSlayer13', 'tooltip.enigmaticlegacy.enigmaticEye3',
  'tooltip.enigmaticlegacy.enigmaticElytra3', 'tooltip.enigmaticlegacy.quotePlayer3',
  'tooltip.enigmaticlegacy.endAnchor4',
  'book.enigmaticlegacy.entry.etherium_sword.page.4', 'book.enigmaticlegacy.entry.etherium_scythe.page.4',
  'book.enigmaticlegacy.entry.nether_star.page.1', 'book.enigmaticlegacy.entry.nether_star.page.2',
  'book.enigmaticlegacy.entry.lore_inscriber.page.17', 'book.enigmaticlegacy.entry.extradimensional_eye.page.4',
  'book.enigmaticlegacy.entry.ender_rod.page.2', 'book.enigmaticlegacy.entry.forbidden_fruit.page.4',
  'book.enigmaticlegacy.entry.guardian_heart.page.9', 'book.enigmaticlegacy.entry.animal_guidebook.page.2',
  'book.enigmaticlegacy.entry.the_twist.page.4', 'book.enigmaticlegacy.entry.ancient_tomes.page.4',
  'book.enigmaticlegacy.entry.xp_scroll.page.4', 'book.enigmaticlegacy.entry.monster_charm.page.4',
  'book.enigmaticlegacy.entry.golden_ring.page.2', 'book.enigmaticlegacy.entry.enchanter_pearl.page.4',
  'book.enigmaticlegacy.entry.heaven_scroll.page.4', 'book.enigmaticlegacy.entry.sorrow_curse.page.3',
  'book.enigmaticlegacy.entry.the_infinitum.page.3'
]);
// 上游 zh_cn 自带缺陷，本批定点修正（不批量覆盖其他原译）。
const fixUpstream = new Set([
  'desc.immersiveengineering.info.colour' // 上游 zh 误带 %1$s，en 无占位符，会按字面量渲染
]);
// 上游语言表重复键例外：锁定命名空间、锁定文件、锁定键与完整值序列。JSON 对象加载取最后值。
// 离线已确认寂静装备 en_us 中 part.silentgear.type.cord 出现两次且值均为 "Cord"，无歧义。
// 离线已确认寂静装备 en_us 中 part.silentgear.type.cord 出现两次且值均为 "Cord"，无歧义。
const upstreamDupes = {
  silentgear: {
    'assets/silentgear/lang/en_us.json': {
      'part.silentgear.type.cord': ['Cord', 'Cord']
    }
  }
};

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
  const enKey = 'assets/' + ns + '/lang/en_us.json';
  const dupeEvidence = {};
  if (upstreamDupes[ns] && upstreamDupes[ns][enKey]) {
    // 宽容读取：先核对锁定文件中锁定键的完整值序列，再按 JSON 对象语义取最后值。
    const text = new TextDecoder('utf-8', {fatal: true}).decode(jar.read(enKey)).replace(/^\uFEFF/, '');
    for (const [key, expValues] of Object.entries(upstreamDupes[ns][enKey])) {
      const escaped = key.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      const re = new RegExp('"' + escaped + '"\\s*:\\s*("(?:\\\\.|[^"\\\\])*")', 'g');
      const actual = [...text.matchAll(re)].map(m => JSON.parse(m[1]));
      if (actual.length !== expValues.length || actual.some((v, i) => v !== expValues[i]))
        throw Error(ns + ' upstream duplicate key mismatch for ' + key);
      dupeEvidence[key] = actual;
    }
    const en = JSON.parse(text);
    return {en, zh: get('zh_cn'), dupeEvidence};
  }
  return {en: get('en_us'), zh: get('zh_cn'), dupeEvidence};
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
// 上游既有译文（含汉字且非自写）：仅保证非空、无损坏且为中文，不比对占位符与颜色序列。
// 上游中文包会重构句子并调整颜色码；自写译文仍走严格 validate。
function validateInherited(key, zh) {
  if (typeof zh !== 'string' || !zh.trim() || /[\u0000\uFFFD]/.test(zh))
    throw Error(key + ' empty, invalid or damaged translation');
  if (!/\p{Script=Han}/u.test(zh)) throw Error(key + ' untranslated text');
}
function overlay(ns, {en, zh}, translations) {
  const delta = Object.create(null);
  const counts = {englishKeys: Object.keys(en).length, sourceEmpty: 0, originalText: 0, inheritedChinese: 0, written: 0, fixedUpstream: 0};
  for (const key of Object.keys(translations)) {
    if (!Object.hasOwn(en, key)) throw Error(ns + ' stale key ' + key);
    // 豁免键允许原值为空格/格式码的原文（由下方 original 分支核对与 en 完全一致）
    if (!original.has(key) && (typeof translations[key] !== 'string' || !translations[key].trim())) throw Error(key + ' empty translation');
    // 豁免键保留上游 zh 值（含有意留空/分段），不视为覆盖；其原文一致性由下方 original 分支校验。
    if (!original.has(key) && !fixUpstream.has(key) && Object.hasOwn(zh, key) && zh[key] !== en[key] && zh[key] !== translations[key])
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
    if (fixUpstream.has(key) && Object.hasOwn(translations, key)) {
      validate(key, source, translations[key]);
      delta[key] = translations[key];
      counts.fixedUpstream++;
      continue;
    }
    const translated = Object.hasOwn(translations, key) ? translations[key] : zh[key];
    if (Object.hasOwn(translations, key)) {
      validate(key, source, translated);
    } else if (zh[key] === source) {
      // 上游 zh 与 en 同为拉丁（未本地化）：必须显式豁免或提供译文，防止静默回退
      validate(key, source, translated);
    } else {
      // 上游既有中文译文：保留原样，仅基础校验
      validateInherited(key, translated);
    }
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
    const langs = languages(jar, ns);
    const {delta, counts} = overlay(ns, {en: langs.en, zh: langs.zh}, tables[ns]);
    resources['kubejs/assets/' + ns + '/lang/zh_cn.json'] = delta;
    const row = {file: group.jar, sha256: jar.sha256, ...counts};
    if (Object.keys(langs.dupeEvidence).length) row.upstreamDuplicateKeys = langs.dupeEvidence;
    report.namespaces[ns] = row;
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
module.exports = {assembleModule, checkedJar, languages, manifest, parseJson, validate, overlay, upstreamDupes, modulePath, reportPath, read, encode};
