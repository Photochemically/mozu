// Static review only. Verify source, generated overlays and both real integration builds.
'use strict';
const assert = require('node:assert/strict');
const {assembleModule, read, encode, parseJson, validate, overlay, modulePath, reportPath, languages, upstreamDupes} = require('./assemble-module.cjs');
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
    'curios','apotheosis','attributeslib','create','patchouli','placebo','cloth-config2','caelus']
    .map(ns => 'kubejs/assets/' + ns + '/lang/zh_cn.json');
  assert.deepEqual(report.ieManual, {english:84, inherited:81, added:['clinker_brick.txt','dyes.txt','electromagnet.txt']});
  const manuals=report.ieManual.added.map(file=>'kubejs/assets/immersiveengineering/manual/zh_cn/'+file);
  assert.deepEqual(added.sort(), [...paths,...manuals].sort());
  for (const file of manuals) {
    const {content,modules}=enabled.files.get(file);
    assert.deepEqual(modules,[moduleId]);
    assert.equal(content,definition.resources[file]);
    assert.equal(typeof content,'string');
  }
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
  // Curios passes count/type/player for grow/shrink, type/count/player for set.
  const render = (key,...slots) => cu['commands.curios.'+key+'.success'].replace(/%(\d+)\$[sd]/g, (_,i)=>slots[i-1]);
  assert.equal(cu['gui.curios.toggle.cosmetics'], '切换装饰品栏');
  assert.equal(render('add',2,'戒指','玩家甲'), '已为 玩家甲 增加 2 个 戒指 栏位');
  assert.equal(render('remove',3,'戒指','玩家乙'), '已为 玩家乙 移除 3 个 戒指 栏位');
  assert.equal(render('set','戒指',4,'玩家丙'), '已将 玩家丙 的 戒指 栏位数量设为 4');
  assert.equal(render('replace','戒指','玩家丁','铜戒指'), '已将 玩家丁 的 戒指 栏位中的物品替换为 铜戒指');
  assert.match(ap['message.apotheosis.world_tiers_arent_real'], /1\.21\.1.*按维度/);
  assert.equal(ap['enchantment.level.12'], undefined);
  assert.equal(al['attributeslib.gui.no_modifiers'], '无调节器');
  assert.equal(cr['create.track_signal.mode_controlled_by_computer'], '信号模式由计算机控制');
  assert.equal(cr['advancement.create.speed_controller'], undefined);
  assert.equal(cr['create.generic.unit.rpm'], undefined);
  assert.equal(pa['item.patchouli.guide_book'], '指南书');
  assert.equal(pl['key.categories.placebo'], 'Placebo 按键');
  assert.equal(cf['text.cloth-config.disabled_tooltip'], '已禁用（未满足要求）');
  assert.equal(cae['caelus.fallFlying'], '鞘翅飞行');
  assert.deepEqual([...definition.requires].sort(), paths.map(p=>p.split('/')[2]).map(ns=>ns==='cloth-config2'?'cloth_config':ns).sort());
  const held = Object.values(report.namespaces).flatMap(row=>row.deferredKeys || []);
  assert.equal(held.length,34);
  assert.equal(report.namespaces.geckolib.deferred,31);
  for (const key of held) for(const delta of Object.values(definition.resources))assert.ok(!Object.hasOwn(delta,key),key);
  assert.deepEqual(report.apothFixedNames, ['Craig the Eternal','Honeyed Archer','Undead Knight','Withering Archer']);
  assert.equal(ap['Honeyed Archer'],'蜜糖射手');
  assert.equal(paths.reduce((n,file)=>n+Object.keys(definition.resources[file]).length,0),1797);
  const expected = {
    born_in_chaos_v1:[867,3,0],dimdoors:[501,4,0],dungeons_arise:[2,0,0],
    silentgear:[293,21,0],immersiveengineering:[61,60,1],enigmaticlegacy:[44,46,13],
    curios:[8,0,3],apotheosis:[3,0,0],attributeslib:[3,0,0],create:[1,0,0],patchouli:[2,0,0],
    placebo:[6,0,0],'cloth-config2':[1,0,0],caelus:[1,0,0],lostcities:[0,0,0],tacz:[0,0,0],geckolib:[0,0,0]
  };
  for (const [ns,[written, exemptions, fixes]] of Object.entries(expected)) {
    const row = report.namespaces[ns];
    assert.deepEqual([row.written + row.fixedUpstream, row.originalText, row.fixedUpstream], [written, exemptions, fixes], ns);
    assert.equal(row.englishKeys, row.sourceEmpty + row.originalText + row.inheritedChinese + written +
      row.commentKeys + row.upstreamLatin + row.upstreamFormat + row.deferred, ns);
    for(const field of ['upstreamLatin','upstreamFormat','deferred'])
      assert.equal(row[field],row[field+'Keys']?.length || 0, ns+' '+field);
    const addedFromData = ns === 'apotheosis' ? report.apothFixedNames.length : 0;
    assert.equal(Object.keys(definition.resources['kubejs/assets/' + ns + '/lang/zh_cn.json'] || {}).length, written + addedFromData, ns);
  }
  for (const [ns,expectedDupes] of Object.entries(upstreamDupes))
    assert.deepEqual(report.namespaces[ns].upstreamDuplicateKeys,expectedDupes,ns);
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
  console.log('Validated seventeen pinned namespaces, fourteen Chinese overlays and three IE manual pages, including build enabled and disabled.',
    {defaultEnabled: config.modules[moduleId] === true, enabled: enabled.files.size, disabled: disabled.files.size});
}

// Regressions for silent JSON overwrites, partial loss of formatting and reversed format arguments.
function negativeCases() {
  const single = (ns,key,en,zh) => overlay(ns,{en:{[key]:en},zh:{[key]:zh}},{});
  assert.throws(() => languages({names:[],sha256:'bad'},'apotheosis'),/pinned/);
  assert.throws(() => single('other','comment_id','Example','Example'),/untranslated/);
  assert.throws(() => single('apotheosis','comment_id','unknown','指南书'),/marker/);
  assert.throws(() => single('apotheosis','enchantment.level.extra','IV','IV'),/untranslated/);
  assert.throws(() => single('other','create.boiler.size_dots','....','...'),/untranslated/);
  assert.throws(() => single('create','create.generic.in_quotes','"%1$s"','“%2$s”'),/argument/);
  assert.throws(() => single('tacz','unrelated','§5text','内容'),/color/);
  assert.throws(() => single('tacz','unrelated','prompt','内\n容'),/layout/);
  assert.throws(() => single('tacz','message.tacz.convert_from_legacy.hint','%s','中文'),/argument/);
  assert.throws(() => single('create','advancement.create.speed_controller','%s','工程师必备！代替99%齿轮！'),/argument/);
  assert.throws(() => single('geckolib','entity.geckolib.bat','Bat','蝙蝠'),/deferred/);
  assert.throws(() => single('geckolib','unknown','Extra','Extra'),/untranslated/);
  assert.throws(() => validate('curios','%d %s %s','%3$s 增加 %1$s 个 %2$s 栏位'),/argument/);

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
