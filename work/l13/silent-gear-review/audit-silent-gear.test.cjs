'use strict';
// 反例必须变异真实输入（伪造 jar / 变异指令行），不得静默跳过缺失原件。
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const A = require('./audit-silent-gear.cjs');
const input = A.inputs();
const evidence = A.buildEvidence(input);

// 装备提示：材料（锭/块/粉/丝/皮/树苗/香蕉）不是装备，神化词缀转换不会认。
const EQUIPMENT = /_(?:sword|axe|pickaxe|shovel|hoe|helmet|chestplate|leggings|boots|bow|crossbow|trident|shield)$/;

function fakeJar(entries) {
  return { names: Object.keys(entries), read: n => Buffer.from(JSON.stringify(entries[n])) };
}
const injectEntry = target => {
  const [ns, p] = target.split(':');
  return 'data/silentgear/loot_tables/inject/' + ns + '/' + p + '.json';
};

test('重算证据，实际检查 Silent Gear、WDA 与 Forge 字节码', () => {
  assert.deepEqual(evidence, JSON.parse(fs.readFileSync(path.join(__dirname, 'silent-gear-review.json'), 'utf8')));
  assert.equal(evidence.inject.count, 8);
  assert.equal(evidence.randomGear.count, 32);
  assert.equal(evidence.mechanism.mappingCount, 8);
  assert.equal(evidence.forgeChain.firedAtLoad, true);
});

test('注入表只能是 silentgear 材料，不能带子表或外模组物品', () => {
  const legal = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'silentgear:crimson_iron_ingot' }] }] };
  const all8 = Object.fromEntries(A.INJECT_TARGETS.map(t => [injectEntry(t), legal]));
  assert.equal(A.injectFacts(fakeJar(all8)).count, 8);
  // 反例：其中一张注入表出现原版子表引用。
  assert.throws(() => A.injectFacts(fakeJar({ ...all8, [injectEntry(A.INJECT_TARGETS[0])]: { ...legal, pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', name: 'minecraft:chests/nether_bridge' }] }] } })),
    /must not reference subtables/);
  // 反例：其中一张注入表出现外模组物品。
  assert.throws(() => A.injectFacts(fakeJar({ ...all8, [injectEntry(A.INJECT_TARGETS[0])]: { ...legal, pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'minecraft:iron_ingot' }] }] } })),
    /Foreign item/);
});

test('随机装备表必须是 gift 类型且不含子表，仅命令消费', () => {
  const gift = { type: 'minecraft:gift', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'silentgear:sword' }] }] };
  // 反例：随机装备表误用 chest 类型。
  assert.throws(() => A.randomGearFacts(fakeJar({ 'data/silentgear/loot_tables/random_gear/sword.json': { ...gift, type: 'minecraft:chest' } })),
    /must be gift type/);
  // 反例：随机装备表引用子表。
  assert.throws(() => A.randomGearFacts(fakeJar({ 'data/silentgear/loot_tables/random_gear/sword.json': { ...gift, pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', name: 'minecraft:chests/nether_bridge' }] }] } })),
    /must not reference subtables/);
  // 正例。
  assert.equal(A.randomGearFacts(fakeJar({ 'data/silentgear/loot_tables/random_gear/sword.json': gift })).count, 1);
});

test('全局修改器顺序与 trait 门控来自原件，反例打乱顺序', () => {
  const entries = ['silentgear:bonus_drops_trait', 'silentgear:magmatic_smelting'];
  const ok = {
    'data/forge/loot_modifiers/global_loot_modifiers.json': { replace: false, entries },
    'data/silentgear/loot_modifiers/magmatic_smelting.json': { type: 'silentgear:magmatic_smelting', conditions: [{ condition: 'silentgear:has_trait', trait: 'silentgear:magmatic' }] },
  };
  assert.deepEqual(A.modifierFacts(fakeJar(ok)).entries, entries);
  assert.throws(() => A.modifierFacts(fakeJar({ ...ok, 'data/forge/loot_modifiers/global_loot_modifiers.json': { replace: false, entries: [...entries].reverse() } })),
    /modifier order|AssertionError/);
  assert.throws(() => A.modifierFacts(fakeJar({ ...ok, 'data/silentgear/loot_modifiers/magmatic_smelting.json': { type: 'silentgear:magmatic_smelting', conditions: [] } })),
    /has_trait/);
});

test('注入按原版表名键控、加载时无条件合并为子表引用池', () => {
  // 反例：onLootTableLoad 缺 Tables.get。
  assert.throws(() => A.checkLoadBody(['1: LootTableLoadEvent.getName', '2: Optional.ifPresent']), /Tables.get/);
  // 反例：出现配置门引用。
  assert.throws(() => A.checkNoConfigGate(['1: Config.isLoaded', '2: LootTableLoadEvent.getName']), /config gate/);
  // 反例：合并不是 LootTableReference，而是直接内联物品。
  assert.throws(() => A.checkMergeBody(['1: String silentgear_injected', '2: LootTable.addPool']), /LootTableReference/);
  // 正例。
  A.checkMergeBody(['1: String silentgear_injected', '2: LootTableReference.m_79776_', '3: LootTable.addPool']);
});

test('WDA 箱位不直接引用 8 张注入表，只经战利品子表间接引用', () => {
  assert.deepEqual(evidence.wda.chestRefs.directHits, {});
  assert.ok(evidence.wda.chestRefs.chests > 0 && evidence.wda.chestRefs.withTable > 0);
  assert.deepEqual(Object.keys(evidence.wda.subtableRefs).sort(),
    ['minecraft:chests/bastion_other', 'minecraft:chests/bastion_treasure', 'minecraft:chests/nether_bridge']);
  assert.equal(evidence.wda.subtableRefs['minecraft:chests/nether_bridge'].length, 14);
  assert.equal(evidence.wda.subtableRefs['minecraft:chests/bastion_other'].length, 2);
  assert.equal(evidence.wda.subtableRefs['minecraft:chests/bastion_treasure'].length, 1);
});

test('子表引用命中瘟疫收容所药水箱，且该结构在目录全等级开放', () => {
  const hits = evidence.wda.subtableRefs['minecraft:chests/nether_bridge'] || [];
  assert.ok(hits.includes('chests/plague_asylum/plague_asylum_potions.json'));
  const plague = evidence.catalog.entries.find(e => e.id === 'plague_asylum');
  assert.deepEqual(plague.tiers, [1, 2, 3, 4, 5]);
  assert.equal(plague.target, 'dungeons_arise:plague_asylum');
});

test('注入产物全是材料而非装备，神化词缀转换不会认领', () => {
  const items = Object.values(evidence.inject.rows).flatMap(r => r.items);
  assert.ok(items.length > 0);
  for (const item of items) assert.ok(!EQUIPMENT.test(item), 'injected item looks like equipment: ' + item);
  // 神化转换只作用于装备类别；材料锭/粉/丝/皮不在其列（交叉引用 loot-injection-review 的 LootCategory）。
  assert.ok(items.every(item => item.startsWith('silentgear:')));
});
