'use strict';
// 反例必须变异真实输入（伪造 jar / 变异配置），不得静默跳过缺失原件。
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const A = require('./audit-enigmatic-loot.cjs');
const input = A.inputs();
const evidence = A.buildEvidence(input);

function fakeJar(entries) {
  return { names: Object.keys(entries), read: n => Buffer.from(JSON.stringify(entries[n])) };
}

test('重算证据，检查 Enigmatic Legacy、WDA、DimDoors 与 Forge 字节码', () => {
  assert.deepEqual(evidence, JSON.parse(fs.readFileSync(path.join(__dirname, 'enigmatic-loot-review.json'), 'utf8')));
  const distinct = new Set([].concat(...Object.values(evidence.dungeonLootInjection.targetTablesByGroup)));
  assert.equal(distinct.size, 25);
  assert.equal(evidence.globalLootModifier.hasOwnLootTables, false);
  assert.equal(evidence.specialLootModifierBehavior.earthHeartChanceDefault, 0.03);
});

test('全局修改器：仅 special_loot_modifier 追加，且 EL 不自带战利品表', () => {
  const ok = {
    'data/forge/loot_modifiers/global_loot_modifiers.json': { replace: false, entries: ['enigmaticlegacy:special_loot_modifier'] },
    'data/enigmaticlegacy/loot_modifiers/special_loot_modifier.json': { conditions: [], type: 'enigmaticlegacy:special_loot_modifier' },
  };
  assert.equal(A.glmFacts(fakeJar(ok)).hasOwnLootTables, false);
  // 反例：全局修改器替换模式（会覆盖其他模组注入）。
  assert.throws(() => A.glmFacts(fakeJar({
    'data/forge/loot_modifiers/global_loot_modifiers.json': { replace: true, entries: ['enigmaticlegacy:special_loot_modifier'] },
    'data/enigmaticlegacy/loot_modifiers/special_loot_modifier.json': { conditions: [], type: 'enigmaticlegacy:special_loot_modifier' },
  })), /replace/);
  // 反例：EL 自带战利品表（本版必须没有）。
  assert.throws(() => A.glmFacts(fakeJar({
    ...ok, 'data/enigmaticlegacy/loot_tables/foo.json': { pools: [] },
  })), /must not ship its own loot tables/);
});

test('命中 epic 池后抽 1~2 次，法石池有非正抽数', () => {
  const p = evidence.dungeonLootInjection.poolCatalog;
  for (const key of ['overworld', 'nether', 'end']) assert.deepEqual(p.epic[key].rolls, [1, 2]);
  for (const key of Object.keys(p.spellstones)) assert.ok(p.spellstones[key].rolls[0] < 0 && p.spellstones[key].rolls[1] === 1);
  // 需估值的候选物品存在于 overworld epic：unholy_grail 权重 1、magnet_ring 8、lore_inscriber 5、earth_heart 7。
  const names = p.epic.overworld.entries.map(e => e.item);
  assert.ok(names.includes('enigmaticlegacy:unholy_grail'));
  assert.ok(names.includes('enigmaticlegacy:magnet_ring'));
  assert.ok(names.includes('enigmaticlegacy:earth_heart'));
});

test('WDA 箱表无末地城、要塞图书馆和废弃传送门子表引用', () => {
  const refs = evidence.wda.crossReference.subtableRefs;
  assert.ok(!refs['minecraft:chests/end_city_treasure']);
  assert.ok(!refs['minecraft:chests/stronghold_library']);
  assert.ok(!refs['minecraft:chests/ruined_portal']);
});

test('WDA 传递引用：simple_dungeon 与 nether_bridge 命中多组箱表', () => {
  const refs = evidence.wda.crossReference.subtableRefs;
  assert.ok(refs['minecraft:chests/simple_dungeon'].includes('chests/thornborn_towers/thornborn_towers_top_treasure.json'));
  assert.ok(refs['minecraft:chests/nether_bridge'].includes('chests/plague_asylum/plague_asylum_potions.json'));
  assert.ok(refs['minecraft:chests/desert_pyramid'].includes('chests/bandit_towers/bandit_towers_treasure.json'));
  assert.ok(evidence.wda.crossReference.matchedTemplates['dungeons_arise:plague_asylum']);
  assert.ok(evidence.wda.crossReference.matchedTemplates['dungeons_arise:merchant_campsite']);
});

test('DimDoors 原生房间：cage_monolithless 走 shipwreck_treasure，lab_experimentation 走 end_city_treasure', () => {
  const hits = evidence.dimdoors.elTargetHits;
  assert.ok(hits['minecraft:chests/shipwreck_treasure'].some(f => f.includes('cage_monolithless')));
  assert.ok(hits['minecraft:chests/end_city_treasure'].some(f => f.includes('lab_experimentation')));
  assert.ok(hits['minecraft:chests/desert_pyramid'].some(f => f.includes('small_desert')));
  // DD 自有 dungeon_chest 不含 EL 目标子表，本审查不把它当作 EL 命中。
  assert.ok(evidence.dimdoors.ddOwn['dimdoors:dungeon_chest']);
});

test('实例配置解析：开关与概率按默认，缺失键报错', () => {
  const allKeys = ['B:CustomDungeonLootEnabled=true', 'D:CustomLootEarthHeartChance=0.03',
    ...Object.values(A.CONFIG_KEYS).map(k => 'B:' + k + '=true')];
  const cfg = A.parseConfig(allKeys.join('\n'));
  assert.equal(cfg.customDungeonLootEnabled, true);
  assert.equal(cfg.earthHeartChance, 0.03);
  assert.equal(cfg.itemEnabled.golem_heart, true);
  assert.equal(cfg.itemEnabled.unholy_grail, true);
  assert.equal(cfg.itemEnabled.ocean_stone, true);
  // 反例：缺一个物品键即报错，不得当作全部启用。
  const missing = allKeys.filter(l => !l.includes('UnholyGrailEnabled'));
  assert.throws(() => A.parseConfig(missing.join('\n')), /missing config UnholyGrailEnabled/);
});

test('字段映射抽查：原版物品与 EL 物品注册名', () => {
  assert.equal(A.VANILLA_ITEMS.f_42385_, 'minecraft:iron_pickaxe');
  assert.equal(A.VANILLA_ITEMS.f_42713_, 'minecraft:trident');
  assert.equal(A.VANILLA_ITEMS.f_41951_, 'minecraft:wither_rose');
  assert.equal(A.VANILLA_ITEMS.f_42100_, 'minecraft:enchanting_table');
  assert.equal(A.EL_ITEMS.GOLEM_HEART, 'enigmaticlegacy:golem_heart');
  assert.equal(A.EL_ITEMS.BLAZING_CORE, 'enigmaticlegacy:blazing_core');
  assert.equal(A.EL_ITEMS.EXTRADIMENSIONAL_EYE, 'enigmaticlegacy:extradimensional_eye');
});

const runtime = require('./runtime.cjs');
const {inspect} = require('../pumpkin-review/audit-pumpkin-review.cjs');
const handler = 'com.aizistral.enigmaticlegacy.handlers.EnigmaticEventHandler';
const code = inspect(input.files.enigmaticlegacy, [handler]).code(handler, 'onLootTablesLoaded');

test('18 个池的 63 个条目逐项对照原件，错物品、权重和文献上界均拒绝', () => {
  const items = {...A.VANILLA_ITEMS, ...A.EL_ITEMS};
  const verify = p => runtime.checkPools(code, p, items);
  assert.deepEqual(verify(A.poolCatalog()), {pools: 18, slots: 63});
  const p = A.poolCatalog();
  p.epic.end.entries.find(e => e.item === 'minecraft:cake').item = 'minecraft:sugar';
  assert.throws(() => verify(p), /f_42502_/);
  const q = A.poolCatalog();
  q.epic.overworld.entries.find(e => e.item.endsWith(':unholy_grail')).weight++;
  assert.throws(() => verify(q), /weight/);
  const r = A.poolCatalog();
  r.literature.overworld.rolls[1] = 1;
  assert.throws(() => verify(r), /rolls/);
  assert.equal(evidence.verification.annotatedItemKeys, 29);
  assert.equal(evidence.specialLootModifierBehavior.markers.vanillaChestPrefix, true);
});

test('沙漠神殿被前置分支覆盖，堡垒宝箱不走 epic，移除跳转时审查失败', () => {
  const {branchChecks: b, forge} = evidence.verification;
  assert.equal(b.shadowedPyramid, 'minecraft:chests/desert_pyramid');
  assert.equal(b.scrollInsteadOfEpic, 'minecraft:chests/bastion_treasure');
  assert.equal(b.skipEarthHeart.length, 3);
  assert.equal(forge.childCallsRawLoot, true);
  const d = A.dungeonLists(input.files.enigmaticlegacy, input.files.forge);
  for (const pc of [1165, 1478]) {
    assert.throws(() => runtime.branches(code.filter(l => !l.trimStart().startsWith(pc + ':')),
      d.tableFields, d.groups), new RegExp('at ' + pc));
  }
});

test('修补的六张箱表只有三处位置可能接入 EL，保留 1/38 的前置抽选', () => {
  const w = evidence.wda.crossReference;
  assert.equal(w.templates, 819);
  assert.equal(w.distinctWdaTables, 57);
  assert.equal(Object.keys(w.subtableRefs).length, 11);
  assert.equal(Object.keys(w.matchedTemplates).length, 14);
  assert.equal(w.repairs.reduce((n, r) => n + r.slots, 0), 9);
  assert.deepEqual(w.repairs.filter(r => r.targets.length).map(r => r.slots), [1, 2]);
  for (const [root, sample] of Object.entries(w.samples)) {
    assert.equal(sample.hit, 1);
    assert.equal(sample.total, root.includes('bandit_towers') ? 38 : 1);
  }
  const id = 'minecraft:chests/desert_pyramid';
  const item = {type: 'minecraft:loot_table', name: id};
  for (const extra of [{rolls: 2}, {conditions: [{}]}, {entries: [{...item, quality: 1}]}]) {
    assert.throws(() => A.singleChildChance({pools: [{rolls: 1, entries: [item], ...extra}]}, id));
  }
});

test('分清 DD 自带房、普通候选、金门及未解析旧表，记录首次容器检查路径', () => {
  const d = evidence.dimdoors;
  assert.equal(d.schematics, 125);
  assert.equal(d.elSlots, 11);
  assert.equal(new Set(Object.values(d.elTargetHits).flat()).size, 6);
  assert.equal(d.placements['dimdoors:dungeon_chest'].length, 24);
  assert.deepEqual(d.unresolved, ['dimdoors:dimdoors_dungeon']);
  assert.equal(d.placements[d.unresolved[0]].length, 2);
  assert.deepEqual(evidence.wda.catalog.nativeTargets, ['dimdoors:dungeon/cage_monolithless','dimdoors:dungeon/chain_t']);
  const rooms = d.generators;
  assert.deepEqual(rooms['dungeon/cage_monolithless'], {setupLoot: true, refs: ['minecraft:chests/shipwreck_treasure']});
  assert.deepEqual(rooms['dungeon/chain_t'].refs, []);
  assert.deepEqual(rooms['dungeon/upwards_t_treasure'].refs, ['dimdoors:dungeon_chest']);
  assert.equal(rooms['lab/lab_experimentation'].refs.filter(t => t === 'minecraft:chests/end_city_treasure').length, 6);
  assert.equal(evidence.verification.dimdoors.unpacksWithNullPlayer, true);
});

test('拒绝注释伪命中、重复开关、布尔值后缀和损坏的概率', () => {
  const rest = Object.values(A.CONFIG_KEYS).map(k => 'B:' + k + '=true').join('\r\n');
  const key = 'B:CustomDungeonLootEnabled=true';
  for (const variant of ['# ' + key, key + '\n' + key, key + 'suffix'])
    assert.throws(() => A.parseConfig(variant + '\nD:CustomLootEarthHeartChance=0.03\n' + rest));
  assert.throws(() => A.parseConfig(key + '\nD:CustomLootEarthHeartChance=0.03.5\n' + rest));
});
