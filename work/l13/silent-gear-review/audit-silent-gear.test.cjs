'use strict';
// 反例必须变异真实输入（伪造 jar / 变异指令行），不得静默跳过缺失原件。
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const A = require('./audit-silent-gear.cjs');
const input = A.inputs();
const evidence = A.buildEvidence(input);

const graph = require('./source-paths.cjs');
const {checkFactoryGate} = require('./runtime.cjs');

function fakeJar(entries) {
  return { names: Object.keys(entries), read: n => Buffer.from(JSON.stringify(entries[n])) };
}
const injectEntry = target => {
  const [ns, p] = target.split(':');
  return 'data/silentgear/loot_tables/inject/' + ns + '/' + p + '.json';
};

test('重算证据，检查 Silent Gear 和 Forge 字节码、WDA 与原版资源', () => {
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

test('随机装备表必须是 gift 类型且不含子表，命令单独调用生成器', () => {
  const gift = { type: 'minecraft:gift', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'silentgear:sword' }] }] };
  // 反例：随机装备表误用 chest 类型。
  assert.throws(() => A.randomGearFacts(fakeJar({ 'data/silentgear/loot_tables/random_gear/sword.json': { ...gift, type: 'minecraft:chest' } })),
    /must be gift type/);
  // 反例：随机装备表引用子表。
  assert.throws(() => A.randomGearFacts(fakeJar({ 'data/silentgear/loot_tables/random_gear/sword.json': { ...gift, pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', name: 'minecraft:chests/nether_bridge' }] }] } })),
    /must not reference subtables/);
  assert.equal(evidence.runtime.commandUsesGenerator,true);
  assert.equal(evidence.runtime.selectTierUsesGenerator,true);
  assert.deepEqual(evidence.randomGear.weights,[3,5,2]);
  assert.equal(evidence.runtime.commandPermission,2);
  // 正例。
  assert.equal(A.randomGearFacts(fakeJar({ 'data/silentgear/loot_tables/random_gear/sword.json': gift })).count, 1);
});

test('全局修改器顺序与 trait 门控来自原件，反例打乱顺序', () => {
  const entries = ['silentgear:bonus_drops_trait', 'silentgear:magmatic_smelting'];
  const ok = {
    'data/silentgear/loot_modifiers/bonus_drops_trait.json':{type:entries[0],conditions:[]},
    'data/forge/loot_modifiers/global_loot_modifiers.json': { replace: false, entries },
    'data/silentgear/loot_modifiers/magmatic_smelting.json': { type: 'silentgear:magmatic_smelting', conditions: [{ condition: 'silentgear:has_trait', trait: 'silentgear:magmatic' }] },
  };
  assert.deepEqual(A.modifierFacts(fakeJar(ok)).entries, entries);
  assert.throws(() => A.modifierFacts(fakeJar({ ...ok, 'data/forge/loot_modifiers/global_loot_modifiers.json': { replace: false, entries: [...entries].reverse() } })),
    /modifier order|AssertionError/);
  assert.throws(() => A.modifierFacts(fakeJar({ ...ok, 'data/silentgear/loot_modifiers/magmatic_smelting.json': { type: 'silentgear:magmatic_smelting', conditions: [] } })),
    /has_trait/);
});

test('注入器按原版表名键控，事件送达后按命中表合并', () => {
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

test('比较原件注入物的精确清单，不用注册名猜测神化类别', () => {
  const items = Object.values(evidence.inject.rows).flatMap(r => r.items);
  const expected=['blaze_gold_ingot','blaze_gold_nugget','crimson_iron_ingot','crimson_steel_dust',
    'crimson_steel_ingot','fine_silk','golden_nether_banana','leather_scrap','nether_banana','netherwood_sapling'];
  assert.deepEqual([...new Set(items)].sort(),expected.map(x=>'silentgear:'+x));
});

test('物品名、注释与标签不构成子表边，递归引用能到达内置表',()=>{
  const id='minecraft:chests/nether_bridge';
  const rows={
    a:{pools:[{entries:[{type:'minecraft:item',name:id},{type:'minecraft:tag',name:id}]}],note:id},
    b:{pools:[{entries:[{type:'minecraft:group',children:[{type:'minecraft:loot_table',name:'test:child'}]}]}]},
    'test:child':{pools:[{entries:[{type:'minecraft:loot_table',name:'chests/nether_bridge'}]}]},
    [id]:{pools:[]}
  };
  const lookup=k=>rows[k];
  assert.deepEqual([...graph.reachable('a',lookup,[id])],[]);
  assert.deepEqual([...graph.reachable('b',lookup,[id])],[id]);
  delete rows[id];
  assert.throws(()=>graph.reachable('b',lookup,[id]),/Unresolved/);
  rows[id]=rows.b;
  assert.throws(()=>graph.reachable('b',lookup,[id]),/Cycle/);
});

test('表未解析和坏 NBT 分开处理，禁用跳过模板',()=>{
  const wda=fakeJar({'data/dungeons_arise/structures/test/file.nbt':{}});
  const decode=()=>({palette:[{Name:'minecraft:barrel'}],blocks:[{state:0,pos:[2,1,5],nbt:{LootTable:'other:box'}}]});
  assert.throws(()=>graph.containers(wda,{},[],{},()=>{throw Error('broken nbt');}),/broken nbt/);
  const r=graph.containers(wda,{available:()=>false},[],{},decode);
  assert.equal(r.unresolved['other:box']['test/file.nbt'].slots,1);
  assert.deepEqual(r.viaTable,{});
  assert.throws(()=>graph.containers(wda,{},[],{},()=>({blocks:[],palettes:[]})),/palette/);
});

test('真实模板交叉对账和不可判定来源',()=>{
  const {chestRefs:c,plague:p}=evidence.wda;
  assert.equal(evidence.wda.tableCount,131);
  assert.equal(c.templates,819);
  assert.equal(c.withTable,1050);
  assert.equal(Object.keys(c.unresolved).length,12);
  const missing=Object.values(c.unresolved).flatMap(Object.values);
  assert.equal(missing.reduce((sum,r)=>sum+r.slots,0),27);
  assert.equal(missing.filter(r=>r.referencedByPools.length).reduce((sum,r)=>sum+r.slots,0),18);
  assert.deepEqual(c.catalogGaps,{'dungeons_arise:bandit_towers':5,'dungeons_arise:illager_fort':2,'dungeons_arise:mushroom_house':2});
  for(const row of missing)assert.equal(new Set(row.localPositions.map(String)).size,row.slots);
  assert.equal(evidence.catalog.enabled,false);
  assert.equal(evidence.catalog.wdaCount,29);
  assert.deepEqual(evidence.catalog.affected,['plague_asylum']);
  assert.deepEqual(p.potions.map(x=>[x.slots,x.roomWeight]),[[3,1],[3,1]]);
  assert.equal(p.roomPoolWeight,7);
  assert.equal(p.normalDirectItems.includes('minecraft:netherite_ingot'),false);
  assert(p.normalDirectItems.includes('minecraft:diamond_chestplate'));
});

test('下界要塞金属池要包括空项和省略的默认权重',()=>{
  const pool=evidence.wda.plague.metalPool;
  assert.deepEqual([pool.total,pool.empty,pool.steel],[106,20,1]);
  assert(Math.abs(pool.atLeastOneIfInjected-(1/106+(1-(105/106)**2))/2)<1e-12);
  const raw=JSON.parse(input.jars.silentgear.read('data/silentgear/loot_tables/inject/minecraft/chests/nether_bridge.json'));
  raw.pools[0].entries[0].quality=1;
  assert.throws(()=>graph.metalPool(raw.pools[0]));
});

test('实体表独立检查玩家击杀、抢夺概率和数量',()=>{
  const row=k=>evidence.inject.rows['minecraft:entities/'+k];
  for(const k of ['cave_spider','spider','zombie_villager'])
    assert.equal(row(k).conditions[0].condition,'minecraft:killed_by_player');
  for(const [name,chance,multiplier] of [['spider',0.02,0.005],['cave_spider',0.04,0.01]])
    assert.deepEqual(row(name).conditions[1],{condition:'minecraft:random_chance_with_looting',chance,looting_multiplier:multiplier});
  assert.equal(row('zombie_villager').conditions.length,1);
  assert.deepEqual(row('zombie_villager').functions[0].count,{min:1,max:5,type:'minecraft:uniform'});
});

test('Forge 事件调用存在仍需证明资源标记分支',()=>{
  assert(evidence.forgeChain.requiresBuiltinResource);
  assert(evidence.forgeChain.canCancelEvent);
  assert.throws(()=>checkFactoryGate(['Resource.m_247137_','Method loadLootTable:'],
    ['100: invokestatic ForgeEventFactory.loadLootTable']),/ifnull/);
});
