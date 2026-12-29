'use strict';
const assert=require('node:assert/strict');
const ns='enigmaticlegacy:', stem='data/enigmaticlegacy/recipes/etherium_';
const gates=[
  ['helmet',5,4,'create:precision_mechanism','ocean_stone','water',216],
  ['chestplate',8,1,'silentgear:tyrian_steel_ingot','golem_heart','earthen',180],
  ['leggings',7,4,'silentgear:crimson_steel_ingot','blazing_core','nether',216],
  ['boots',4,7,'create:sturdy_sheet','void_pearl','ender',288]
];
const limboPath='kubejs/data/expedition/expedition_exchange/limbo.json';
const ticket={schema:6,drift:'crystals',sites:'archive',shore:'echoes',hazards:'tide',ecology:'folio',offering:'dimdoors:rift_pearl',mechanisms:{item:'create:precision_mechanism',count:3},
  steel:{item:'silentgear:tyrian_steel_ingot',count:2}};
const read=(built,path)=>JSON.parse(built.files.get(path).content);
const paths=gates.map(([part])=>'kubejs/'+stem+part+'.json');
function audit(built,src){
  const budget=require('../l13/bridge/src/main/resources/b4/exterior-v1.json');
  const {spellstones}=require('../l13/enigmatic-loot-review/enigmatic-loot-review.json').dungeonLootInjection.poolCatalog;
  assert.equal(budget.scale,36);
  const items=new Map(gates.map(([part])=>[ns+'etherium_'+part,[]]));
  function walk(value,path,output=false){
    if(output && items.has(value))items.get(value).push(path);
    if(value && typeof value==='object')for(const [k,v] of Object.entries(value))
      walk(v,path,output||['result','results','output','outputs','secondaries'].includes(k));
  }
  const scan=(path,text)=>{
    if(path.includes('/recipes/') && /enigmaticlegacy:etherium_(?:boots|chestplate|leggings|helmet)\b/.test(text))
      walk(JSON.parse(text),path);
  };
  for(const [k,v] of src.data)scan(k,v);
  for(const [k,v] of built.files)if(!paths.includes(k))scan(k,v.content.toString());
  const recipes=gates.map(([part,count,i,material,stone,pool,cost])=>{
    const item=ns+'etherium_'+part,path=stem+part+'.json',base=src.read(path),relic=ns+stone;
    assert.deepEqual(items.get(item),[path],item+' other recipe outputs');
    assert.deepEqual(base.key,{X:{item:ns+'etherium_ingot'}});
    assert.deepEqual(base.conditions,[{type:ns+'is_enabled',item}]);
    assert.deepEqual(base.result,{item});
    assert.equal(base.type,'minecraft:crafting_shaped');
    assert.equal(base.pattern.join('').split('X').length-1,count);
    const pattern=base.pattern.map(row=>Array.from(row));
    assert.equal(pattern[Math.floor(i/3)][i%3],' ');
    pattern[Math.floor(i/3)][i%3]='Y';
    const key={...base.key,Y:[material,relic].map(item=>({type:'forge:nbt',item}))};
    assert.deepEqual(read(built,'kubejs/'+path),{...base,key,pattern:pattern.map(row=>row.join(''))});
    assert.equal(budget.unit36[relic],cost);
    assert(spellstones[pool].entries.some(e=>e.item===relic && e.weight>0));
    return {part,count,material,relic,pool,unit36:cost};
  });
  return recipes;
}
// Each slot consumes exactly one scarce input. No conversion of budget points into emeralds or guaranteed drops.
function plans(rows){
  return Array.from({length:1<<rows.length},(_,mask)=>{
    const consumed=[],craft=[];
    let ingots=0,unit36=0;
    rows.forEach((r,i)=>{
      ingots+=r.count;
      if(mask & 1<<i){consumed.push(r.relic);unit36+=r.unit36;}
      else craft.push(r.material);
    });
    return {ingots,craft,consumed,unit36};
  });
}

// Compare channels only where the same item is the outcome. No speculative price for a player's time.
function channels(built,src,lootTables){
  assert(lootTables.size>0,'loot table scan required');
  const budget=require('../l13/bridge/src/main/resources/b4/exterior-v1.json');
  const original=require('../l13/enigmatic-loot-review/enigmatic-loot-review.json').dungeonLootInjection;
  const dir='kubejs/data/expedition/expedition_exchange/';
  const items=new Set([...gates.map(([part])=>ns+'etherium_'+part),...gates.map(v=>ns+v[4]),
    ...Object.keys(require('./master-materials.cjs').changes).map(k=>ns+k),ns+'etherium_ore',ns+'etherium_ingot']);
  const listed=['careers','refit','outfits'].flatMap(name=>read(built,dir+name+'.json').orders.map(o=>o.result.item));
  const books=read(built,dir+'manuals.json').books;
  assert(books.every(r=>r.enchantment && !r.result));
  const milestones=read(built,dir+'choices.json').nodes.flatMap(r=>[r.gear.item,r.materials.item]);
  assert.deepEqual([...listed,...milestones].filter(item=>items.has(item)),[],'direct offer or milestone shortcut');
  const loot=[];
  function scan(value,k){
    if(items.has(value))loot.push([k,value]);
    if(value && typeof value==='object')for(const v of Object.values(value))scan(v,k);
  }
  for(const [k,v] of lootTables)if(v.includes(ns))scan(JSON.parse(v),k);
  for(const [k,v] of built.files)if(k.includes('/loot_tables/'))scan(JSON.parse(v.content),k);
  assert.deepEqual(loot,[],'review new static loot paths');
  const ores=ns+'etherium_ore',ingot=ns+'etherium_ingot',eye=ns+'extradimensional_eye';
  assert.deepEqual(original.targetTablesByGroup.getEnderDungeons,['minecraft:chests/end_city_treasure']);
  assert.equal(original.configGate,'CustomDungeonLootEnabled');
  assert.deepEqual(budget.roots['minecraft:chests/end_city_treasure'],{profile:'end',hosts:['minecraft:the_end']});
  const epic=original.poolCatalog.epic.end;
  assert.deepEqual(epic.rolls,[1,2]);
  const total=epic.entries.reduce((s,r)=>s+r.weight,0);
  const draws=(item)=>epic.entries.filter(row=>row.item===item);
  assert.deepEqual(draws(eye),[{item:eye,weight:20}]);
  assert.deepEqual(draws(ores),[{item:ores,weight:60,count:[1,2]}]);
  assert.equal(total,407);
  const p=draws(eye)[0].weight/total;
  const chances={eyeAtLeastOnce:p*(1.5-0.5*p),expectedOre:1.5*draws(ores)[0].weight/total*1.5};
  const stone=original.poolCatalog.spellstones.ender;
  assert.deepEqual(stone.rolls,[-12,1]);
  const weights=stone.entries.reduce((s,e)=>s+e.weight,0);
  chances.voidPearl=stone.entries.find(e=>e.item===ns+'void_pearl').weight/(weights*(2-stone.rolls[0]));
  const f=src.read('data/enigmaticlegacy/recipes/etherium_ingot.json'),arc=built.recipes.etherium_arc;
  assert.deepEqual(f.ingredient,{item:ores});
  assert.equal(f.type,'minecraft:smelting');assert.equal(f.result,ingot);
  assert.deepEqual(arc.input,{item:ores});assert.deepEqual(arc.results,[{item:ingot}]);
  assert.deepEqual(arc.additives,[]);
  return {orders:listed.length+books.length,milestoneOptions:milestones.length,staticLootTablesScanned:lootTables.size,
    conditionalEndPool:chances,rawUnit36:[budget.unit36[eye],budget.unit36[ores]],oneSet:{ore:24,furnaceTicks:24*f.cookingtime,
      arcRecipeTicks:24*arc.time,arcRecipeEnergy:24*arc.energy}};
}
if(require.main===module){
  const lootTables=new Map(),src=require('./economy.cjs').sources({lootTables}),built=require('./build.cjs').assemble();
  const rows=audit(built,src);
  assert.deepEqual(read(built,limboPath),ticket);
  console.log(JSON.stringify({archives:src.archives,channels:channels(built,src,lootTables),rows,alternatives:plans(rows),ticket},null,2));
}
module.exports={channels,audit,plans,paths,limboPath,ticket};
