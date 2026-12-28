'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const config=require('./config.json');
const {sources}=require('./economy.cjs');
const {offers,prices,site,fees,metallurgy,exposure}=require('./circular.cjs');
const src=sources(),built=assemble(),stock=offers(src);
const ie='immersiveengineering:';
const ids=['reclaimed_orders','site_recovery','rift_metallurgy','ether_industry','otherworld_parts'];
const disable=keys=>assemble({...config,modules:{...config.modules,...Object.fromEntries(keys.map(k=>[k,false]))}});
test('no replacement of 0.6 resources, professions or material identities and no new registered items',()=>{
  for(const row of require('../../outputs/联动试用版-v0.6.0/文件清单.json').files){
    assert(built.files.has(row.path),row.path);
    if(row.path.startsWith('kubejs/data/')||row.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),require('./asset-history.cjs').expected(row),row.path);
  }
  const old=disable([...ids,"scrap_components","scrap_sheets","socket_workshop","thread_press","field_barter","wire_recovery","scrap_parts","woven_shortcut","industrial_returns","arcane_tempering","master_outfits","master_books","relic_workshop","armor_sets","gear_specialties","limbo_trial","relic_forging","master_materials","advanced_crafting","precision_finishing"]);
  assert.deepEqual(old.items,built.items);
  assert.equal(old.modules.length,39);
  for(const id of ids){
    const module=built.modules.find(m=>m.id===id),a=disable([id]);
    for(const f of a.files.values())assert(!f.modules.includes(id));
    for(const key of Object.keys(module.resources||{}))assert(!a.files.has(key));
    for(const key of Object.keys(module.materials||{}))assert(!a.materials[key]);
    for(const key of Object.keys(module.recipes||{}))assert(!a.recipes[key]);
  }
});
test('five new stock lines charge fees, require complete second slot, forbid own direct buyback',()=>{
  assert.deepEqual(fees(built),{full:20,floor:16});
  for(const field of ['input','result']){
    const a=assemble(),file=a.files.get('kubejs/data/expedition/expedition_exchange/refit.json');
    const data=JSON.parse(file.content);
    data.orders[0][field].count=1;
    file.content=JSON.stringify(data);
    assert.throws(()=>fees(a),{name:'AssertionError'});
  }
});
test('maximum native lots with one-unit discounted buybacks stay below one emerald including alloy byproduct',()=>{
  const rows=site(src,built,stock);
  assert.deepEqual(rows.map(r=>r.units).sort(),[4,6,8,8,8,8,8,8,8,8]);
  assert(rows.every(r=>r.state==='below'&&r.paid===9));
  assert.equal(rows.find(r=>r.item===ie+'wirecoil_steel').units,6);
});
test('a larger native lot, return count, extra output or probability cannot pass the old review',()=>{
  const offers=structuredClone(stock);
  offers.find(x=>x.key==='WIRE_COILS.COPPER').range[1]=5;
  assert.throws(()=>site(src,built,offers),/break-even/);
  for(const change of [r=>r.results[1].count++,r=>r.results.push({item:'minecraft:diamond'}),r=>r.results[1].chance=0.1]){
    const a=assemble();
    change(a.recipes.recover_wirecoil_steel);
    assert.throws(()=>site(src,a,stock),{name:'AssertionError'});
  }
});
test('dynamic return review handles input batches, break-even, missing and unknown metals',()=>{
  const book=prices(src,stock);
  const row={item:ie+'wirecoil_steel',required:2,returned:[[ie+'ingot_steel',1]]};
  assert.equal(exposure(book,row).state,'review');
  assert.equal(exposure(book,{...row,required:3}).state,'below');
  assert.equal(exposure(book,{...row,required:1}).state,'review');
  for(const returned of [[],[['other:ingot',1]],[...row.returned,['other:unknown',1]]])
    assert.equal(exposure(book,{...row,returned}).state,'unpriced');
  assert.equal(exposure(book,{...row,item:'create:brass_sheet'}).state,'unpriced');
});
test('rift, alloy, etherium, astral and gem dust alternatives retain locked inputs and toggles',()=>{
  metallurgy(src,built);
  for(const change of [r=>r.rift_electrum_arc.input.count--,r=>r.rift_rod_weaving.result.count++,
      r=>r.etherium_arc.results[0].count=2,r=>r.evil_ingot_arc.additives[0].count--,
      r=>r.evil_ingot_arc.conditions=[],r=>r.infused_enchanter_pearl.conditions.pop(),
      r=>r.infused_enchanter_pearl.heatRequirement='heated',r=>r.astral_azure_kit.key.C={item:'minecraft:iron_ingot'}]){
    const a=assemble();
    change(a.recipes);
    assert.throws(()=>metallurgy(src,a),{name:'AssertionError'});
  }
});
test('special ingredients are restricted to their own part, with no salvage or main material route',()=>{
  const {rift_tip:tip,etherium_finish:coat}=built.materials;
  assert.deepEqual(tip.stats,{tip:{enchantment_value:{add:3},harvest_speed:{add:0.75}}});
  assert.deepEqual(coat.stats,{coating:{magic_armor:{add:2},armor_toughness:{add:0.5},repair_efficiency:{mul1:-0.1}}});
  for(const [mat,item,tier] of [[tip,'dimdoors:rift_pearl',3],[coat,'enigmaticlegacy:etherium_ingot',4]]){
    assert.deepEqual(mat.crafting_items,{main:{item}});
    assert.equal(mat.availability.tier,tier);
    assert.equal(mat.availability.can_salvage,false);
  }
});
