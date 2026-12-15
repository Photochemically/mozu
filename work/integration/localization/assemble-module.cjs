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
  enigmaticlegacy: {jar: 'EnigmaticLegacy-2.30.1.jar', prefix: 'el_zh_'},
  curios: {jar: 'curios-forge-5.14.1+1.20.1.jar', prefix: 'cu_zh_'},
  apotheosis: {jar: 'Apotheosis-1.20.1-7.4.8.jar', prefix: 'ap_zh_'},
  attributeslib: {jar: 'ApothicAttributes-1.20.1-1.3.7.jar', prefix: 'al_zh_'},
  create: {jar: 'create-1.20.1-6.0.8.jar', prefix: 'cr_zh_'},
  patchouli: {jar: 'Patchouli-1.20.1-85-FORGE.jar', prefix: 'pa_zh_'},
  placebo: {jar: 'Placebo-1.20.1-8.6.3.jar', prefix: 'pl_zh_'},
  'cloth-config2': {jar: 'cloth-config-11.1.136-forge.jar', prefix: 'cf_zh_'},
  caelus: {jar: 'caelus-forge-3.2.0+1.20.1.jar', prefix: 'ca_zh_'},
  lostcities: {jar: 'lostcities-1.20-7.5.7.jar', prefix: 'lc_zh_'},
  tacz: {jar: 'tacz-1.20.1-1.1.8-hotfix2.jar', prefix: 'ta_zh_'},
  geckolib: {jar: 'geckolib-forge-1.20.1-4.8.4.jar', prefix: 'ge_zh_'}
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
  'tooltip.enigmaticlegacy.infernalShield11',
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
// 上游中文包系统性重构句式/颜色码的命名空间：继承键仅校验参数与编码，不比对颜色序列。
// （神秘遗物 123 键、TaCZ 2 键颜色与 en 不同，均为上游有意调整）
const relaxedInherited = new Set(['enigmaticlegacy', 'tacz']);
// Keep related lines together. Each runtime call receives its own argument list.
const fixUpstream = new Set([
  'desc.immersiveengineering.info.colour',
  ...['theCube11', 'theCube12', 'theCube13', 'theCube14', 'theCube15', 'theCube16', 'avariceScroll5', 'avariceScroll6', 'theInfinitum9', 'theInfinitum10', 'cosmicScroll12', 'cosmicScroll13', 'cosmicScroll14']
    .map(id => 'tooltip.enigmaticlegacy.' + id),
  // 上游 zh 占位符类型错位（%s 接收 int、%d 接收 string，运行时格式化会报错）
  'commands.curios.add.success', 'commands.curios.remove.success',
  // 上游 zh 含字面 99%，en 无占位符，字面 % 会被计入格式参数
  'advancement.create.speed_controller'
]);
// 上游语言表重复键例外：锁定命名空间、锁定文件、锁定键与完整值序列。JSON 对象加载取最后值。
// 离线已确认寂静装备 en_us 中 part.silentgear.type.cord 出现两次且值均为 "Cord"，无歧义。
// 神化与属性库的 comment_id 为作者注释键（en/zh 各重复且值一致），逐值序列锁定。
const upstreamDupes = {
  silentgear: {
    'assets/silentgear/lang/en_us.json': {
      'part.silentgear.type.cord': ['Cord', 'Cord']
    }
  },
  apotheosis: {
    'assets/apotheosis/lang/en_us.json': {
      comment_id: ['/Adventure Module', '/Adventure + Gateways Compat', '/Advancements', '/Spawner Module',
        '/Enchantment Module', '/Vanilla', '/Potion Module', '/Anvil Module', '/Garden Module',
        '/Villager Module', '/Misc', 'Guidebook']
    },
    'assets/apotheosis/lang/zh_cn.json': {
      comment_id: ['/冒险模块', '/Adventure + Gateways Compat', '/进度', '/刷怪笼模块', '/附魔模块',
        '/原版', '/药水模块', '/铁砧模块', '/花园模块', '/村民模块', '/杂项', '指南书']
    }
  },
  attributeslib: {
    'assets/attributeslib/lang/en_us.json': {
      comment_id: ['MobFx - descriptions are duplicated for JEED support.', 'Damage Sources']
    },
    'assets/attributeslib/lang/zh_cn.json': {
      comment_id: ['/MobFx - 为了支持JEED，描述是重复的。', 'Damage Sources']
    }
  }
};
// 上游语言表注释键：锁定键名，不进补丁、不做汉检（值序列已由 upstreamDupes 锁定）。
const commentKeys = new Set(['comment_id']);
// 上游同值拉丁键（en===zh）：仅限锁定命名空间内的具体键或极窄模式，逐键记录证据。
// 若上游值不再与 en 一致或 src 提供了译文，将直接报错，防止静默回退。
const upstreamLatin = {
  apotheosis: {
    // 附魔等级罗马数字（0、XI~CXXVII），中文同样保留罗马数字惯例
    prefixes: [['enchantment.level.', /^[0-9IVXLCDM]+$/]],
    keys: new Set(['misc.apotheosis.affix_bounds', 'affix.apotheosis.cooldown',
      'item.apotheosis.gem.apotheosis:epic', 'text.apotheosis.dot_prefix',
      'misc.apotheosis.concat', 'potion.potency.3'])
  },
  attributeslib: {prefixes: [], keys: new Set([
    'attributeslib.value.flat', 'attributeslib.value.percent', 'attributeslib.modifier.plus',
    'attributeslib.modifier.take', 'attributeslib.modifier.bool'
  ])},
  create: {prefixes: [], keys: new Set([
    'advancement.create.extendo_grip', 'create.command.killTPSCommand',
    'create.command.killTPSCommand.argument.tickTime', 'create.generic.unit.rpm',
    'create.generic.unit.ticks', 'create.ponder.chain_gearshift.text_6',
    'create.ponder.shared.rpm16', 'create.ponder.shared.rpm32', 'create.ponder.shared.rpm8',
    'create.tooltip.keyCtrl', 'create.tooltip.keyShift',
    'create.boiler.heat_dots', 'create.display_source.value_list.million',
    'create.display_source.value_list.thousand', 'create.flap_display.cycles.alphabet',
    'create.flap_display.cycles.fluid_units', 'create.flap_display.cycles.instant',
    'create.flap_display.cycles.numeric', 'create.flap_display.cycles.pixel',
    'create.flap_display.cycles.shortened_numbers', 'create.generic.daytime.am',
    'create.generic.daytime.pm', 'create.generic.notes', 'create.generic.unit.buckets',
    'create.generic.unit.degrees', 'create.generic.unit.millibuckets',
    'create.generic.unit.stress', 'create.gui.threshold_switch.pulley_y_level',
    'create.ponder.clockwork_bearing.text_3', 'create.ponder.clockwork_bearing.text_4',
    'create.schedule.condition.time_of_day.digital_format', 'create.train_map.train_at_station'
  ])},
  'cloth-config2': {prefixes: [], keys: new Set([
    'modifier.cloth-config.alt', 'modifier.cloth-config.ctrl',
    'modifier.cloth-config.shift', 'text.cloth-config.testing.2'
  ])},
  tacz: {prefixes: [], keys: new Set(['message.tacz.pre'])},
  patchouli: {prefixes: [], keys: new Set([
    'item.patchouli:intro_book.name', 'patchouli.gui.lexicon.sad',
    'patchouli.gui.lexicon.visualize_letter'
  ])}
};
// 上游 zh 有意本地化的纯格式串（无汉字、en!==zh，如全角冒号/引号、点阵装饰）。
// 参数序列必须与 en 一致（checkArguments），锁定键名，src 不得提供译文。
const upstreamFormat = new Set([
  'bonus.apotheosis:enchantment.desc', 'misc.apotheosis.value_concat', 'info.apotheosis.weight',
  'create.boiler.size_dots', 'create.boiler.water_dots', 'create.generic.in_quotes',
  'create.schedule.condition.for_x_time', 'create.schedule.condition.threshold.x_units_of_item',
  'create.tooltip.brass_tunnel.contains_entry',
  'patchouli.gui.lexicon.button.resize.verybig.container',
  'gui.tacz.gun_smith_table.error.id'
]);

function parseJson(text, label, exceptions = {}, evidence = {}) {
  text = text.replace(/^\uFEFF/, '');
  const data = JSON.parse(text);
  if (!data || typeof data !== 'object' || Array.isArray(data)) throw Error(label + ' expected an object');
  // Decode escaped key names and track object scope. Only audited top-level strings
  // may repeat, with every value and occurrence checked in source order.
  const stack = [];
  const occurrences = Object.create(null);
  for (const match of text.matchAll(/("(?:\\.|[^"\\])*")\s*:?|[{}]/g)) {
    const [token, string] = match;
    if (token === '{') stack.push(new Set());
    else if (token === '}') stack.pop();
    else if (token.endsWith(':')) {
      const key = JSON.parse(string);
      if (stack.length === 1 && Object.hasOwn(exceptions, key)) {
        const value = text.slice(match.index + token.length).match(/^\s*("(?:\\.|[^"\\])*")/);
        if (!value) throw Error(label + ' upstream duplicate value must be a string for ' + key);
        (occurrences[key] ??= []).push(JSON.parse(value[1]));
      } else if (stack.at(-1).has(key)) throw Error(label + ' duplicate key ' + key);
      stack.at(-1).add(key);
    }
  }
  for (const [key, values] of Object.entries(exceptions)) {
    if (JSON.stringify(occurrences[key]) !== JSON.stringify(values))
      throw Error(label + ' upstream duplicate key mismatch for ' + key);
    evidence[key] = occurrences[key];
  }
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
  const dupeEvidence = {};
  const get = locale => {
    const key = 'assets/' + ns + '/lang/' + locale + '.json';
    if (locale === 'zh_cn' && !jar.names.includes(key)) return {};
    const exceptions = upstreamDupes[ns]?.[key];
    if (exceptions && jar.sha256 !== manifest.find(p => p.file === groups[ns].jar)?.sha256.toLowerCase())
      throw Error(ns + ' duplicate exception requires the pinned JAR');
    return parseJson(new TextDecoder('utf-8', {fatal: true}).decode(jar.read(key)), key, exceptions, dupeEvidence);
  };
  return {en: get('en_us'), zh: get('zh_cn'), dupeEvidence};
}
function placeholders(value, argumentsOnly = false) {
  // Explicit argument positions can change order. Escaped percents consume no argument.
  let next = 1;
  const refs = [];
  for (const [, literal, index, kind] of value.matchAll(/%(?:(%)|(?:(\d+)\$)?([sdif])|)/g)) {
    if (kind) refs.push((index || next++) + ':' + kind);
    else if (!argumentsOnly) refs.push(literal ? '%%' : '%');
  }
  return refs.sort().join(',');
}
function validateText(key, value) {
  if (typeof value !== 'string' || !value.trim() || /[\u0000\uFFFD]/.test(value))
    throw Error(key + ' empty, invalid or damaged translation');
  if (!/\p{Script=Han}/u.test(value)) throw Error(key + ' untranslated text');
}
function validate(key, en, zh) {
  validateText(key, zh);
  if (typeof en !== 'string' || placeholders(en) !== placeholders(zh))
    throw Error(key + ' format argument mismatch');
  const colors = value => (value.match(/§.?|&[0-9a-fklmnor]/giu) || []).join('');
  if (colors(en) !== colors(zh)) throw Error(key + ' color or style sequence changed');
  const layout = value => (value.match(/^!|<br\d?\/>|\r?\n/g) || []).join('|');
  if (layout(en) !== layout(zh)) throw Error(key + ' layout marker changed');
}
function checkArguments(key, en, zh) {
  // EL sometimes splits a translated paragraph differently. Only literal text and styling
  // can move between calls. A dynamic argument is available only on its original key.
  if (typeof zh !== 'string' || /[\u0000\uFFFD]/.test(zh) || placeholders(en,true) !== placeholders(zh,true))
    throw Error(key + ' inherited argument or encoding mismatch');
}
function overlay(ns, {en, zh}, translations) {
  const delta = Object.create(null);
  const counts = {englishKeys: Object.keys(en).length, sourceEmpty: 0, originalText: 0, inheritedChinese: 0, written: 0, fixedUpstream: 0, commentKeys: 0, upstreamLatin: 0};
  const latinEvidence = [];
  for (const key of Object.keys(translations)) {
    if (!Object.hasOwn(en, key)) throw Error(ns + ' stale key ' + key);
    if (!original.has(key) && !fixUpstream.has(key) && Object.hasOwn(zh,key)
        && zh[key] !== en[key] && zh[key] !== translations[key])
      throw Error(key + ' overwrites a bundled translation');
  }
  const latin = upstreamLatin[ns];
  const latinMatches = key => {
    if (latin && latin.keys.has(key)) return true;
    return !!(latin && latin.prefixes.some(([prefix, re]) => key.startsWith(prefix) && re.test(en[key])));
  };
  for (const [key, source] of Object.entries(en)) {
    const authored = Object.hasOwn(translations,key);
    const inherited = Object.hasOwn(zh,key);
    if (source === '') {
      if (authored) throw Error(key + ' authored empty key');
      counts.sourceEmpty++;
    } else if (commentKeys.has(key)) {
      // 作者注释键：跳过补丁与校验，值序列由 upstreamDupes 锁定
      counts.commentKeys++;
    } else if (original.has(key)) {
      // Do not duplicate third-party book paragraphs just to keep the packaged Chinese page.
      const book = ns === 'enigmaticlegacy' && key.startsWith('book.enigmaticlegacy.');
      if (book ? (authored || !inherited) : translations[key] !== source)
        throw Error(key + ' original credit, command or fragment changed');
      if (inherited) checkArguments(key, source, zh[key]);
      counts.originalText++;
    } else if (fixUpstream.has(key)) {
      if (!authored || !inherited || translations[key] === zh[key]) throw Error(key + ' missing reviewed upstream fix');
      validate(key, source, translations[key]);
      delta[key] = translations[key];
      counts.fixedUpstream++;
    } else if (latinMatches(key)) {
      // 上游同值拉丁专名/单位：en===zh 且未提供译文时跳过；否则报错防静默回退
      if (authored) throw Error(key + ' upstream latin key must not be translated');
      if (!inherited || zh[key] !== source) throw Error(key + ' upstream latin exemption mismatch');
      latinEvidence.push(key);
      counts.upstreamLatin++;
    } else if (upstreamFormat.has(key)) {
      // 上游已本地化的纯格式串：参数序列必须与 en 一致，不进补丁、不做汉检
      if (authored) throw Error(key + ' upstream format key must not be translated');
      if (!inherited) throw Error(key + ' upstream format exemption requires bundled value');
      checkArguments(key, source, zh[key]);
      counts.upstreamLatin++;
    } else if (authored) {
      validate(key, source, translations[key]);
      if (zh[key] === translations[key]) counts.inheritedChinese++;
      else { delta[key] = translations[key]; counts.written++; }
    } else {
      validateText(key, zh[key]);
      if (relaxedInherited.has(ns)) checkArguments(key, source, zh[key]);
      else validate(key, source, zh[key]);
      counts.inheritedChinese++;
    }
  }
  return {delta, counts, latinEvidence};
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
    const {delta, counts, latinEvidence} = overlay(ns, {en: langs.en, zh: langs.zh}, tables[ns]);
    resources['kubejs/assets/' + ns + '/lang/zh_cn.json'] = delta;
    const row = {file: group.jar, sha256: jar.sha256, ...counts};
    if (Object.keys(langs.dupeEvidence).length) row.upstreamDuplicateKeys = langs.dupeEvidence;
    if (latinEvidence.length) row.upstreamLatinKeys = latinEvidence;
    report.namespaces[ns] = row;
  }
  return {definition: {id: 'localization_zh_cn', title: '简体中文补译（混沌诞生、维度门、地牢浮现、寂静装备、沉浸工程、神秘遗物及全包小模组）',
    requires: Object.keys(groups), dependsOn: [], resources, lang: {}}, report};
}

if (require.main === module) {
  const {definition, report} = assembleModule(process.argv[2] || process.env.MOZU_MODS_DIR);
  // Finish validating all inputs before touching either output.
  fs.writeFileSync(modulePath, encode(definition));
  fs.writeFileSync(reportPath, encode(report));
  console.table(report.namespaces);
}
module.exports = {assembleModule, checkedJar, languages, manifest, parseJson, validate, overlay, upstreamDupes, upstreamLatin, upstreamFormat, commentKeys, modulePath, reportPath, read, encode};
