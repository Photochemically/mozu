'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {assemble}=require('../../integration/build.cjs');
const defaults=require('../../integration/config.json');
const {inputs}=require('../loot-budget/stages.cjs');
const {shipScenario}=require('../external-loot-review/sources.cjs');
const {audit,recipes,progression,integration}=require('./audit.cjs');
const {cityRows,cityProfile,supply,scan}=require('./supply.cjs');
const result=require('./results.json');
const end='minecraft:chests/end_city_treasure',dust='enigmaticlegacy:astral_dust';
const fiber='kubejs:expedition_astral_fiber',steel='kubejs:expedition_steelwoven_fiber';
const near=(x,y)=>assert(Math.abs(x-y)<1e-8,x+' != '+y);
function off(...names) {
  const config=structuredClone(defaults);
  for(const id of names)config.modules[id]=false;
  return assemble(config);
}
function change(a,rel,edit) {
  const file=a.files.get('kubejs/data/'+rel+'.json');
  const data=JSON.parse(file.content);
  edit(data);
  file.content=JSON.stringify(data);
}
const root=cityRows(assemble());
const tables=shipScenario(inputs()[0],false);

test('End epic entry gives the weighted hit and expected units for 1 or 2 rolls',()=>{
  const {endCity}=result.sources;
  assert.equal(endCity.table,end);
  const p=85/407;
  near(endCity.atLeastOnce,(p+1-(1-p)**2)/2);
  near(endCity.expected,p*1.5*2.5);
});
test('each mutually exclusive city choice uses its own denominator, including rail plus outer floor',()=>{
  assert.equal(root.rows.length,37);
  assert.equal(root.wrappers,35);
  assert.equal(root.kinds.vanilla,33);
  for(const [floor,part,total] of [[0,'',62],[3,'',62],[4,'',70],[100,'',70],[101,'',62],
    [-3,'',70],[-2,'rail_dungeon1',82],[-100,'rail_dungeon2',90],[-101,'rail_dungeon2',82]]) {
    const out=cityProfile(root,tables,floor,part);
    assert.equal(out.total,total);
    near(out.selection,1/total);
    near(out.atLeastOnce,result.sources.endCity.atLeastOnce/total);
    near(out.expected,result.sources.endCity.expected/total);
  }
  assert(!('wholeCityRate' in result.sources.city));
});
test('switching off city supplies removes wrappers but not Lost Cities vanilla table selection',()=>{
  const a=off('city_supplies'),hook=cityRows(a);
  assert.equal(hook.wrappers,0);
  assert(!a.files.has('kubejs/data/lostcities/lostcities/conditions/chestloot.json'));
  const disabled=supply(a);
  assert.equal(disabled.city.wrapped,false);
  assert.deepEqual(disabled.city.profiles,result.sources.city.profiles);
});
test('missing, wrong or duplicated references in the generated wrapper are detected',()=>{
  for(const edit of [r=>r.pools.shift(),r=>r.pools.push(r.pools[0]),r=>r.pools[0].entries[0].name='minecraft:chests/simple_dungeon']) {
    const a=assemble();
    change(a,'expedition/loot_tables/city_wrappers/minecraft/chests/end_city_treasure',edit);
    assert.throws(()=>cityRows(a),/Wrong wrapper/);
  }
  assert.throws(()=>cityProfile({...root,rows:root.rows.filter(r=>r.target!==end)},tables,0,''),/single row/);
});
test('repeat or indirect injections cannot masquerade as a single child roll',()=>{
  const id=root.rows.find(r=>r.target===end).wrapper;
  const copy=new Map(tables),table=structuredClone(copy.get(id));
  table.pools.push(table.pools[0]);copy.set(id,table);
  assert.throws(()=>cityProfile(root,copy,0,''));
  copy.delete(end);
  assert.throws(()=>cityProfile(root,copy,0,''),/Missing table/);
});
test('130 WDA chest roots stay distinct from possible non-chest pathways',()=>{
  assert.equal(result.sources.wda.roots,130);
  assert.deepEqual(result.sources.wda.chestHits,{});
  const copy=new Map(tables),id='dungeons_arise:chests/test';
  copy.set(id,{pools:[{rolls:1,entries:[{type:'loot_table',name:end}]}]});
  const hits=scan(copy,[id]);
  near(hits[id][dust].atLeastOnce,result.sources.endCity.atLeastOnce);
  assert.deepEqual(hits[id][dust].paths,[id+' > '+end+' > enigmaticlegacy']);
  for(const name of [dust,'enigmaticlegacy:astral_block',fiber,steel]) {
    copy.set(id,{pools:[{rolls:1,entries:[{type:'item',name}]}]});
    assert.equal(scan(copy,[id])[id][name].atLeastOnce,1);
  }
});
test('EL shulker conditional drop and reversible storage are separate from chest odds',()=>{
  const {drop,storage}=result.mods;
  assert.equal(drop.exactClass,'net.minecraft.world.entity.monster.Shulker');
  assert.equal(drop.curio,'enigmaticlegacy:cursed_ring');
  assert.equal(drop.setting,'CursedRingEnableSpecialDrops');
  assert(drop.recentlyHit && drop.source==='player');
  assert.equal(drop.conditionalAttempt,0.2);
  assert.equal(drop.count,1);
  assert.equal(storage.netDust,0);
  assert.equal(storage.dustPerBlock,9);
});
test('two independent recipes per step preserve duplicates, actual machine condition and yield',()=>{
  const rows=recipes(assemble());
  assert.deepEqual(rows.astral_fiber.ingredients,['dimdoors:stable_fabric',dust,'dimdoors:stable_fabric']);
  assert.deepEqual(rows.steelwoven_fiber.ingredients,[fiber,'#forge:plates/steel',fiber]);
  assert.deepEqual(rows.steelwoven_fiber.output,{item:steel,count:2});
  for(const [file,edit] of [['astral_fiber_weaving',x=>x.pattern=['SA']],
    ['steelwoven_fiber_weaving',x=>x.key.P={item:'immersiveengineering:ingot_steel'}],
    ['astral_fiber_mixing',x=>x.ingredients.pop()],['astral_fiber_mixing',x=>x.ingredients[0].count=2],
    ['steelwoven_fiber_mixing',x=>x.results[0].count++],
    ['astral_fiber_mixing',x=>delete x.heatRequirement]]) {
    const a=assemble();
    change(a,'expedition/recipes/'+file,edit);
    assert.throws(()=>recipes(a));
  }
});
test('build refuses broken dependencies, explicitly disabled dependents emit no routes',()=>{
  assert.throws(()=>off('astral_fiber'),/requires enabled module/);
  assert.throws(()=>off('steelwoven_fiber'),/requires enabled module/);
  assert.throws(()=>off('jei_information','steelwoven_fiber'),/wire_weaving requires enabled module steelwoven_fiber/);
  assert.throws(()=>off('jei_information','steelwoven_fiber','wire_weaving'),/milestone_choices requires enabled module steelwoven_fiber/);
  assert.throws(()=>off('jei_information','steelwoven_fiber','wire_weaving','milestone_choices'),/woven_shortcut requires enabled module steelwoven_fiber/);
  const legacyCuts=['jei_information','steelwoven_fiber','wire_weaving','milestone_choices','woven_shortcut'];
  assert.throws(()=>off(...legacyCuts),/arcane_tempering requires enabled module steelwoven_fiber/);
  const reduced=off(...legacyCuts,'arcane_tempering');
  assert(!reduced.files.has('kubejs/data/expedition/expedition_exchange/tempering.json'));
  assert(!reduced.recipes.weave_stable_plate && !reduced.recipes.weave_stable_wire);
  assert(!reduced.recipes.steelwoven_wire_weaving && !reduced.recipes.steelwoven_wire_mixing);
  const a=integration(reduced);
  assert(a.recipes.astral_fiber && a.progression && !a.recipes.steelwoven_fiber);
  const cuts=[...legacyCuts,'progression','astral_fiber','arcane_tempering'];
  assert.throws(()=>off(...cuts),/thread_press requires enabled module astral_fiber/);
  const withoutFiber=off(...cuts,'thread_press');
  assert(!withoutFiber.recipes.direct_astral_fiber && !withoutFiber.recipes.press_stable_fabric);
  const b=integration(withoutFiber);
  assert.deepEqual(b.recipes,{});
  assert.equal(b.progression,null);
  assert.deepEqual(b.jei,{});
  assert(result.integration.modules.astral_fiber.requires.includes('enigmaticlegacy'));
  assert.deepEqual(result.integration.modules.steelwoven_fiber.dependsOn,['astral_fiber']);
});
test('progression points to two exact stacks, five cumulative criteria and one advancement reward',()=>{
  const r=progression(assemble());
  assert.deepEqual(r.items,{[fiber]:2,'immersiveengineering:ingot_steel':2});
  assert.equal(Object.keys(r.criteria).length,5);
  assert.throws(()=>off('progression'),/milestone_choices requires enabled module progression/);
  assert.equal(progression(off('progression','milestone_choices')),null);
  for(const [file,edit] of [['advancements/progression',x=>x.rewards.loot.push(x.rewards.loot[0])],
    ['advancements/progression',x=>x.requirements=[Object.keys(x.criteria)]],
    ['advancements/progression',x=>x.criteria.ammo556.conditions.items[0].count.min--],
    ['loot_tables/rewards',x=>x.pools[1].entries[0].functions[0].count=1]]) {
    const a=assemble();
    change(a,'expedition/'+file+'/late_tech',edit);
    assert.throws(()=>progression(a));
  }
});
test('JEI entries come from the generated guarded script and can be disabled independently',()=>{
  assert(result.integration.jei[dust].some(l=>l.includes('末地城')));
  const a=off('jei_information');
  assert(!a.files.has('kubejs/client_scripts/expedition_jei.js'));
  assert.deepEqual(integration(a).recipes,result.integration.recipes);
  assert.deepEqual(integration(a).jei,{});
});
test('missing EL registration in the actual end table cannot silently pass',()=>{
  const copy=new Map(tables),row=structuredClone(copy.get(end));
  row.pools=row.pools.filter(p=>p.source!=='enigmaticlegacy');
  copy.set(end,row);
  assert.throws(()=>cityProfile(root,copy,0,''),/Unexpected city source/);
});
test('pinned inputs reproduce the full audit in memory',()=>{
  assert.deepEqual(audit(),result);
  assert.equal(result.schema,2);
});
