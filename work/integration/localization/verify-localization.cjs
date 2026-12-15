// Static review only. Verify source, generated overlays and both real integration builds.
'use strict';
const assert = require('node:assert/strict');
const {assembleModule, read, encode, parseJson, validate, overlay, modulePath, reportPath} = require('./assemble-module.cjs');
const {assemble} = require('../build.cjs');
const config = require('../config.json');
const moduleId = 'localization_zh_cn';

function verify(dir) {
  const {definition, report} = assembleModule(dir);
  // Compare parsed values to ignore formatting, but check duplicate names before comparing.
  assert.deepEqual(read(modulePath), JSON.parse(encode(definition)), 'Stale localization module');
  assert.deepEqual(read(reportPath), report, 'Stale localization evidence');
  const build = enabled => assemble({...config, modules: {...config.modules, [moduleId]: enabled}});
  const disabled = build(false), enabled = build(true);
  const added = [...enabled.files.keys()].filter(key => !disabled.files.has(key));
  const paths = ['born_in_chaos_v1','dimdoors','dungeons_arise','silentgear','immersiveengineering','enigmaticlegacy']
    .map(ns => 'kubejs/assets/' + ns + '/lang/zh_cn.json');
  assert.deepEqual(added.sort(), paths.sort());
  for (const [key, value] of disabled.files) assert.deepEqual(enabled.files.get(key), value, key);
  for (const key of paths) {
    const {content, modules} = enabled.files.get(key);
    assert.deepEqual(modules, [moduleId]);
    assert.deepEqual(parseJson(content, key), JSON.parse(encode(definition.resources[key])));
  }
  const dd = definition.resources['kubejs/assets/dimdoors/lang/zh_cn.json'];
  const bic = definition.resources['kubejs/assets/born_in_chaos_v1/lang/zh_cn.json'];
  const wda = definition.resources['kubejs/assets/dungeons_arise/lang/zh_cn.json'];
  const sg = definition.resources['kubejs/assets/silentgear/lang/zh_cn.json'];
  const ie = definition.resources['kubejs/assets/immersiveengineering/lang/zh_cn.json'];
  const el = definition.resources['kubejs/assets/enigmaticlegacy/lang/zh_cn.json'];
  assert.equal(Object.keys(wda).length, 2);
  assert.equal(dd['commands.pocket.placedSchem'], '已将结构 %s 放置在坐标 %s，所在世界为 %s。');
  assert.equal(dd['command.dimdoors.schematicv2.unknownSchematic'], '找不到结构“%s”，请检查命名空间“%s”。');
  for (const [material, chinese] of Object.entries({iron:'铁制', quartz:'石英', gold:'金制', unstable:'不稳定', oak:'橡木'})) {
    for (const kind of ['item','block']) assert.equal(dd[kind+'.dimdoors.'+material+'_dimensional_door'], chinese+'维度门');
  }
  for (const [id, value] of Object.entries(bic)) {
    if (!id.endsWith('_spawn_egg')) continue;
    const name = bic[id.replace(/^item\./, 'entity.').replace(/_spawn_egg$/, '')];
    assert.ok(name && value.includes(name), id);
  }
  assert.equal(dd['item.dimdoors.stable_fabric'], '稳定织物');
  // 第二批：寂静装备 / 沉浸工程 / 神秘遗物
  assert.equal(sg['part.silentgear.type.cord'], '线绳');
  assert.equal(sg['item.silentgear.cord'], '复合线绳');
  assert.equal(sg['block.silentgear.gear_smithing_table'], '装备锻造台');
  assert.equal(sg['trait.silentgear.void_ward'], '虚空守护');
  assert.equal(sg['advancements.silentgear.kachink1.title'], '咔锵！一');
  assert.equal(sg['item.silentgear.custom_gem'], undefined); // 纯占位符，不在补丁内
  assert.equal(sg['item.silentgear.tyrian_steel_ingot'], '泰瑞恩钢锭');
  assert.equal(ie['block.immersiveengineering.electromagnet'], '电磁铁');
  assert.equal(ie['entity.immersiveengineering.fusilier'], '火枪手');
  assert.equal(ie['item.immersiveengineering.shader.name.magnum'], undefined); // 涂装专名豁免，不进补丁
  assert.equal(ie['desc.immersiveengineering.info.colour'], '颜色：');
  assert.equal(ie['block.immersiveengineering.hempcrete_brick'], '麻凝土砖');
  assert.equal(el['item.enigmaticlegacy.eldritch_pan'], '贪婪之锅');
  assert.equal(el['effect.enigmaticlegacy.growing_hunger'], '渐增饥饿');
  assert.equal(el['gui.enigmaticlegacy.blazing_core_bar_title'], '热量');
  assert.equal(el['book.enigmaticlegacy.entry.lore_inscriber.page.13'], '&6&l地狱破坏者');
  assert.equal(el['book.enigmaticlegacy.entry.astral_dust.heading.1'], undefined); // 梗标题豁免，不进补丁
  assert.equal(el['tooltip.enigmaticlegacy.void'], undefined); // 上游留空分段，不进补丁
  assert.equal(el['tooltip.enigmaticlegacy.eldritchPanKills1'], '§d独特击杀：%s');
  const pack = enabled.files.get('kubejs/assets/expedition/lang/zh_cn.json');
  if (pack && config.modules.dimension_materials) {
    assert.equal(JSON.parse(pack.content)['material.expedition.stable_fabric'], dd['item.dimdoors.stable_fabric']);
  }
  console.log('Validated six pinned Chinese overlays, including build enabled and disabled.',
    {defaultEnabled: config.modules[moduleId] === true, enabled: enabled.files.size, disabled: disabled.files.size});
}

// Regressions for silent JSON overwrites, partial loss of formatting and reversed format arguments.
function negativeCases() {
  assert.throws(() => parseJson('{"nested":{"a":"一","\\u0061":"二"}}','test'),/duplicate key/);
  assert.deepEqual(parseJson('{"a":{"x":"{}"},"b":{"x":"x"}}', 'test'), {a:{x:'{}'},b:{x:'x'}});
  assert.throws(() => validate('test','word','  '),/empty/);
  assert.throws(() => validate('test','word','word'),/untranslated/);
  assert.throws(() => validate('test','§7use §9effect §7now','§7使用 §9效果'),/color/);
  assert.throws(() => validate('test','x %s %d','坐标 %d %s'),/argument/);
  assert.throws(() => validate('test','%1$s %2$s','%1$s %1$s 中文'),/argument/);
  validate('test','%1$s %2$s','%2$s 与 %1$s');
  assert.throws(() => overlay('test',{en:{key:'title'},zh:{}},{}),/empty/);
  assert.throws(() => overlay('test',{en:{},zh:{}},{key:'多余'}),/stale/);
  assert.throws(() => overlay('test',{en:{key:'title'},zh:{key:'原译'}},{key:'覆盖'}),/overwrites/);
}

negativeCases();
verify(process.argv[2] || process.env.MOZU_MODS_DIR);
