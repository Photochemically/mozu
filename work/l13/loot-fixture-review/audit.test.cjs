'use strict';
// B4 展示架与机关本体回收审查回归：只读复算 + 反例边界 + 分类断言。
// 运行（仓库根目录）：node --test work/l13/loot-fixture-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, pinnedJar, files, pins, FIXTURE_BLOCKS, FIXTURE_ENTITIES, NON_BODY_BLOCKS,
  RELATED_CONVERTIBLE, blockDrop, reconcile,
} = require('./audit.cjs');

const {ingredients,unitCost,recipeInputs} = require('./evidence.cjs');
const mc = s=>'minecraft:'+s;
const fixture = id=>compute().fixtures[mc(id)];
const piece = name=>compute().byPiece.find(p=>p.template===name);
const pool = name=>compute().pools.find(p=>p.pool.endsWith('/'+name));
const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'audit drift; re-run with --write');
});

test('原件指纹：缺原件或指纹漂移显式失败', () => {
  assert.ok(fs.existsSync(files.wda), 'missing WDA fixture');
  assert.ok(fs.existsSync(files.client), 'missing client fixture');
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');
  assert.equal(wda.sha256, pins.wda);
  assert.equal(client.sha256, pins.client);
});

test('十类本体齐全：7 方块 + 3 实体；红石块单独列为可拆解对照', () => {
  assert.equal(FIXTURE_BLOCKS.size, 7);
  assert.equal(FIXTURE_ENTITIES.size, 3);
  assert(FIXTURE_BLOCKS.has('minecraft:hopper'));
  assert(FIXTURE_BLOCKS.has('minecraft:observer'));
  assert(FIXTURE_ENTITIES.has('minecraft:item_frame'));
  assert(FIXTURE_ENTITIES.has('minecraft:glow_item_frame'));
  assert(FIXTURE_ENTITIES.has('minecraft:armor_stand'));
  assert(RELATED_CONVERTIBLE.has('minecraft:redstone_block'));
  // 材料方块不属于“本体”审查范围（单独审核结算）。
  assert(!FIXTURE_BLOCKS.has('minecraft:iron_block'));
  assert(!FIXTURE_BLOCKS.has('minecraft:gold_block'));
});

test('方块掉落表：本体自掉落；活塞头/移动活塞无掉落表（非独立本体）', () => {
  const client = pinnedJar('client');
  for (const id of FIXTURE_BLOCKS) {
    const drop = blockDrop(client, id);
    assert(drop.hasTable, id + ' missing loot table');
    assert(drop.drops.includes(id), id + ' does not drop itself');
  }
  for (const id of NON_BODY_BLOCKS) {
    const drop = blockDrop(client, id);
    assert.equal(drop.hasTable, false, id + ' should have no loot table');
  }
});

test('pickaxe 是速度标签，活塞不要求正确工具，漏斗等四类要求', () => {
  for (const id of ['hopper','dispenser','dropper','observer','redstone_block']) {
    const f = fixture(id);
    assert(f.toolRequired && f.mineable==='pickaxe' && f.needsTier===null);
    assert(f.survivesExplosion && f.dropPath==='conditional-block-table');
  }
  for (const id of ['piston','sticky_piston']) {
    assert.equal(fixture(id).mineable,'pickaxe');
    assert.equal(fixture(id).toolRequired,false);
  }
  assert.equal(fixture('comparator').mineable,null);
  assert.equal(fixture('comparator').toolRequired,false);
});

test('拒绝把复杂条件或额外产出概括成单个本体掉落', () => {
  const id=mc('piston'), client=pinnedJar('client'), name='data/minecraft/loot_tables/blocks/piston.json';
  const table=JSON.parse(client.read(name));
  table.pools[0].rolls=2;
  assert.throws(()=>blockDrop({names:[name],read:()=>JSON.stringify(table)},id),assert.AssertionError);
});

test('十类配方成本与已有经济价分开，未知原料不填零', () => {
  for (const [k,n] of Object.entries({hopper:22,dispenser:11.5,dropper:4.75,piston:8.75,
    sticky_piston:10.75,comparator:12.5,observer:9.5,item_frame:3,glow_item_frame:null,armor_stand:1.625}))
    assert.equal(fixture(k).recipePoints,n,k);
  assert.equal(fixture('piston').economicPoints,6);
  assert.equal(fixture('sticky_piston').economicPoints,8);
  assert.equal(fixture('comparator').economicPoints,6);
  assert.equal(fixture('piston').ingredients['#minecraft:planks'],3);
  assert.equal(fixture('hopper').ingredients[mc('iron_ingot')],5);
  assert.equal(fixture('hopper').recipePoints*22,484);
  assert.equal(compute().doubleCount.liveDebit36,0);
});

test('递归允许两支使用同一输入，按产出数量折算，拒绝环、坏原料与非法产量', () => {
  const rec=(ids,count=1)=>({type:mc('crafting_shapeless'),ingredients:ids.map(item=>({item})),result:{count}});
  const graph=new Map([['a',rec(['b','c'])],['b',rec(['x','x'],2)],['c',rec(['x'])]]);
  assert.equal(unitCost('a',graph,{x:3}),6);
  assert.equal(unitCost('a',graph,{}),null);
  graph.set('c',rec(['a']));
  assert.throws(()=>unitCost('a',graph,{x:3}),/cyclic/);
  graph.set('c',rec(['x'],0));
  assert.throws(()=>unitCost('a',graph,{x:3}));
  assert.throws(()=>ingredients(rec([''])),/unsupported/);
});

test('精确输入与配方输出、名称子串和升级用途分开', () => {
  const piston=mc('piston');
  assert(!recipeInputs({result:{item:piston},ingredient:{item:mc('sticky_piston')}}).has(piston));
  assert(recipeInputs({ingredient:[{item:piston}]}).has(piston));
  assert.deepEqual(fixture('hopper').directInputsOf.map(r=>r.result),[mc('hopper_minecart')]);
  assert.deepEqual(fixture('piston').directInputsOf.map(r=>r.result),[mc('sticky_piston'),'silentgear:salvager']);
  assert.deepEqual(fixture('item_frame').otherRecipes,['create:crafting/appliances/item_frame']);
  const uses=fixture('comparator').directInputsOf;
  assert(uses.some(x=>x.result==='create:stockpile_switch'));
  assert.equal(uses.filter(x=>x.conditions[0]?.module==='spawner').length,2);
  for (const id of [...FIXTURE_BLOCKS,...FIXTURE_ENTITIES])
    assert(!compute().fixtures[id].directInputsOf.some(r=>Object.hasOwn(compute().rates,r.result)));
});

test('全库、目录和正权重可引用分别统计，空架不计展示槽', () => {
  const r=compute();
  assert.deepEqual(r.coverage,{allTemplates:819,candidateFolders:29,candidateTemplates:631,
    linkedTemplates:624,otherTemplates:188,actualGeneration:'unknown-offline'});
  const sum=(xs,k)=>Object.values(xs).reduce((n,x)=>n+x[k],0);
  assert.deepEqual(['total','linked'].map(k=>sum(r.counts.blocks,k)),[742,687]);
  assert.deepEqual(['total','linked'].map(k=>sum(r.counts.entities,k)),[189,181]);
  assert.equal(r.doubleCount.pistonHeadExcluded,63);
  const a=piece('aviary_part_4');
  assert(!a.candidate && !a.linked && !a.displayEntities);
  assert.equal(a.entities[mc('armor_stand')],8);
  assert(!piece('keep_kayra_main_0').linked);
});

test('展示标志和条件掉落路径分开，隐形不等于锁定', () => {
  for (const [id,f] of Object.entries(compute().entityFlags)) {
    assert.deepEqual([f.fixed,f.invulnerable,f.marker,f.disabledSlots],[0,0,0,0]);
    assert.match(compute().fixtures[id].dropPath,/^conditional-/);
  }
  assert.equal(compute().entityFlags[mc('item_frame')].invisible,77);
  assert.equal(fixture('armor_stand').dropPath,'conditional-player-break');
});

test('机械巢穴有一个起始候选，同池可以有多个接口，池名不含文件路径前缀', () => {
  const r=compute(), base='dungeons_arise:mechanical_nest/mechanical_nest_';
  assert.equal(r.nest.entry,base+'start_0');
  assert.equal(pool('mechanical_nest_start').positiveEntries,1);
  assert.equal(r.nest.connectors[base+'bridges'],3);
  assert.equal(r.nest.connectors[base+'decorations'],2);
  const dec=pool('mechanical_nest_decorations'), cross=pool('mechanical_nest_crossing');
  assert.deepEqual([dec.positiveEntries,dec.totalWeight,dec.bearing.length],[88,88,35]);
  assert.deepEqual([cross.positiveEntries,cross.totalWeight,cross.bearing.length],[12,45,8]);
  for(const n of [6,7,8,9])assert(cross.bearing.some(a=>a.template===base+'crossing_'+n));
});

test('起始件与交叉件不能按同一个配置复制', () => {
  const a=piece('mechanical_nest_start_0'),b=piece('mechanical_nest_crossing_9');
  assert.equal(a.blockRecipePoints,751.5);
  assert.equal(b.blockRecipePoints,862.5);
  assert.equal(b.blocks[mc('piston')],11);
  assert.equal(b.blocks[mc('observer')],39);
  assert.equal(b.entities[mc('item_frame')],7);
  assert.equal(piece('illager_windmill_part_0').blocks[mc('hopper')],18);
  assert.equal(piece('illager_windmill_part_1').blocks[mc('hopper')],4);
});

test('预装容器按种类和引用对齐，库存物品与本体分开', () => {
  const d=compute().doubleCount;
  assert.equal(d.allInventorySites,34);
  assert.deepEqual(d.inventory,{carriers:15,slots:65,units:86});
  assert.equal(d.preloadedContainers.length,25);
  const extra=d.preloadedContainers.filter(c=>!c.linked);
  assert.equal(extra.filter(c=>c.folder==='keep_kayra').length,8);
  assert.equal(extra.filter(c=>c.folder==='aviary').length,2);
  assert(d.preloadedContainers.some(c=>c.folder==='illager_windmill'&&c.type===mc('hopper')&&
    c.linked&&c.slots===1&&c.pos.join()==='22,1,9'));
});

test('173 个展示载体对应 190 槽，框中漏斗不算安装方块', () => {
  assert.deepEqual(compute().doubleCount.display,{carriers:173,slots:190});
  const c=require('../loot-budget/contents/results.json');
  const b=piece('mechanical_nest_bridge_8');
  const slots=c.pieces.find(x=>x.template.endsWith('/'+b.template)).slots;
  assert.equal(slots.filter(x=>x.slot==='frame' && c.catalog[x.code].id===mc('hopper')).length,1);
  assert(!b.blocks[mc('hopper')]);
});

test('同坐标不同框合法，实体索引重复、错位、少件或跨账重复须报错', () => {
  const id=mc('emerald'),pos=[1,2,3],carrier=mc('item_frame'),template='t',folder='f';
  const entity=index=>({folder,template,type:carrier,index,pos,linked:true,slots:[{slot:'frame',stack:{id,Count:1}}]});
  const prev={slots:[{folder,template,entity:carrier,index:0,pos,item:id,origin:'frame'}]};
  const s={index:1,carrier,pos,slot:'frame',code:0,count:1};
  const data={pieces:[{template:'f/t',slots:[s]}],catalog:[{id,source:'display'}]};
  const check=(entities=[entity(0),entity(1)])=>reconcile({blocks:[],entities},data,prev,[]);
  assert.equal(check().display.carriers,2);
  assert.throws(()=>check([entity(0),entity(0)]),/duplicate fixture body/);
  assert.throws(()=>check([entity(0)]),/without a carrier/);
  s.count=2;assert.throws(()=>check(),/slot mismatch/);
  s.count=1;s.pos=[0,0,0];assert.throws(()=>check(),/slot mismatch/);
  s.index=0;assert.throws(()=>check(),/duplicate accounting slot/);
});

test('100 个材料位置无重账，11 个相邻位置不能当成同一个方块', () => {
  const d=compute().doubleCount;
  assert.deepEqual([d.materialsChecked,d.overlappingSites,d.adjacent.length],[100,0,11]);
  assert.equal(d.adjacent.filter(a=>a.fixture===mc('hopper')).length,4);
});

test('可逆红石单列，蚀败之楼 184 个供电块各邻一盏不同的灯', () => {
  const {redstone:r}=compute();
  assert.deepEqual([r.redstonePerBlock,r.linkedUnitsOnce,r.pointsOnce],[9,2034,6102]);
  const t=r.lampPairs.find(x=>x.file.endsWith('infested_temple_inner_top_0'));
  assert(t.linked);
  assert.deepEqual([t.blocks,t.sources,t.lamps,t.pairs],[184,184,184,184]);
  assert.equal(piece('infested_temple_inner_top_0').redstoneUnits,1656);
  assert.equal(fixture('redstone_block').directInputsOf[0].result,mc('redstone'));
});
