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
  const paths = ['born_in_chaos_v1','dimdoors','dungeons_arise','silentgear','immersiveengineering','enigmaticlegacy',
    'curios','apotheosis','attributeslib','create','patchouli','placebo','cloth-config2','caelus','lostcities','tacz','geckolib']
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
  assert.equal(el['tooltip.enigmaticlegacy.eldritchPanKills1'], '§d已击杀的生物种类：%s');
  // 第三批：小模组缺键与修正
  const cu = definition.resources['kubejs/assets/curios/lang/zh_cn.json'];
  const ap = definition.resources['kubejs/assets/apotheosis/lang/zh_cn.json'];
  const al = definition.resources['kubejs/assets/attributeslib/lang/zh_cn.json'];
  const cr = definition.resources['kubejs/assets/create/lang/zh_cn.json'];
  const pa = definition.resources['kubejs/assets/patchouli/lang/zh_cn.json'];
  const pl = definition.resources['kubejs/assets/placebo/lang/zh_cn.json'];
  const cf = definition.resources['kubejs/assets/cloth-config2/lang/zh_cn.json'];
  const cae = definition.resources['kubejs/assets/caelus/lang/zh_cn.json'];
  const lc = definition.resources['kubejs/assets/lostcities/lang/zh_cn.json'];
  const ta = definition.resources['kubejs/assets/tacz/lang/zh_cn.json'];
  assert.equal(cu['gui.curios.toggle.cosmetics'], '切换装饰品显示');
  assert.equal(cu['commands.curios.add.success'], '已为 %3$s 添加 %1$d 个 %2$s 类型栏位');
  assert.equal(ap['message.apotheosis.world_tiers_arent_real'], '世界层级仅在 Minecraft 1.21.1 及以上版本可用。此版本的 Apotheosis 改用基于维度的成长体系。');
  assert.equal(ap['enchantment.level.12'], undefined); // 罗马数字同值豁免，不进补丁
  assert.equal(al['attributeslib.gui.no_modifiers'], '无修饰项');
  assert.equal(cr['create.track_signal.mode_controlled_by_computer'], '信号模式由计算机控制');
  assert.equal(cr['advancement.create.speed_controller'], '工程师必备！胜过一切齿轮！');
  assert.equal(cr['create.generic.unit.rpm'], undefined); // 单位同值豁免，不进补丁
  assert.equal(pa['item.patchouli.guide_book'], '指南书');
  assert.equal(pl['key.categories.placebo'], '安慰剂（Placebo）');
  assert.equal(cf['text.cloth-config.disabled_tooltip'], '已禁用（未满足要求）');
  assert.equal(cae['caelus.fallFlying'], '鞘翅飞行');
  assert.equal(lc['generator.lc_cavern'], '失落洞窟');
  assert.equal(ta['commands.tacz.reload.backup'], '§a§l●§r 被覆盖的文件可以在 §c§nconfig/tacz/backup§r 文件夹中找到');
  assert.equal(ta['message.tacz.pre'], undefined); // 前缀同值豁免，不进补丁
  const ge = definition.resources['kubejs/assets/geckolib/lang/zh_cn.json'];
  assert.equal(ge['block.geckolib.gecko_habitat'], '壁虎栖息地');
  assert.equal(ge['item.geckolib.mutant_zombie_spawn_egg'], '突变僵尸刷怪蛋');
  const expected = {
    born_in_chaos_v1:[867,3,0],dimdoors:[501,4,0],dungeons_arise:[2,0,0],
    silentgear:[293,21,0],immersiveengineering:[61,60,1],enigmaticlegacy:[44,46,13]
  };
  for (const [ns,[written, exemptions, fixes]] of Object.entries(expected)) {
    const row = report.namespaces[ns];
    assert.deepEqual([row.written + row.fixedUpstream, row.originalText, row.fixedUpstream], [written, exemptions, fixes], ns);
    assert.equal(row.englishKeys, row.sourceEmpty + row.originalText + row.inheritedChinese + written, ns);
    assert.equal(Object.keys(definition.resources['kubejs/assets/' + ns + '/lang/zh_cn.json']).length, written, ns);
  }
  assert.deepEqual(report.namespaces.silentgear.upstreamDuplicateKeys,{'part.silentgear.type.cord':['Cord','Cord']});
  assert.equal(sg['material.silentgear.dimerald'], '钻翠石');
  assert.equal(sg['trait.silentgear.venom.desc'], '攻击时使目标中毒');
  assert.equal(sg['item.silentgear.hoe_head.nameProper'], '%s锄刃');
  assert.equal(sg['item.silentgear.hoe.nameProper'], '%s锄头');
  assert.equal(ie['subtitle.immersiveengineering.ore_dump'], '挖掘机：将矿石倒入漏斗');
  const line = id => el['tooltip.enigmaticlegacy.' + id];
  for (const id of ['theCube11','avariceScroll5','theInfinitum9'])
    assert.deepEqual(line(id).match(/%\d+\$s/g),['%1$s'], id);
  assert.deepEqual(line('cosmicScroll12').match(/%\d+\$s/g), ['%1$s','%2$s']);
  for (const id of ['theCube13','cosmicScroll13','theInfinitum10','avariceScroll6'])
    assert.doesNotMatch(line(id),/%\d+\$s/);
  const pack = enabled.files.get('kubejs/assets/expedition/lang/zh_cn.json');
  if (pack && config.modules.dimension_materials) {
    assert.equal(JSON.parse(pack.content)['material.expedition.stable_fabric'], dd['item.dimdoors.stable_fabric']);
  }
  console.log('Validated seventeen pinned Chinese overlays, including build enabled and disabled.',
    {defaultEnabled: config.modules[moduleId] === true, enabled: enabled.files.size, disabled: disabled.files.size});
}

// Regressions for silent JSON overwrites, partial loss of formatting and reversed format arguments.
function negativeCases() {
  // An upstream exception cannot exempt a whole language file or its nested objects.
  const allowed = {'part.silentgear.type.cord':['Cord','Cord']};
  const pair = '"part.silentgear.type.cord":"Cord","part.silentgear.type.cord":"Cord"';
  const proof = {};
  parseJson('{' + pair + '}', 'test', allowed, proof);
  assert.deepEqual(proof, allowed);
  assert.throws(() => parseJson('{' + pair + '}', 'test'), /duplicate key/);
  assert.throws(() => parseJson('{' + pair + ',"a":"a","\\u0061":"b"}', 'test', allowed), /duplicate key/);
  assert.throws(() => parseJson('{' + pair + ',"nested":{' + pair + '}}', 'test', allowed), /duplicate key/);
  assert.throws(() => parseJson('{' + pair.replace('Cord','Changed') + '}', 'test', allowed), /mismatch/);
  assert.throws(() => parseJson('{}', 'test', allowed), /mismatch/);
  assert.throws(() => validate('test','!&5Caption','!&6标题'),/color/);
  assert.throws(() => validate('test','!&5Caption','&5标题'),/layout/);
  assert.throws(() => validate('test','A<br2/>B','甲乙'),/layout/);
  assert.throws(() => validate('test','A\nB','甲乙'),/layout/);
  assert.throws(() => overlay('enigmaticlegacy',{en:{a:'%1$s'},zh:{a:'固定为 85%'}},{}),/argument/);
  assert.throws(() => overlay('enigmaticlegacy',{en:{a:'value'},zh:{a:'多余 %2$s'}},{}),/argument/);
  assert.throws(() => overlay('silentgear',{en:{a:'§5text'},zh:{a:'内容'}},{}),/color/);
  const key = 'tooltip.enigmaticlegacy.theInfinitum9';
  assert.throws(() => overlay('enigmaticlegacy',{en:{[key]:'%1$s'},zh:{[key]:'固定为 85%'}},{}),/missing reviewed/);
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
