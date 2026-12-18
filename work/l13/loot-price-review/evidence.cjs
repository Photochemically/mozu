'use strict';
// All jar access goes through the manifest hashes used for B4 valuation.
const assert=require('node:assert/strict');
const {openMc,openJar}=require('../loot-valuation/sources.cjs');
const {analyzeTable}=require('../loot-valuation/loot-table.cjs');
const {inputs,trace}=require('../loot-budget/stages.cjs');
const dictionary=require('../loot-valuation/values.json').items;
const {resolve,tagInputs}=require('../loot-valuation/building/tags.cjs');
const arrows=require('../loot-valuation/building/supplement.json').pending;
const read=(j,k)=>JSON.parse(j.read('data/'+k+'.json').toString('utf8'));
const round=n=>Number(n.toFixed(8));
const mc=id=>'minecraft:'+id;
const sg=id=>'silentgear:'+id;
const ap=id=>'apotheosis:'+id;
const item=id=>({item:mc(id)});
const seq=(id,n)=>Array(n).fill(id);
const output=r=>typeof r.result==='string'?r.result:r.result.item;

function shaped(r,id,count,materials) {
  assert.equal(r.type,mc('crafting_shaped'));
  assert.equal(output(r),mc(id));
  assert.equal(r.result.count??1,count);
  const slots=[...r.pattern.join('')].filter(k=>k!==' ').map(k=>r.key[k]);
  const names=slots.map(s=>Array.isArray(s)?s.map(x=>x.item).sort().join('|'):s.item);
  assert.deepEqual(names.sort(),materials.slice().sort(),id);
}

function recipes() {
  const vanilla=openMc(),create=openJar('create-'),ie=openJar('ImmersiveEngineering-');
  const gear=openJar('silent-gear-'),apo=openJar('Apotheosis-');
  const raw=id=>read(vanilla,'minecraft/recipes/'+id);
  const recipe=(id,n,...m)=>shaped(raw(id),id,n,m.map(v=>v.split('|').map(mc).sort().join('|')));
  recipe('torch',4,'coal|charcoal','stick');
  recipe('rail',16,...seq('iron_ingot',6),'stick');
  recipe('powered_rail',6,...seq('gold_ingot',6),'stick','redstone');
  recipe('detector_rail',6,...seq('iron_ingot',6),'stone_pressure_plate','redstone');
  recipe('activator_rail',6,...seq('iron_ingot',6),'stick','stick','redstone_torch');
  recipe('iron_block',1,...seq('iron_ingot',9));
  recipe('respawn_anchor',1,...seq('crying_obsidian',6),...seq('glowstone',3));
  const shapeless=(id,materials)=>{
    const r=raw(id);
    assert.equal(r.type,mc('crafting_shapeless'));
    assert.equal(output(r),mc(id));
    assert.equal(r.result.count??1,1);
    assert.deepEqual(r.ingredients.map(x=>x.item).sort(),materials.map(mc).sort());
  };
  shapeless('magma_cream',['slime_ball','blaze_powder']);
  shapeless('netherite_ingot',[...seq('netherite_scrap',4),...seq('gold_ingot',4)]);
  for(const [name,material] of [['netherite_upgrade','netherrack'],['snout_armor_trim','blackstone'],['eye_armor_trim','end_stone']]) {
    const id=name+'_smithing_template';
    recipe(id,2,id,...seq('diamond',7),material);
  }
  const template=mc('netherite_upgrade_smithing_template');
  const templateSources={};
  const trade=read(vanilla,'minecraft/loot_tables/gameplay/piglin_bartering');
  const bartering=analyzeTable(new Map([['barter',trade]]),'barter');
  assert(bartering.complete && bartering.items.get(mc('crying_obsidian')).expected>0);
  const armor=raw('netherite_chestplate_smithing');
  assert.equal(armor.type,mc('smithing_transform'));
  assert.deepEqual(armor.template,{item:template});
  assert.deepEqual(armor.addition,item('netherite_ingot'));
  assert.deepEqual(armor.base,item('diamond_chestplate'));
  const coating=read(gear,'silentgear/recipes/coating_smithing_template');
  assert(coating.ingredients.some(ingredient=>ingredient.item===template));
  for (const k of vanilla.names.filter(k=>k.startsWith('data/minecraft/loot_tables/chests/') && k.endsWith('.json'))) {
    const src=vanilla.read(k).toString();
    if (!src.includes(template)) continue;
    const root=mc(k.slice('data/minecraft/loot_tables/'.length,-5));
    const r=analyzeTable(new Map([[root,JSON.parse(src)]]),root);
    assert(r.complete,root);
    templateSources[root]=round(r.items.get(template).atLeastOnce);
  }
  for(const [machine,suffix] of [['smelting',''],['blasting','_from_blasting']]) {
    const debris=raw('netherite_scrap'+suffix);
    assert.equal(debris.type,mc(machine));
    assert.deepEqual(debris.ingredient,item('ancient_debris'));
    assert.equal(debris.result,mc('netherite_scrap'));
    const dust=read(gear,'silentgear/recipes/crimson_steel_dust_'+machine);
    assert.equal(dust.type,mc(machine));
    assert.deepEqual(dust.ingredient,{tag:'forge:dusts/crimson_steel'});
    assert.equal(dust.result,sg('crimson_steel_ingot'));
  }
  const arc=read(ie,'immersiveengineering/recipes/arcfurnace/netherite_scrap');
  assert.equal(arc.type,'immersiveengineering:arc_furnace');
  assert.deepEqual(arc.input,item('ancient_debris'));
  assert.deepEqual(arc.additives,[]);
  assert.deepEqual(arc.results,[{...item('netherite_scrap'),count:2}]);
  assert(!arc.conditions && arc.energy>0 && arc.time>0);
  const crush=read(create,'create/recipes/crushing/gilded_blackstone');
  assert.equal(crush.type,'create:crushing');
  assert.deepEqual(crush.ingredients,[item('gilded_blackstone')]);
  assert.deepEqual(crush.results.filter(x=>!Object.hasOwn(x,'chance')),[{...item('gold_nugget'),count:18}]);
  shaped(raw('gold_ingot_from_nuggets'),'gold_ingot',1,seq(mc('gold_nugget'),9));
  const rectifier=read(apo,'apotheosis/recipes/rectifier_t2');
  assert.equal(output(rectifier),ap('rectifier_t2'));
  assert.deepEqual(rectifier.conditions,[{type:ap('module'),module:'enchantment'}]);
  assert.equal([...rectifier.pattern.join('')].filter(k=>rectifier.key[k]?.item===mc('gilded_blackstone')).length,4);
  const hammer=read(gear,'silentgear/recipes/crimson_steel_dust');
  assert.equal(hammer.type,sg('damage_item'));
  assert.equal(hammer.damage,1);
  assert.deepEqual(hammer.ingredients,[{tag:'forge:hammers'},{tag:'forge:ingots/crimson_steel'}]);
  assert.deepEqual(hammer.result,{item:sg('crimson_steel_dust')});
  for(const kind of ['ingot','dust'])assert(read(gear,'forge/tags/items/'+kind+'s/crimson_steel').values.includes(sg('crimson_steel_'+kind)));
  const made=read(gear,'silentgear/recipes/gear/arrow');
  assert.equal(made.type,sg('gear_crafting'));
  assert.equal(output(made),sg('arrow'));
  assert.deepEqual(made.ingredients,[{item:sg('arrow_heads')},...['rod','fletching'].map(k=>({type:sg('part_type'),part_type:sg(k)}))]);
  const yields={};
  for(const [key,material,count] of [['obsidian','obsidian',6],['broadhead','iron_ingot',6],
    ['explosive','fire_charge',1],['iron_mining','iron_pickaxe',12],['diamond_mining','diamond_pickaxe',24]]) {
    const r=read(apo,'apotheosis/recipes/fletching/'+key+'_arrow');
    assert.equal(r.type,ap('fletching'));
    assert.deepEqual(r.conditions,[{type:ap('module'),module:'village'}]);
    assert.deepEqual(r.ingredients,(key==='explosive'?[material,'gunpowder','arrow']:[material,'stick','feather']).map(item));
    assert.deepEqual(r.result,{item:ap(key+'_arrow'),count});
    yields[r.result.item]=count;
  }
  const tag=read(apo,'minecraft/tags/items/arrows');
  assert.deepEqual(tag.values.map(v=>v.id).sort(),Object.keys(yields).sort());
  assert(tag.values.every(v=>v.required===false));
  assert(read(gear,'minecraft/tags/items/arrows').values.includes(sg('arrow')));
  return {templateSources,arc:{perDebris:arc.results[0].count,energy:arc.energy,ticks:arc.time},
    goldFromCrushing:18/9*dictionary[mc('gold_ingot')].value,conditionalArrowYields:yields};
}

function arrowRows(maps) {
  const tags=tagInputs();
  return maps.map((t,i)=>{
    const includeOptional=!!i;
    const members=resolve(tags,includeOptional).get('minecraft:arrows');
    const active=arrows.filter(id=>members.includes(id));
    assert.equal(active.length,i?6:1);
    const rows=[];
    for(const id of t.keys()) {
      if(!id.startsWith('dungeons_arise:chests/'))continue;
      const r=analyzeTable(t,id);
      assert(r.complete,id);
      const found=arrows.filter(k=>r.items.has(k));
      if(!found.length)continue;
      assert.deepEqual(found,active);
      // Store per-item probabilities once for identical tag members. Never add them as disjoint events.
      const first=r.items.get(active[0]);
      for(const k of found) {
        const stat=r.items.get(k);
        assert.deepEqual(stat,first);
        assert.deepEqual([...stat.flags],['expanded:minecraft:arrows']);
      }
      rows.push({table:id,perMemberExpected:round(first.expected),perMemberHit:round(first.atLeastOnce)});
    }
    rows.sort((a,b)=>a.table<b.table?-1:a.table>b.table?1:0);
    return {includeOptional,active,rows};
  });
}

function gather() {
  const sources=recipes(),maps=inputs();
  const paths=arrowRows(maps);
  const dust=sg('crimson_steel_dust'),dustPaths={};
  for (const id of maps[0].keys()) if(id.startsWith('dungeons_arise:chests/')) {
    const hit=trace(maps[0],id,[dust])[dust];
    if(hit)dustPaths[id]=hit;
  }
  return {sources,paths,dustPaths,tables:maps[0],maps};
}
module.exports={recipes,arrowRows,gather};
