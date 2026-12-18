'use strict';
// Advisory prices for the remaining palace items. Keep the 257 + 23 baseline reproducible.
const assert=require('node:assert/strict');
const {openMc,openJar}=require('../../loot-valuation/sources.cjs');
const {additional}=require('../analyze.cjs');
const prior=require('../../loot-price-review/prices.json');
const old=additional(prior);
const mc=k=>'minecraft:'+k;
const item=k=>({item:mc(k)});
const raw=(jar,ns,id)=>JSON.parse(jar.read('data/'+ns+'/recipes/'+id+'.json'));
const units=r=>r.count??1;
const sum=rows=>rows.reduce((n,x)=>n+x,0);

function recoverable(gear,get) {
  const hook=get('tripwire_hook'),stone=get('stone');
  assert.equal(hook.type,mc('crafting_shaped'));
  assert.deepEqual(hook.pattern,['I','S','#']);
  assert.deepEqual(hook.key,{I:item('iron_ingot'),S:item('stick'),'#':{tag:mc('planks')}});
  assert.deepEqual(hook.result,{item:mc('tripwire_hook'),count:2});
  assert.equal(stone.type,mc('smelting'));
  assert.deepEqual(stone.ingredient,item('cobblestone'));
  assert.equal(stone.result,mc('stone'));
  // Only for pricing recovered outputs. Neither proxy enters the base price dictionary.
  const proxy={
    [mc('tripwire_hook')]:sum(['iron_ingot','stick','spruce_planks'].map(k=>old(mc(k))))/2,
    [mc('cobblestone')]:old(mc('stone'))
  };
  const partPrice=id=>old(id)??proxy[id];
  const out=new Map();
  for (const name of gear.names) {
    const match=/^data\/silentgear\/recipes\/salvaging\/([a-z_]+)\.json$/.exec(name);
    if(!match)continue;
    const id=mc(match[1]),r=JSON.parse(gear.read(name));
    assert(r.type==='silentgear:salvaging' && !r.conditions && r.ingredient.item===id);
    assert(r.results.length && !out.has(id));
    const materials={};
    for(const part of r.results) {
      assert(Number.isSafeInteger(units(part)) && units(part)>0 && !Object.hasOwn(part,'chance'));
      assert(partPrice(part.item)>0 && !Object.hasOwn(materials,part.item),part.item);
      materials[part.item]=units(part);
    }
    out.set(id,{materials,full:sum(r.results.map(x=>units(x)*partPrice(x.item)))});
  }
  return out;
}

function pricing() {
  const vanilla=openMc(),get=id=>raw(vanilla,'minecraft',id);
  const gear=openJar('silent-gear-'),create=openJar('create-'),ie=openJar('ImmersiveEngineering-');
  const recovered=recoverable(gear,get),items={};
  function add(k,value,reason,...sources) {
    const id=mc(k);
    assert(!Object.hasOwn(prior.items,id) && !Object.hasOwn(items,id) && old(id)==null,id);
    items[id]={value,reason,sources};
  }
  function unpack(id,packed) {
    const r=get(id);
    assert.equal(r.type,mc('crafting_shapeless'));
    assert.deepEqual(r.ingredients,[item(packed)]);
    assert.deepEqual(r.result,{item:mc(id),count:9});
  }
  function square(id,input,n,output=id) {
    const r=get(id);
    assert.equal(r.type,mc('crafting_shaped'));
    assert.deepEqual(r.pattern,Array(n).fill('#'.repeat(n)));
    assert.deepEqual(r.key['#'],item(input));
    assert.deepEqual(r.result,item(output));
  }
  unpack('gold_nugget','gold_ingot');
  square('gold_ingot_from_nuggets','gold_nugget',3,'gold_ingot');
  unpack('diamond','diamond_block');
  square('diamond_block','diamond',3);
  unpack('emerald','emerald_block');
  square('emerald_block','emerald',3);
  const shelf=raw(openJar('Apotheosis-'),'apotheosis','sightshelf_t2');
  assert.deepEqual(shelf.conditions,[{type:'apotheosis:module',module:'enchantment'}]);
  assert.equal([...shelf.pattern.join('')].filter(k=>shelf.key[k]?.item===mc('emerald_block')).length,4);
  add('emerald_block',9*old(mc('emerald')),'一块对应九颗绿宝石，神化附魔模块的二级书架配方还需四块。',
    mc('emerald_block'),mc('emerald'),'apotheosis:sightshelf_t2');
  const equipment={};
  for (const [kind,n,device] of [['chestplate',8,'backtank'],['helmet',5,'diving_helmet'],['boots',4,'diving_boots'],['sword',2]]) {
    const key='netherite_'+kind,id=mc(key),smith=key+'_smithing',r=get(smith);
    assert.equal(r.type,mc('smithing_transform'));
    assert.deepEqual(r.template,item('netherite_upgrade_smithing_template'));
    assert.deepEqual(r.base,item('diamond_'+kind));
    assert.deepEqual(r.addition,item('netherite_ingot'));
    assert.deepEqual(r.result,item(key));
    const {materials,full}=recovered.get(id);
    assert.equal(materials[mc('diamond')],n);
    assert.equal(materials[mc('netherite_ingot')],1);
    const sources=[mc(smith),'silentgear:salvaging/'+key];
    if(device) {
      const name='crafting/appliances/netherite_'+device+'_from_netherite';
      const recipe=raw(create,'create',name);
      assert.equal(recipe.type,mc('smithing_transform'));
      assert.deepEqual(recipe.base,item(key));
      assert.deepEqual(recipe.template,r.template);
      assert.equal(recipe.result.item,'create:netherite_'+device);
      sources.push('create:'+name);
    }
    const wear=old(r.base.item)+old(r.addition.item);
    equipment[id]={wear,materials,full};
    add(key,Math.max(wear,full),'取替代装备与完整拆解估值中较高者。按一件计，不另加模板、附魔和拆解产物。',...sources);
  }
  for(const [k,color,n] of [['lilac','magenta',2],['peony','pink',2],['cornflower','blue',1],['lily_of_the_valley','white',1]]) {
    const dye=color+'_dye',name=dye+'_from_'+k,r=get(name);
    assert.deepEqual(r.ingredients,[item(k)]);
    assert(r.result.item===mc(dye) && units(r.result)===n);
    const mill=raw(create,'create','milling/'+k);
    assert.equal(mill.type,'create:milling');
    assert.deepEqual(mill.ingredients,[item(k)]);
    assert(mill.results.some(x=>!x.chance && x.item===mc(dye) && units(x)===n+1));
    add(k,old(mc('poppy'))*n,'按原版产出每份染料以虞美人为参照，机械动力研磨增产另计，不叠加。',mc(name),'create:milling/'+k);
  }
  const purple=get('purple_dye');
  assert.deepEqual(purple.ingredients.map(x=>x.item).sort(),[mc('blue_dye'),mc('red_dye')]);
  assert.deepEqual(purple.result,{item:mc('purple_dye'),count:2});
  add('purple_dye',old(mc('poppy')),'红蓝染料各一份合成两份，按单份普通染料估值。',mc('purple_dye'));
  square('prismarine','prismarine_shard',2);
  const crusher=raw(ie,'immersiveengineering','crusher/prismarine');
  assert.deepEqual(crusher.input,item('prismarine'));
  assert.deepEqual(crusher.result,{item:mc('prismarine_shard'),count:4});
  add('prismarine_shard',1,'四片合成一块海晶石，沉浸工程可粉碎还原，按基础建材暂估。',mc('prismarine'),'immersiveengineering:crusher/prismarine');
  const dry=get('sponge'),wet=raw(ie,'immersiveengineering','bottling/sponge');
  assert.equal(dry.type,mc('smelting'));
  assert.deepEqual(dry.ingredient,item('wet_sponge'));
  assert.equal(dry.result,mc('sponge'));
  assert.deepEqual(wet.input,item('sponge'));
  assert.deepEqual(wet.results,[item('wet_sponge')]);
  const mega=raw(openJar('EnigmaticLegacy-'),'enigmaticlegacy','mega_sponge');
  assert.deepEqual(mega.conditions,[{type:'enigmaticlegacy:is_enabled',item:'enigmaticlegacy:mega_sponge'}]);
  assert.equal([...mega.pattern.join('')].filter(k=>mega.key[k]?.item===mc('sponge')).length,4);
  add('sponge',old(mc('wet_sponge')),'与湿海绵同档，谜一样的遗物另有需开关允许的合成用途。',
    mc('sponge'),'immersiveengineering:bottling/sponge','enigmaticlegacy:mega_sponge');
  const id='dungeons_arise:chests/shiraz_palace/shiraz_palace_treasure';
  const treasure=JSON.parse(openJar('DungeonsArise-').read('data/'+id.replace(':','/loot_tables/')+'.json'));
  const heads=treasure.pools.flatMap(p=>p.entries).filter(e=>e.name===mc('player_head'));
  assert.equal(heads.length,2);
  assert(heads.every(e=>e.functions.length===1 && e.functions[0].function===mc('set_nbt') &&
    /^\{SkullOwner:"[^"]+"\}$/.test(e.functions[0].tag)));
  add('player_head',1,'宝藏表两条署名头颅按收藏品暂估，保留原有数据，不按出现率反推价格。',id);
  assert.equal(Object.keys(items).length,13);
  const merged={schema:1,items:{...prior.items,...items}};
  const combined=additional(merged);
  // Use the same ninths for gold as for iron. Do not change the historic scenarios.
  function value(id) {
    if(id===mc('gold_nugget'))return combined(mc('gold_ingot'))/9;
    // Derived conversion for stress cases. No diamond block occurs in the 13 new palace IDs.
    if(id===mc('diamond_block'))return 9*combined(mc('diamond'));
    return combined(id);
  }
  const replacement=id=>equipment[id]?.wear??value(id);
  const economic=id=>{
    if(value(id)==null)return undefined;
    return Math.max(value(id),recovered.get(id)?.full??0);
  };
  return {spec:{schema:1,items},equipment,recovered,combined,value,replacement,economic};
}
module.exports={pricing};
