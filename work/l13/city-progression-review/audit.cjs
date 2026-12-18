'use strict';
// Read the in-memory build, including dependency checks. Never install a package or edit game data.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {assemble}=require('../../integration/build.cjs');
const {supply}=require('./supply.cjs');
const {originals}=require('./originals.cjs');
const values=require('../loot-valuation/values.json').items;
const dust='enigmaticlegacy:astral_dust',stable='dimdoors:stable_fabric';
const fiber='kubejs:expedition_astral_fiber',thread='kubejs:expedition_steelwoven_fiber';
const item=id=>({item:id});
const names=['city_supplies','astral_fiber','steelwoven_fiber','progression','jei_information'];
const enabled=(a,id)=>a.modules.some(m=>m.id===id);
const json=(a,name)=>JSON.parse(a.files.get('kubejs/data/expedition/'+name+'.json').content);

function recipes(a) {
  const steps={};
  for(const [id,side,middle,output,ticks] of [
    ['astral_fiber',stable,item(dust),fiber,400],
    ['steelwoven_fiber',fiber,{tag:'forge:plates/steel'},thread,600]
  ]) {
    if(!enabled(a,id))continue;
    const weave=json(a,'recipes/'+id+'_weaving'),mix=json(a,'recipes/'+id+'_mixing');
    const ingredients=[item(side),middle,item(side)];
    assert.equal(weave.type,'dimdoors:shaped_tesselating');
    assert.equal(weave.weavingtime,ticks);
    assert.equal(weave.pattern.length,1);
    assert.deepEqual([...weave.pattern[0]].map(k=>weave.key[k]),ingredients);
    assert.deepEqual(weave.result,{item:output,count:2});
    assert.equal(mix.type,'create:mixing');
    assert.equal(mix.heatRequirement,'heated');
    const key=x=>{
      assert.equal(Object.keys(x).length,1);
      return x.item??'#'+x.tag;
    };
    assert.deepEqual(mix.ingredients.map(key).sort(),ingredients.map(key).sort());
    assert.deepEqual(mix.results,[weave.result]);
    steps[id]={ingredients:ingredients.map(key),output:weave.result,weavingTicks:ticks,mixing:mix.heatRequirement};
  }
  return steps;
}

function progression(a) {
  if(!enabled(a,'progression'))return null;
  const advancement=json(a,'advancements/progression/late_tech');
  const table='expedition:rewards/late_tech';
  assert.deepEqual(advancement.rewards,{loot:[table]});
  const criteria={ammo9:['tacz:ammo',30,'tacz:9mm'],ammo556:['tacz:ammo',18,'tacz:556x45'],
    rebirth:['apotheosis:sigil_of_rebirth',7],unnaming:['apotheosis:sigil_of_unnaming',7],
    dark:['born_in_chaos_v1:dark_metal_ingot',1]};
  assert.deepEqual(Object.keys(advancement.criteria).sort(),Object.keys(criteria).sort());
  assert.deepEqual(advancement.requirements,Object.keys(criteria).map(k=>[k]));
  for(const [key,[id,n,ammo]] of Object.entries(criteria)) {
    const check={items:[id]};
    if(n>1)check.count={min:n};
    if(ammo)check.nbt='{AmmoId:"'+ammo+'"}';
    assert.deepEqual(advancement.criteria[key],{trigger:'minecraft:inventory_changed',conditions:{items:[check]}});
  }
  const reward=json(a,'loot_tables/rewards/late_tech');
  const items={[fiber]:2,'immersiveengineering:ingot_steel':2};
  assert.deepEqual(reward,{type:'minecraft:generic',pools:Object.entries(items).map(([name,count])=>({
    rolls:1,entries:[{type:'minecraft:item',name,functions:[{function:'minecraft:set_count',count}]}]
  }))});
  return {advancement:'expedition:progression/late_tech',criteria,table,items,scope:'per-player advancement completion'};
}

function integration(a) {
  const modules=Object.fromEntries(names.map(id=>{
    const m=a.modules.find(x=>x.id===id);
    return [id,m?{enabled:true,requires:m.requires,dependsOn:m.dependsOn}:{enabled:false}];
  }));
  const info={};
  if(enabled(a,'jei_information')) {
    const script=a.files.get('kubejs/client_scripts/expedition_jei.js').content;
    assert(script.startsWith('// requires: jei\n'));
    for(const id of [dust,stable,fiber,thread]) {
      const {lines}=a.jeiInfo.get(id);
      assert(script.includes('event.addItem('+JSON.stringify(id)+', '+JSON.stringify(lines)+')'));
      info[id]=lines;
    }
  }
  return {modules,recipes:recipes(a),progression:progression(a),jei:info};
}
function audit() {
  const a=assemble();
  return {schema:2,baseline:'1adf13a',sources:supply(a),mods:originals(),integration:integration(a),
    prices:Object.fromEntries([dust,stable,fiber,thread].map(id=>[id,values[id]]))};
}
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || args.length===1 && args[0]==='--write');
  const output=path.join(__dirname,'results.json'),result=audit();
  if(args.length)fs.writeFileSync(output,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(JSON.parse(fs.readFileSync(output,'utf8')),result);
  console.log(result.sources.city.profiles.map(x=>[x.scenario,x.atLeastOnce]));
}
module.exports={audit,recipes,progression,integration};
