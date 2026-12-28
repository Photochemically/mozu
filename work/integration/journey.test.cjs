'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs'), config=require('./config.json');
const {sources,batch,contract,assemblyBill}=require('./economy.cjs');
const {shop,scan}=require('./flow.cjs');
const src=sources(),built=assemble(),stock=shop(src,built);
const ie='immersiveengineering:', c='create:', v='minecraft:';
const original=id=>src.read('data/'+id.replace(':','/recipes/')+'.json');
const off=(...names)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(names.map(k=>[k,false]))}});
test('0.8 data and reviewed icons match, disabling the four additions preserves earlier gameplay',()=>{
  const old=off('arcane_tempering','master_outfits','relic_workshop','master_books','armor_sets','gear_specialties','limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing','industrial_returns','field_barter','wire_recovery','scrap_parts','woven_shortcut');
  assert.equal(old.modules.length,48);
  assert.deepEqual(old.items,built.items);
  const files=require('../../outputs/联动试用版-v0.8.0/文件清单.json').files;
  for(const file of files)if(file.path.startsWith('kubejs/data/')||file.path.endsWith('.png'))
    for(const x of [old,built])
      assert.equal(createHash('sha256').update(x.files.get(file.path).content).digest('hex'),require('./asset-history.cjs').expected(file),file.path);
  assert(!old.files.has('kubejs/data/expedition/expedition_exchange/barter.json'));
  assert.equal(shop(src,old).demand.length,10);
  assert.equal(Object.keys(built.recipes).length-Object.keys(old.recipes).length,16);
});
test('the ten JEI quotes follow live order definitions and disappear with the buyer',()=>{
  const demand=contract(built,'demand').demand;
  const quotes=x=>[...x.jeiInfo.values()].flatMap(v=>v.lines.filter(l=>l.startsWith('职业房 · ')));
  assert.equal(quotes(built).length,10);
  for(const {job,level,goods,support,emeralds} of demand){
    const [line]=built.jeiInfo.get(goods.item).lines.filter(l=>l.startsWith('职业房 · '));
    const name={engineer:'结构工程师',machinist:'机械师',electrician:'电工',outfitter:'皮肤商',gunsmith:'军火商'}[job];
    assert(line.includes(level+'级'+name));
    assert.deepEqual(line.match(/\d+/g).map(Number),[level,support.count,goods.count,emeralds]);
  }
  const reduced=off('workshop_demand');
  assert.deepEqual(quotes(reduced),[]);
  assert(reduced.jeiInfo.has('create:whisk'));
  assert.deepEqual(quotes(assemble()),quotes(built));
});
test('common first sale costs both drops and has finite shared stock, including any recipe shortcut',()=>{
  const sale=contract(built,'barter');
  assert.deepEqual(sale,{schema:1,support:{item:v+'bone',count:8},goods:{item:v+'rotten_flesh',count:24},uses:3,xp:4,emeralds:1});
  assert(sale.xp*sale.uses>=10);
  for(const ids of [['bone'],['rotten_flesh'],['rotten_flesh','bone']]){
    const mock={input:{item:stock.seeds[0]},results:ids.map(id=>({item:v+id}))};
    const run=()=>scan(src,{...built,recipes:{...built.recipes,mock}},stock);
    if(ids.length===2)assert.throws(run,/potential closed sale: all1/);
    else assert.deepEqual(run().pairs,[]);
  }
});
test('wire shortcut preserves metal, tooling, energy, quantity and both sources of copper',()=>{
  for(const metal of ['copper','aluminum','steel','electrum']){
    const copper=metal==='copper';
    const prefix=copper?'copper_ingot':'ingot_'+metal;
    const raw=original(ie+'crafting/'+prefix+'_to_nugget_'+metal);
    const wire=original(ie+'metalpress/wire_'+metal);
    const shortcut=built.recipes['press_wire_'+metal];
    assert.deepEqual(batch(raw),{components:[copper?v+'copper_ingot':ie+'ingot_'+metal],result:{item:ie+'nugget_'+metal,count:9}});
    assert.deepEqual(wire.input,{tag:'forge:ingots/'+metal});
    assert.deepEqual(wire.result,{base_ingredient:{tag:'forge:wires/'+metal},count:2});
    assert.deepEqual(src.tags['forge:wires/'+metal],[ie+'wire_'+metal]);
    for(const recipe of [wire,shortcut])
      assert.deepEqual([recipe.type,recipe.mold,recipe.energy],[ie+'metal_press',ie+'mold_wire',2400]);
    assert.deepEqual(batch(shortcut),{components:Array(9).fill(copper?'#forge:nuggets/copper':raw.result.item),
      result:{item:ie+'wire_'+metal,count:2}});
  }
  assert.deepEqual(batch(original(c+'crafting/materials/copper_nugget')),
    {components:['#forge:ingots/copper'],result:{item:c+'copper_nugget',count:9}});
  for(const id of [ie+'nugget_copper',c+'copper_nugget'])assert(src.tags['forge:nuggets/copper'].includes(id));
});
test('same components blueprint, two metal units plus one copper, identical output',()=>{
  for(const metal of ['iron','steel']){
    const native=original(ie+'blueprint/component_'+metal),shortcut=built.recipes['bill_component_'+metal];
    for(const recipe of [native,shortcut])assert.deepEqual([recipe.type,recipe.category],[ie+'blueprint','components']);
    assert.deepEqual(batch(native).components,['#forge:plates/'+metal,'#forge:plates/'+metal,'#forge:ingots/copper']);
    assert.deepEqual(batch(shortcut),{components:[...Array(18).fill(metal==='iron'?v+'iron_nugget':ie+'nugget_steel'),
      '#forge:ingots/copper'],result:native.result});
  }
});
test('direct weaving folds two stages without losing astral dust, time or half a coil',()=>{
  const begin=built.recipes.astral_fiber_weaving,first=batch(begin);
  for(const [name,key,times] of [['plate','steelwoven_fiber_weaving',1],['wire','steelwoven_wire_weaving',2]]){
    const finish=built.recipes[key],last=batch(finish);
    const inputs=Array(times).fill(last.components).flat();
    assert.equal(inputs.filter(i=>i===first.result.item).length,first.result.count);
    const r=built.recipes['weave_stable_'+name],direct=batch(r);
    assert.equal(r.type,'dimdoors:shaped_tesselating');
    assert.deepEqual(direct.components.sort(),[...first.components,...inputs.filter(i=>i!==first.result.item)].sort());
    assert.deepEqual(direct.result,{item:last.result.item,count:times*(last.result.count||1)});
    assert.equal(r.weavingtime,begin.weavingtime+times*finish.weavingtime);
  }
});
test('assembly counts every pass, charges fluid separately and rejects unknown steps',()=>{
  const seq=original(c+'sequenced_assembly/precision_mechanism');
  assert.deepEqual(assemblyBill(seq),[{tag:'forge:plates/gold'},...Array(5).fill([
    {item:c+'cogwheel'},{item:c+'large_cogwheel'},{tag:'forge:nuggets/iron'}]).flat()]);
  assert.deepEqual(seq.results.find(r=>r.item===v+'clock'),{item:v+'clock'});
  assert.equal(seq.results.reduce((n,r)=>n+(r.chance??1),0),150);
  assert.deepEqual(assemblyBill(original(c+'sequenced_assembly/sturdy_sheet')),
    [{tag:'forge:dusts/obsidian'},{item:'@fluid/minecraft:lava',amount:500}]);
  assert.throws(()=>assemblyBill({...seq,loops:0}),/unreadable/);
  assert.throws(()=>assemblyBill({...seq,sequence:[{type:'mock:free'}]}),/new step/);
});
test('charging both sizes of cogwheel removes phantom clock salvage, supplying both brings it back',()=>{
  const inputs=stock.orders.map(o=>o.input.item);
  const run=(...extras)=>scan(src,built,stock,[...inputs,...extras],false,true);
  assert.deepEqual(run().pairs,['outfitter2']);
  assert.deepEqual(run(c+'cogwheel',c+'large_cogwheel').pairs,['electrician2','outfitter2','gunsmith4']);
});
