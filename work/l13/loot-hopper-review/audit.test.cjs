'use strict';
// 反例测试：验证 audit.cjs 的追踪逻辑与关键结论。
// 覆盖：缺原件/指纹漂移明确失败、钻石槽位与朝向、输出链终点、
// 铁块四漏斗朝向与不连接、无新增高价值漏项、方向向量的正确性（含 down=下）。
const { test } = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');

const audit = require('./audit.cjs');
const snapshot = require('./results.json');
const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const { archive, readNbt } = require('../audit-lib.cjs');
const { createHash } = require('node:crypto');
const r = audit.main();
const [wm,bl] = r.diamondTraces;
const original=audit.pinnedJar('wda');
const windmill=()=>audit.blockMap(readNbt(original.read([...audit.FOCUS_TEMPLATES][0])));

// —— 原件完整性：缺原件、指纹漂移必须失败 ——
test('missing WDA fixture fails', () => {
  const saved = audit.FILES.wda;
  try {
    audit.FILES.wda = path.join(__dirname, '__no_such_jar__.jar');
    assert.throws(() => audit.pinnedJar('wda'), /Missing wda fixture/);
  } finally {
    audit.FILES.wda = saved;
  }
});

test('WDA fingerprint drift fails', () => {
  // Exercise the real pin check on a valid archive. Never create or remove a file in the checkout.
  const saved=audit.PINS.wda;
  try {
    audit.PINS.wda='0'.repeat(64);
    assert.throws(()=>audit.pinnedJar('wda'),/wda fixture drift/);
  } finally {
    audit.PINS.wda=saved;
  }
});

// —— 方向向量正确性（反例：down 必须指向更低 y，不能指向上方） ——
test('FACING_VEC down points to lower y', () => {
  assert.deepEqual(audit.FACING_VEC.down, [0, -1, 0]);
  assert.deepEqual(audit.FACING_VEC.up, [0, 1, 0]);
  assert.deepEqual(audit.FACING_VEC.north, [0, 0, -1]);
  assert.deepEqual(audit.FACING_VEC.east, [1, 0, 0]);
});

// —— 追踪逻辑单元反例 ——
function mkMap(entries) {
  const map = new Map();
  for (const [pos, name, properties] of entries) {
    map.set(pos.join(','), { name, properties: properties || {}, nbt: {} });
  }
  return map;
}

test('trace: hopper facing east into chest is a box path without proof of a signed first fill', () => {
  const map = mkMap([
    [[0, 0, 0], 'minecraft:hopper', { facing: 'east' }],
    [[1, 0, 0], 'minecraft:chest', { facing: 'north' }],
  ]);
  const t = audit.traceHopperChain(map, [0, 0, 0]);
  assert.equal(t.terminalKind, 'chest');
  assert.equal(t.hasBoxOnPushPath, true);
});

test('trace: hopper facing down into air is a dead-end (does not climb up)', () => {
  // 反例：facing=down 必须向 y-1 找输出，不能向 y+1 找（那会是“向上”）。
  const map = mkMap([
    [[0, 1, 0], 'minecraft:hopper', { facing: 'down' }],
    [[0, 0, 0], 'minecraft:air', {}],
    [[0, 2, 0], 'minecraft:chest', {}], // 上方箱，但 hopper 朝下，不应命中它
  ]);
  const t = audit.traceHopperChain(map, [0, 1, 0]);
  assert.equal(t.hasBoxOnPushPath, false);
  assert.equal(t.terminalKind, 'dead-end');
});

test('trace: hopper loop is detected, not infinite', () => {
  const map = mkMap([
    [[0, 0, 0], 'minecraft:hopper', { facing: 'east' }],
    [[1, 0, 0], 'minecraft:hopper', { facing: 'west' }],
  ]);
  const t = audit.traceHopperChain(map, [0, 0, 0]);
  assert.equal(t.terminalKind, 'loop');
});

test('missing, void and jigsaw neighbors leave the endpoint unknown',()=>{
  for (const name of [null,'minecraft:jigsaw','minecraft:structure_void']) {
    const map=mkMap([[[0,1,0],'minecraft:hopper',{facing:'down'}]]);
    if(name)map.set('0,0,0',{name});
    assert.equal(audit.traceHopperChain(map,[0,1,0]).terminalKind,'unknown');
  }
});

test('an extraction path can exist against a hopper facing, even if the source is disabled',()=>{
  const m=mkMap([
    [[0,1,0],'minecraft:hopper',{facing:'east',enabled:'false'}],
    [[0,0,0],'minecraft:hopper',{facing:'east',enabled:'true'}],
    [[1,0,0],'minecraft:barrel']
  ]);
  const {connected,edges}=audit.paths(audit.routes(m),[0,1,0]);
  assert(connected.has('1,0,0'));
  assert.equal(edges.find(e=>e.kind==='pull-from-above').from.join(),'0,1,0');
  assert.equal(audit.traceHopperChain(m,[0,1,0]).hasBoxOnPushPath,false);
});

test('valid push paths longer than 64 are not truncated',()=>{
  const m=mkMap(Array.from({length:68},(_,x)=>[[x,0,0],'minecraft:hopper',{facing:'east'}]));
  m.set('68,0,0',{name:'minecraft:barrel',properties:{}});
  assert.equal(audit.traceHopperChain(m,[0,0,0]).terminalKind,'barrel');
});

test('all templates vs candidate directories vs linked jigsaw entries',()=>{
  assert.deepEqual(r,snapshot);
  assert.equal(r.candidates,29);
  assert.deepEqual(r.coverage,{totalTemplates:819,candidateTemplates:631,linkedTemplates:624,allPreloaded:34,unlinkedPreloaded:19});
  assert.equal(r.preloadedContainerCount,15);
  assert.equal(r.preloadedContainers.filter(c=>c.type==='minecraft:dispenser').length,8);
  assert.equal(r.preloadedContainers.filter(c=>c.type==='minecraft:dropper').length,4);
  assert.equal(r.preloadedContainers.filter(c=>c.type==='minecraft:hopper').length,3);
  assert(r.preloadedContainers.every(c=>c.linked.length&&!c.lootTable));
  assert.equal(r.highValuePreloadedItems.length,2);
  assert.deepEqual(r.newHighValueLeaks,[]);
  assert.deepEqual(r.referenceOnly,{diamond36:360,scale:36,loose:[0,1,3,6,9]});
});

test('diamond identity includes the template, holder, slot and quantity',()=>{
  const entries=r.preloadedContainers.filter(c=>c.items.some(i=>i.id==='minecraft:diamond'));
  const known=require('../loot-static-sources-review/results.json').rewards.filter(x=>x.kind==='blockContainer');
  assert.equal(entries.length,2);
  assert.deepEqual(audit.compareRewards(entries,known).added,[]);
  for(const patch of [{count:2},{slot:4}]) {
    const extra={...entries[0],items:[{...entries[0].items[0],...patch}]};
    assert.equal(audit.compareRewards([extra],known).added.length,1);
  }
  const holder={...entries[0],type:'minecraft:dropper'};
  assert.equal(audit.compareRewards([holder],known).added.length,1);
});

test('unpriced, custom and potion items remain under review even when the item id is ordinary',()=>{
  const stacks=r.preloadedContainers.flatMap(c=>c.items);
  const potions=stacks.filter(i=>i.id==='minecraft:splash_potion');
  assert.equal(potions.length,26);
  assert.equal(new Set(r.preloadedContainers.filter(c=>c.items.some(i=>i.id==='minecraft:splash_potion')).map(c=>c.template)).size,5);
  assert.equal(potions.filter(s=>s.effects).length,10);
  assert.equal(potions.filter(s=>s.potion==='minecraft:strong_harming').length,9);
  assert.equal(potions.filter(s=>s.effects?.length===3).length,9);
  assert.equal(potions.filter(s=>!s.potion&&s.effects?.length===1).length,1);
  assert.equal(r.manualReviewCounts['minecraft:arrow'],28);
  assert.equal(r.manualReviewCounts['minecraft:splash_potion'],26);
  assert.throws(()=>audit.itemStack({id:'minecraft:diamond',Count:2}),/slot/);
});

test('windmill slot and locked position, two hopper pushes, dispenser and possible return',()=>{
  assert.deepEqual([wm.pos,wm.count,wm.slot,wm.enabled,wm.facing],[[22,1,9],1,1,false,'east']);
  assert.equal(wm.nodes[0].above,'minecraft:redstone_block');
  assert.equal(wm.terminalKind,'dispenser');
  assert.equal(wm.hasBoxOnPushPath,false);
  assert.deepEqual(wm.outputChain.map(p=>p.pos),[[22,1,9],[23,1,9],[24,1,9]]);
  assert.equal(wm.outputChain.at(-1).facing,'up');
  assert.deepEqual(wm.transfers.map(e=>e.kind),['push','push','possible-item-entity','push']);
  assert.equal(wm.nodes.at(-1).facing,'down');
  assert.deepEqual(wm.transfers.at(-1).to,[24,1,9]);
  const c=wm.comparators[0];
  assert.deepEqual([c.input,c.inputSlots,c.output,c.storedSignal],[wm.pos,[1],[22,1,7],1]);
  assert.equal(r.piston.type,'minecraft:sticky_piston');
  assert.equal(r.piston.extended,false);
  assert.equal(r.piston.currentBlock,'minecraft:redstone_block');
  assert.equal(r.piston.nextBlock,'minecraft:air');
  assert.deepEqual(r.piston.next,[23,2,9]);
  assert.equal(r.piston.belowNext,'minecraft:hopper');
});

test('blimp comparator reads the empty feeder, not the diamond hopper',()=>{
  assert.deepEqual([bl.pos,bl.count,bl.slot,bl.enabled,bl.facing],[[18,13,19],1,0,true,'down']);
  assert.equal(bl.terminalKind,'dead-end');
  assert.equal(bl.outputChain[1].type,'smooth_quartz');
  assert.equal(bl.hasBoxOnPushPath,false);
  const c=bl.comparators[0];
  assert.deepEqual([c.input,c.inputSlots,c.output,c.outputType,c.storedSignal],[[17,13,19],[],[15,13,19],'minecraft:redstone_wire',0]);
  assert.deepEqual(bl.transfers,[{kind:'push',from:c.input,to:bl.pos}]);
});

test('iron cluster topology uses the four hopper coordinates, not just the solid center',()=>{
  const c=r.ironBlockCluster;
  assert.equal(c.hoppers.length,4);
  assert(c.hoppers.every(h=>h.above==='minecraft:polished_diorite'&&!h.outgoingOrIncoming.length));
  assert(c.allFaceInward && !c.diamondConnectedToIronHoppers);
  const map=windmill();
  map.get('24,10,17').properties.facing='north';
  assert(!audit.cluster(map,wm.pos).allFaceInward);
  // Synthetic source feeds a cluster member without pointing directly at the iron block.
  map.set('24,11,17',{name:'minecraft:chest',properties:{},nbt:{}});
  assert(audit.cluster(map,[24,11,17]).diamondConnectedToIronHoppers);
});

test('dropper insertion and possible dispenser item pickup are distinct paths',()=>{
  const m=mkMap([[[0,0,0],'minecraft:dropper',{facing:'up'}],[[0,1,0],'minecraft:hopper',{facing:'down'}]]);
  assert.equal(audit.routes(m)[0].kind,'dropper-insert');
  m.get('0,0,0').name='minecraft:dispenser';
  assert.equal(audit.routes(m)[0].kind,'possible-item-entity');
});

test('pinned Forge 47.4.10 comparator input, update direction, pull, transfer and inventory drop hooks',()=>{
  const file=process.env.MOZU_FORGE_SRG_JAR||path.resolve(__dirname,
    '../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const forge=archive(file);
  const pins={
    'ComparatorBlock':'2b09131cbf54dbace0348b7ec8c4e5e0c5ffb0b943c5057e2327cd62dbc7f1ad',
    'DiodeBlock':'fb66a3554faf88c4d1298f6c1783fee0ae71f9da82352f24ab4ce36adc7722c8',
    'HopperBlock':'c63657a4884ca2c0ebf4a44230a11b911ea04286f0fcb61709105ca7fe5385a8',
    'entity.HopperBlockEntity':'3414b56c6ec0564deae7d421cabb4a816087458c1233f8e90d810d64dd1c5341',
    'DispenserBlock':'98e475cb633ce3b3198ff0085bbbf8877aeae2149426f3958b17dd6823656bab'
  };
  const classes=Object.keys(pins).map(c=>{
    const name='net.minecraft.world.level.block.'+c;
    assert.equal(createHash('sha256').update(forge.read(name.replaceAll('.','/')+'.class')).digest('hex'),pins[c],name);
    return name;
  });
  const [comparator,diode,block,hopper,dispenser]=classes;
  const api=inspect(file,classes);
  const code=(c,k)=>api.code(c,k).join('\n');
  assert.match(code(comparator,'m_7312_'),/f_54117_.*BlockPos.m_121945_.*BlockState.m_60674_/s);
  assert.match(code(diode,'m_52580_'),/f_54117_.*Direction.m_122424_.*BlockPos.m_121945_/s);
  assert.match(code(hopper,'m_155578_'),/HopperBlock.f_54022_.*ejectItems.*m_59404_/s);
  assert.match(code(hopper,'m_155592_'),/HopperBlock.f_54021_.*BlockPos.m_121945_.*m_59390_/s);
  assert.match(code(hopper,'m_155552_'),/extractHook.*m_155596_.*Direction.DOWN/s);
  assert.match(code(hopper,'m_155596_'),/Hopper.m_6358_.*dconst_1.*dadd.*m_59347_/s);
  for(const b of [block,dispenser])assert.match(code(b,'m_6810_'),/Level.m_7702_.*Containers.m_19002_/s);
});
