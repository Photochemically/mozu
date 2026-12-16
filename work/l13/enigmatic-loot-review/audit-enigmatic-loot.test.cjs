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

test('epic 池恒 1~2 抽，spellstones/literature 负下限极稀成抽', () => {
  const p = evidence.dungeonLootInjection.poolCatalog;
  for (const key of ['overworld', 'nether', 'end']) assert.deepEqual(p.epic[key].rolls, [1, 2]);
  for (const key of Object.keys(p.spellstones)) assert.ok(p.spellstones[key].rolls[0] < 0 && p.spellstones[key].rolls[1] === 1);
  // 越级风险物品存在于 overworld epic：unholy_grail 权重 1、magnet_ring 8、lore_inscriber 5、earth_heart 7。
  const names = p.epic.overworld.entries.map(e => e.item);
  assert.ok(names.includes('enigmaticlegacy:unholy_grail'));
  assert.ok(names.includes('enigmaticlegacy:magnet_ring'));
  assert.ok(names.includes('enigmaticlegacy:earth_heart'));
});

test('末地 epic 的末地级物品不会出现在 WDA 引用里（end_city_treasure 无 WDA 子表引用）', () => {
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
