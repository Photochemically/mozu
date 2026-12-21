'use strict';
// Extract base draws from the pinned inputs. Runtime samples are counted separately.
const assert=require('node:assert/strict');
const path=require('node:path');
const base=path.join(__dirname,'../../bridge/src/main/resources/b4');
const exterior=require(path.join(base,'exterior-v1.json')).unit36;
const ie=require(path.join(base,'engineer-v1.json')).unit36;
const file=path.join(base,'side-rewards-v1.json');
function price(id){
  if(exterior[id]||ie[id])return Math.max(exterior[id]||0,ie[id]||0);
  const [ns,key]=id.split(':');
  if(ns==='minecraft'){
    if(key.endsWith('_pottery_sherd'))return 108;
    if(key.endsWith('_armor_trim_smithing_template'))return 288;
    if(key.endsWith('_stained_glass_pane'))return 9;
    if(key.endsWith('_dye'))return 18;
    if(key.endsWith('_hanging_sign')||key.endsWith('_banner'))return 72;
    if(key.endsWith('_candle'))return 36;
    return ({brick:18,wooden_hoe:18,clay:36,music_disc_relic:288,sniffer_egg:432})[key]??null;
  }
  if(ns==='immersiveengineering')return ({
    armor_faraday_helmet:180,armor_faraday_chestplate:288,armor_faraday_leggings:252,armor_faraday_boots:144,
    shader_bag_rare:144,shader_bag_epic:216,shader_bag_ie_masterwork:288
  })[key]??null;
  return null;
}
function single(a){
  assert.equal(a.pools.length,1);const p=a.pools[0];
  assert.equal(p.rolls,1);assert(!p.bonus_rolls&&!p.conditions&&!p.functions&&!a.functions&&!a.conditions);
  const entries={};let total=0,known36=0,unknownWeight=0;
  for(const e of p.entries){
    assert(['item','minecraft:item'].includes(e.type));assert(!e.conditions&&!e.quality&&!Object.hasOwn(entries,e.name));
    for(const f of e.functions||[]){
      if(f.function==='minecraft:set_count')assert(!f.add&&f.count.min===1&&f.count.max===1);
      else assert(e.name==='minecraft:suspicious_stew'&&f.function==='minecraft:set_stew_effect'
        ||e.name==='patchouli:guide_book'&&['set_nbt','minecraft:set_nbt'].includes(f.function));
    }
    const weight=e.weight??1,unit36=price(e.name);assert(Number.isSafeInteger(weight)&&weight>0);
    if(unit36===null)unknownWeight+=weight;
    else {assert(Number.isSafeInteger(unit36)&&unit36>0);known36+=weight*unit36}
    entries[e.name]={weight,unit36};total+=weight;
  }
  assert(total>0);
  return {entries,total,known36,unknownWeight};
}
// Seven pools, not seven independent full packages. Use blueprint paper and wooden
// rod replacement cost, rounded once per item, independent of crafted gear stats.
function blueprints(jar){
  const json=n=>JSON.parse(jar.read('data/silentgear/'+n+'.json'));
  const paper=json('recipes/blueprint_paper');
  assert.deepEqual(paper.ingredients.map(e=>e.tag).sort(),['forge:dyes/blue',...Array(4).fill('forge:paper')]);
  assert.equal(paper.result.item,'silentgear:blueprint_paper');assert.equal(paper.result.count,4);
  const perSheet=(4*price('minecraft:paper')+price('minecraft:blue_dye'))/4;
  const entries={},pools=json('loot_tables/starter_blueprints').pools;
  assert.equal(pools.length,7);
  for(const [index,p] of pools.entries()){
    assert(p.rolls===1&&!p.bonus_rolls&&!p.conditions&&!p.functions);
    const total=p.entries.reduce((a,e)=>a+(e.weight??1),0);
    for(const e of p.entries){
      assert(e.type==='minecraft:item'&&!e.functions&&!e.conditions&&!e.quality&&!Object.hasOwn(entries,e.name));
      const recipe=json('recipes/'+e.name.slice('silentgear:'.length));
      assert(recipe.type==='minecraft:crafting_shaped'&&recipe.result.item===e.name&&(recipe.result.count??1)===1);
      let cost=0;
      for(const c of recipe.pattern.join('').replaceAll(' ','')){
        const tag=recipe.key[c].tag;
        assert(['silentgear:blueprint_paper','forge:rods/wooden'].includes(tag));
        cost+=tag==='silentgear:blueprint_paper'?perSheet:price('minecraft:stick');
      }
      assert(cost>0);
      entries[e.name]={pool:index,weight:e.weight??1,poolWeight:total,unit36:Math.round(cost)};
    }
  }
  return {kind:'starter',pools:pools.length,entries};
}
function generate(){
  const {openMc,openJar}=require('../../loot-valuation/sources.cjs');
  const tables={};
  for(const [mod,jar] of [['minecraft',openMc()],['immersiveengineering',openJar('ImmersiveEngineering-')],['apotheosis',openJar('Apotheosis-')]]){
    const pref='data/'+mod+'/loot_tables/';
    for(const n of jar.names.filter(n=>n.startsWith(pref)&&n.endsWith('.json')).sort()){
      const key=n.slice(pref.length,-5),root=mod+':'+key;
      const kind=mod==='minecraft'?(key.startsWith('archaeology/')?'brush':key==='chests/jungle_temple_dispenser'?'trap':null):
        mod==='immersiveengineering'?(key.startsWith('gameplay/hero_of_the_village/')?'gift':key.startsWith('advancements/shader_')?'award':null):
        key==='book'?'guide':key==='entity/treasure_goblin'?'goblin':null;
      if(!kind)continue;
      const a=JSON.parse(jar.read(n));
      if(kind==='goblin'){
        assert(a.pools.some(p=>p.entries.some(e=>e.type==='apotheosis:random_affix_item')));
        tables[root]={kind};continue;
      }
      if(kind==='trap'){
        const p=a.pools[0],entry=p.entries[0],count=entry.functions[0].count;
        assert.deepEqual([a.pools.length,p.entries.length,p.rolls.min,p.rolls.max,entry.name,count.min,count.max],
          [1,1,1,2,'minecraft:arrow',2,7]);
        tables[root]={kind};continue;
      }
      const draw=single(a);
      if(kind==='brush')assert.equal(draw.unknownWeight,0);
      tables[root]={kind,...draw};
    }
  }
  tables['silentgear:starter_blueprints']=blueprints(openJar('silent-gear'));
  assert.equal(Object.keys(tables).length,18);
  return {version:1,tables};
}
if(require.main===module){
  const result=generate();const fs=require('node:fs');
  if(process.argv[2]==='--write')fs.writeFileSync(file,JSON.stringify(result,null,2)+ '\n');
  assert.deepEqual(require(file),result);
  for(const [id,t] of Object.entries(result.tables))console.log(id,t.total&&!t.unknownWeight?(t.known36/t.total/36).toFixed(4):'partial/dynamic');
}
module.exports={generate,single,file};
