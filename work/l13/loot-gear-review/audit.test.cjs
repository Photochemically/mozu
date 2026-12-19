'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {encode}=require('../loot-budget/analyze.cjs');
const {parseFunctions,stateFor,valueState,evaluateGear,summarize,generate}=require('./audit.cjs');
const report=require('./results.json');
const [palace,towers,asylum]=report.structures;
const tables=report.structures.flatMap(s=>s.tables);
const rows=tables.flatMap(t=>t.gear);
const sword='minecraft:iron_sword';
const prices={value:()=>6,economic:()=>8.25};
const chance=p=>[{condition:'minecraft:random_chance',chance:p}];
const item=(name=sword,functions=[])=>({type:'minecraft:item',name,functions});
const table=(...entries)=>({pools:[{rolls:1,entries}]});
const ref=name=>({type:'minecraft:loot_table',name});
const gear=m=>evaluateGear(new Map(Object.entries(m)),'root',new Map(),prices).gear;

test('pinned EL and Forge instructions plus both tag scenarios reproduce the complete report',()=>{
  const actual=generate();
  assert.deepEqual(actual,report);
  assert.equal(encode(actual),fs.readFileSync(path.join(__dirname,'results.json'),'utf8').replaceAll('\r\n','\n'));
});

test('set_damage is remaining durability including 0, full wear loss is bounded by face',()=>{
  const loss=(damage,conditions)=>valueState({item:sword,...parseFunctions(item(sword,[
    {function:'set_damage',damage,conditions}]))},2,prices).linearLoss;
  assert.deepEqual(loss(0),[12,12]);
  assert.deepEqual(loss(1),[0,0]);
  assert.deepEqual(loss({min:.8,max:1}),[0,2.4]);
  assert.deepEqual(loss({min:.8,max:1},chance(.5)),[0,1.2]);
  for(const damage of [-.1,1.01,{min:1,max:.4}])
    assert.throws(()=>loss(damage));
  assert.throws(()=>parseFunctions(item(sword,[{function:'set_damage',add:true,damage:.5}])),/Unsupported/);
});

test('subtable shares, pool conditions and set_count are applied exactly once',()=>{
  const root=table(ref('child'),ref('child'),{type:'minecraft:empty',weight:2});
  root.pools[0].conditions=chance(.5);
  const child=table(item(sword,[{function:'minecraft:set_count',count:{min:1,max:3}}]));
  child.pools[0].rolls=3;
  assert.equal(gear({root,child})[0].expected,1.5);
});

test('the same item in two nested tables and different states stays disaggregated',()=>{
  const enchanted=item(sword,[{function:'enchant_with_levels',levels:8,treasure:true}]);
  const r=gear({root:table(ref('a'),ref('b')),a:table(item(),enchanted),b:table(item())});
  assert.deepEqual(r.map(x=>[x.directTable,x.expected,x.enchant?.levels]),[
    ['a',.25,undefined],['a',.25,[8,8]],['b',.5,undefined]]);
});

test('unresolved tables, cycles, invalid rolls, unknown entries and unsupported counts fail closed',()=>{
  for(const root of [table(ref('nope')),table(ref('root')),table(item(),{type:'minecraft:tag',name:'bad'}),
    table(item(sword,[{function:'set_count',add:true,count:2}])),
    {pools:[{entries:[item()],rolls:{type:'not_a_number'}}]}])
    assert.throws(()=>gear({root}),/Missing table|Cycle|Unsupported/);
});

test('EL flags cannot borrow a different pool, region, or weight',()=>{
  const e={type:'minecraft:item',name:sword,flags:['enchant','damage'],weight:10};
  const pool={source:'enigmaticlegacy',name:'epic'};
  const spec=(row=e,table='simple_dungeon',p=pool)=>stateFor(row,null,'minecraft:chests/'+table,0,p);
  assert.deepEqual(spec().remaining.fraction,[.8,1]);
  assert.throws(()=>spec(e,'nether_bridge'),/Unresolved/);
  assert.throws(()=>spec({...e,weight:1}),/Unresolved/);
  assert.throws(()=>spec(e,'simple_dungeon',{...pool,name:'other'}));
});

test('missing value of enchanted gear remains visible and withholds totals',()=>{
  const state={item:sword,...parseFunctions(item(sword,[{function:'enchant_randomly'}]))};
  const r=summarize([{gear:[valueState(state,1,{value:()=>undefined,economic:()=>undefined})]}]);
  assert.deepEqual(r.unpriced,[sword]);
  assert.equal(r.enchantApplications,1);
  assert.equal(r.face,null);
  assert.equal(r.economic,null);
  assert.equal(r.linearLoss,null);
});

test('root counts and reachable vanilla tables are stable',()=>{
  assert.deepEqual(report.structures.map(s=>s.tables.length),[8,6,6]);
  assert.deepEqual([...new Set(tables.flatMap(t=>t.vanilla))].sort(),
    ['desert_pyramid','nether_bridge','simple_dungeon','village/village_desert_house',
      'village/village_weaponsmith','woodland_mansion'].map(x=>'minecraft:chests/'+x));
  assert.deepEqual(report.structures.map(s=>s.summary.states),[106,97,54]);
  for(const s of report.structures)assert.deepEqual(s.summary.unpriced,[]);
});

test('conditional equipment branches do not consume or duplicate the entry itself',()=>{
  const cells=asylum.tables.find(t=>t.table.endsWith('_cells')).gear;
  const picks=cells.filter(r=>r.enchant?.chance<1);
  assert.deepEqual(picks.map(r=>[r.item,r.enchant.chance,r.enchant.appliedExpected,r.enchant.skippedExpected]),
    [[sword,.6,.1,.0666666667],['minecraft:bow',.4,.0666666667,.1]]);
  for(const r of picks)assert.equal(r.expected,.1666666667);
  assert(cells.some(r=>r.item===sword && r.directTable.endsWith('_cells') && r.enchant?.chance===1 &&
    r.enchant.levels[0]===8 && r.enchant.treasureAllowed));
});

test('both tag expansions preserve competing entries, even next to arrows',()=>{
  assert.deepEqual(report.structures.flatMap(s=>s.optionalOverrides.map(t=>t.table)),
    ['dungeons_arise:chests/plague_asylum/plague_asylum_cells']);
  assert(asylum.optionalSummary.expectedItems<asylum.summary.expectedItems);
  assert.equal(asylum.optionalSummary.conditionalSkips,asylum.summary.conditionalSkips);
  assert.deepEqual(palace.optionalSummary,palace.summary);
  assert.deepEqual(towers.optionalSummary,towers.summary);
});

test('gold gear has no modeled loss, iron and bow lose at most 20 percent before rounding',()=>{
  const injected=rows.filter(r=>r.source==='enigmaticlegacy');
  assert.equal(injected.length,64);
  assert.equal(new Set(injected.map(r=>r.item)).size,9);
  for(const r of injected) {
    const gold=r.item.startsWith('minecraft:golden_');
    assert.equal(r.region,gold?'nether':'overworld');
    assert.deepEqual(r.remaining.fraction,gold?[1,1]:[.8,1]);
    assert.deepEqual(r.enchant.levels,gold?[25,30]:[20,30]);
    assert(r.enchant.treasureAllowed);
    assert.equal(r.linearLoss[0],0);
    assert(Math.abs(r.linearLoss[1]-(gold?0:r.face*r.expected*.2))<1e-8);
  }
  assert(rows.filter(r=>r.remaining).every(r=>r.source==='enigmaticlegacy'));
});

test('large building prices cover netherite and keep wearing and dismantling alternatives separate',()=>{
  const fact=Object.fromEntries(palace.tables.flatMap(t=>t.gear).filter(r=>r.item.includes('netherite_'))
    .map(r=>[r.item.split('netherite_')[1],r.face]));
  assert.deepEqual(fact,{helmet:90,boots:80,chestplate:120,sword:60.25});
  const row=rows.find(r=>r.item===sword);
  assert.equal(row.face,6);
  assert.equal(row.economic,8.25);
  const s=summarize([{gear:[{...row,expected:1}]}]);
  assert.equal(s.economic,8.25);
  assert.equal(s.face,6);
});

test('horse armor has no durability adjustment, ammunition and books remain out of scope',()=>{
  const horse=rows.filter(x=>x.item.endsWith('_horse_armor'));
  assert.equal(horse.length,54);
  assert(horse.every(r=>!r.remaining && !r.linearLoss));
  assert(!rows.some(r=>/arrow|ammo|book/.test(r.item)));
});

test('top-level Apotheosis thresholds are isolated from per-entry gear',()=>{
  assert.deepEqual(report.apotheosis,{dimension:'dimdoors:dungeon_pockets',conversionPerEligibleStack:.35,
    equipmentRequest:.30,gemRequest:.20,pocketEquipmentCandidates:0,pocketGemCandidates:13});
  assert(!rows.some(r=>r.source==='apotheosis'));
});
