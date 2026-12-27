'use strict';
// Offline checks against the pinned originals. Limit the reader to the simple
// item forms used here. Neither a general Forge tag resolver nor a world loader.
const path = require('node:path');
const assert = require('node:assert/strict');
const {archive} = require('../l13/audit-lib.cjs');
const pins = require('../mod-audit/manifest.json');
const {assemble} = require('./build.cjs');
const forge = 'forge-1.20.1-47.4.10-universal.jar';
const directory = '../l13/gradle-cache/caches/forge_gradle/maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10';
const origins = ['create-', 'ImmersiveEngineering-', 'silent-gear-', 'born_in_chaos_', 'Apotheosis-', 'dimdoors-', 'EnigmaticLegacy-'];
const tagPaths = [
  ...'iron copper gold zinc silver nickel steel electrum constantan brass crimson_iron azure_silver crimson_steel azure_electrum'.split(' ').map(m=>'ingots/'+m),
  'plates/copper','plates/gold','plates/iron','plates/steel','wires/steel','rods/blaze','ender_pearls','wires/electrum','treated_wood_slab','dusts/redstone','fiber_hemp'
].map(t=>'forge:'+t).concat('apotheosis:deepslate');
function originals(mods=process.env.MOZU_MODS_DIR, universal=process.env.MOZU_FORGE_JAR||path.resolve(__dirname,directory,forge)) {
  assert(mods,'Set MOZU_MODS_DIR to the directory containing the pinned mods');
  const tags = {}, data = new Map(), files = [];
  const wanted = new Map(tagPaths.map(t=>['data/'+t.replace(':','/tags/items/')+'.json',t]));
  function scan(file,hash) {
    const jar = archive(file);
    assert.equal(jar.sha256,hash.toLowerCase(),path.basename(file)+' hash mismatch');
    files.push(path.basename(file));
    for(const key of jar.names) {
      if(wanted.has(key)) {
        const tag=wanted.get(key),doc=JSON.parse(jar.read(key));
        assert(!doc.replace&&doc.values.every(v=>typeof v==='string'&&!v.startsWith('#')),tag+' needs review');
        (tags[tag]??=[]).push(...doc.values);
      } else if(/^data\/[^/]+\/(recipes|silentgear_materials)\/.*\.json$/.test(key)) {
        const text=jar.read(key).toString('utf8');
        assert(!data.has(key),'ambiguous native resource '+key);
        data.set(key, text);
      }
    }
  }
  scan(universal,'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');
  for(const prefix of origins) {
    const pin=pins.find(p=>p.file.startsWith(prefix));
    scan(path.join(mods,pin.file),pin.sha256);
  }
  for(const key of tagPaths) {
    assert(tags[key]?.length,'empty tag '+key);
    tags[key]=[...new Set(tags[key])].sort();
  }
  function read(key) {
    assert(data.has(key),'missing '+key);
    return JSON.parse(data.get(key));
  }
  return {files,tags,read,data};
}
function parts(r) {
  if(r.pattern)return [...r.pattern.join('')].filter(c=>c!==' ').map(c=>r.key[c]);
  if(r.ingredients)return r.ingredients;
  if(r.input0)return [r.input0,r.input1];
  return [r.input,...(r.additives||[])];
}
function units(x) {
  const n=x.count??1;
  assert(Number.isSafeInteger(n)&&n>0&&n<=64,'invalid quantity');
  const a=x.base_ingredient??x;
  assert(a.item?!a.tag:!!a.tag,'invalid ingredient');
  return Array(n).fill(a.item??'#'+a.tag);
}
function cost(recipe) {return parts(recipe).flatMap(units).sort();}
function yields(recipe) {return (recipe.results??[recipe.result]).flatMap(units).sort();}
const mod=id=>[{type:'forge:mod_loaded',modid:id}];
function audit(src=originals(),built=assemble()) {
  const {read,tags}=src, r=built.recipes;
  const native=(domain,name)=>read('data/'+domain+'/recipes/'+name+'.json');
  const ie=name=>native('immersiveengineering',name), create=name=>native('create',name);
  const sg=name=>native('silentgear',name);
  const material=name=>read('data/silentgear/silentgear_materials/'+name+'.json');
  const inputs={}, matched=new Set();
  function expanded(values) {
    return values.map(v=>{
      if(!v.startsWith('#'))return v;
      const items=tags[v.slice(1)];
      assert(items?.length===1,'expected one physical output for '+v);
      return items[0];
    }).sort();
  }
  function check(id,original,type,conditions) {
    const recipe=r[id];
    assert.equal(recipe.type,type,id);
    assert.deepEqual(recipe.conditions,conditions,id+' gate');
    assert.deepEqual(cost(recipe),cost(original),id+' cost');
    assert.deepEqual(yields(recipe),expanded(yields(original)),id+' yield');
    const allowed=['type','conditions'];
    if(type.startsWith('create:')){
      allowed.push('ingredients','results');
      assert(recipe.ingredients.length<=9);
      if(type==='create:mixing'){
        assert.equal(recipe.heatRequirement,'heated');
        allowed.push('heatRequirement');
      }
      for(const i of recipe.ingredients)assert.deepEqual(Object.keys(i),[i.item?'item':'tag']);
    }else if(type==='immersiveengineering:arc_furnace'){
      allowed.push('input','additives','time','energy','results');
      const ref=ie('arcfurnace/alloy_bronze');
      assert.equal(recipe.time,ref.time);
      assert.equal(recipe.energy,ref.energy);
      // Equal additives must be a single sized stack, not two claims against one slot.
      assert.equal(recipe.input.count,4);
      assert(recipe.input.base_ingredient.tag);
      for(const stack of [recipe.input,recipe.additives[0]]){
        assert.deepEqual(Object.keys(stack).sort(),['base_ingredient','count']);
        assert.deepEqual(Object.keys(stack.base_ingredient),['tag']);
      }
      assert.equal(recipe.additives.length,2);
      assert.equal(recipe.additives[0].count,2);
      assert(recipe.additives[0].base_ingredient.tag);
      assert.equal(units(recipe.additives[1]).length,1);
    }else{
      allowed.push('pattern','key','weavingtime','result');
      assert.equal(recipe.weavingtime,300);
      assert.deepEqual(recipe.pattern,['AW']);
      assert.deepEqual(recipe.key.A,{item:'kubejs:expedition_astral_fiber'});
    }
    assert.deepEqual(Object.keys(recipe).sort(),allowed.filter(k=>k!=='conditions'||conditions).sort(),id);
    assert.deepEqual(recipe.results??[recipe.result],[{item:yields(recipe)[0],...(yields(recipe).length>1?{count:yields(recipe).length}:{})}],id);
    for(const key of cost(recipe))if(key.startsWith('#'))assert(tags[key.slice(1)]?.length,key);
    const signature=JSON.stringify([type,cost(recipe)]);
    assert(!matched.has(signature),'duplicate process '+id);
    matched.add(signature);
    inputs[id]={inputs:cost(recipe),outputs:yields(recipe)};
  }
  for(const metal of ['iron','copper','gold','steel']){
    const plates=tags['forge:plates/'+metal];
    const press=ie('metalpress/plate_'+metal);
    const roller=create('pressing/'+(metal==='steel'?'compat/immersiveengineering/plate_steel':metal+'_ingot'));
    assert.deepEqual(plates,metal==='steel'?['immersiveengineering:plate_steel']:
      ['create:'+(metal==='gold'?'golden':metal)+'_sheet','immersiveengineering:plate_'+metal]);
    assert.deepEqual(expanded(cost(roller)),expanded(cost(press)));
    assert.deepEqual(yields(press),['#forge:plates/'+metal]);
    assert.deepEqual(yields(roller),[plates[0]]);
  }
  for(const metal of ['brass','electrum','constantan']){
    const ref=ie('alloysmelter/'+metal),arc=ie('arcfurnace/alloy_'+metal);
    assert.deepEqual(cost(arc),cost(ref));
    assert.deepEqual(yields(arc),yields(ref));
    if(metal==='brass'){
      const brass=create('mixing/brass_ingot');
      assert.deepEqual(cost(brass),cost(ref));
      assert.deepEqual(yields(brass),expanded(yields(ref)));
    }else check(metal+'_mixing',ref,'create:mixing',mod('immersiveengineering'));
  }
  for(const name of ['brass','electrum','steel','crimson_steel','azure_electrum']){
    const m=material(name);
    assert.deepEqual(m.crafting_items.main,{tag:'forge:ingots/'+name});
    assert(m.stats.main&&m.stats.rod);
  }
  for(const name of ['crimson_steel','azure_electrum']){
    const hand=sg(name+'_ingot');
    assert.equal(hand.type,'minecraft:crafting_shaped');
    check(name+'_mixing',hand,'create:mixing',mod('silentgear'));
    check(name+'_arc',hand,'immersiveengineering:arc_furnace',mod('silentgear'));
    const arc=r[name+'_arc'];
    assert.equal(arc.input.base_ingredient.tag,hand.key['#'].tag);
    assert.deepEqual(arc.additives[0].base_ingredient,hand.key['/']);
  }
  const slate=native('apotheosis','gem_fused_slate');
  check('fused_slate_compacting',slate,'create:compacting',slate.conditions);
  assert.deepEqual(slate.conditions,[{type:'apotheosis:module',module:'adventure'}]);
  assert(tags['apotheosis:deepslate'].includes('minecraft:cobbled_deepslate'));
  check('dark_plate_compacting',native('born_in_chaos_v1','armor_plate_from_dark_metal_k'),'create:compacting',mod('born_in_chaos_v1'));
  const wireRecipe={ingredients:[{item:'kubejs:expedition_astral_fiber'},{tag:'forge:wires/steel'}],result:{item:'kubejs:expedition_steelwoven_fiber'}};
  check('steelwoven_wire_weaving',wireRecipe,'dimdoors:shaped_tesselating');
  check('steelwoven_wire_mixing',wireRecipe,'create:mixing',mod('immersiveengineering'));
  const stable=native('dimdoors','tesselating/stable_fabric');
  assert.deepEqual(cost(stable),Array(4).fill('dimdoors:world_thread'));
  assert.deepEqual(yields(stable),['dimdoors:stable_fabric']);
  for(const mode of ['weaving','mixing']){
    const strand=r['astral_fiber_'+mode];
    assert.deepEqual(cost(strand),['dimdoors:stable_fabric','dimdoors:stable_fabric','enigmaticlegacy:astral_dust']);
    assert.deepEqual(yields(strand),Array(2).fill('kubejs:expedition_astral_fiber'));
  }
  const cut=create('cutting/compat/immersiveengineering/wire_steel'),draw=ie('metalpress/wire_steel');
  assert.deepEqual(cost(cut),['#forge:plates/steel']);
  assert.deepEqual(cost(draw),['#forge:ingots/steel']);
  assert.deepEqual(yields(cut),expanded(yields(draw)));
  assert.deepEqual(yields(cut),Array(2).fill('immersiveengineering:wire_steel'));
  assert.deepEqual(cost(ie('crafting/plate_steel_hammering')),['#forge:ingots/steel','immersiveengineering:hammer']);
  assert.deepEqual(yields(ie('crafting/plate_steel_hammering')),['immersiveengineering:plate_steel']);
  assert.deepEqual(cost(ie('crafting/wire_steel')),['#forge:plates/steel','immersiveengineering:wirecutter']);
  assert.deepEqual(yields(ie('crafting/wire_steel')),['immersiveengineering:wire_steel']);
  for(const mode of ['mixing','weaving']){
    const batch=r['steelwoven_fiber_'+mode],single=r['steelwoven_wire_'+mode];
    assert.deepEqual(cost(batch),['#forge:plates/steel',...Array(2).fill('kubejs:expedition_astral_fiber')]);
    assert.deepEqual(yields(batch),[...yields(single),...yields(single)]);
  }
  assert.deepEqual(tags['forge:wires/steel'],['immersiveengineering:wire_steel']);
  assert.equal(r.steelwoven_fiber_weaving.weavingtime,2*r.steelwoven_wire_weaving.weavingtime);
  const plate='born_in_chaos_v1:armor_plate_from_dark_metal';
  const fabric=ie('crafting/hemp_fabric').result.item;
  assert.deepEqual(cost(ie('crafting/hemp_fabric')),[...Array(8).fill('#forge:fiber_hemp'),'#forge:rods/wooden']);
  for(let i=2;i<=5;i++){
    const upgrade=native('born_in_chaos_v1','armor_plate_from_dark_metal_k_'+i);
    assert.equal(upgrade.type,'minecraft:smithing_transform');
    assert.equal(upgrade.addition.item,plate);
  }
  for(const [name,source,part] of [['dark_plate',plate,'lining'],['hemp_fabric',fabric,'grip']]){
    const m=built.materials[name];
    assert.deepEqual(m.crafting_items,{main:{item:source}});
    assert.deepEqual(Object.keys(m.stats),[part]);
    assert(m.model[part+'/part'].length);
    assert(sg(part+'_template')&&sg(part+'_blueprint'));
    for(const locale of ['zh_cn','en_us']){
      const key='kubejs/assets/expedition/lang/'+locale+'.json';
      assert(JSON.parse(built.files.get(key).content)[m.name.translate]);
    }
    for(const [file,text] of src.data)if(file.includes('/silentgear_materials/')&&text.includes(source))
      assert.fail('native material conflict '+file);
  }
  for(const armor of ['helmet','chestplate','leggings','boots']){
    assert(sg('gear/'+armor+'_with_lining').ingredients.some(i=>i.part_type==='silentgear:lining'));
  }
  const armor=built.materials.dark_plate.stats.lining,grip=built.materials.hemp_fabric.stats.grip;
  assert.equal(armor.armor_toughness.add,material('slime').stats.lining.armor_toughness.add);
  assert.equal(armor.knockback_resistance.add,material('wool').stats.lining.knockback_resistance.add/2);
  assert(grip.harvest_speed.mul1>material('leather').stats.grip.harvest_speed.mul1&&grip.harvest_speed.mul1<=0.2);
  assert(grip.repair_efficiency.mul1>0&&grip.repair_efficiency.mul1<material('leather').stats.grip.repair_efficiency.mul1);
  // Scope is literal static ingredients only. Dynamic packing, scripts and
  // nested tags still need an in-game check.
  for(const [file,text] of src.data){
    if(!file.includes('/recipes/')||!/(create:(mixing|compacting)|immersiveengineering:arc_furnace)/.test(text))continue;
    const row=JSON.parse(text);
    if(!['create:mixing','create:compacting','immersiveengineering:arc_furnace'].includes(row.type))continue;
    if(!parts(row).every(x=>x&&((x.base_ingredient??x).item||(x.base_ingredient??x).tag)))continue;
    assert(!matched.has(JSON.stringify([row.type,cost(row)])),'duplicate native process '+file);
  }
  return {files:src.files,tags,recipes:inputs};
}
module.exports={originals,audit};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
