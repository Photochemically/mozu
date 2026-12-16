'use strict';
// Read original resources and the integration sources. Never execute scripts or write into an instance.
const fs=require('node:fs'), path=require('node:path'), assert=require('node:assert/strict');
const {archive,readNbt}=require('../audit-lib.cjs');
const {inventory}=require('../loot-injection-review/audit-loot-injection.cjs');
const manifest=require('../../mod-audit/manifest.json');
const evidence=require('../loot-injection-review/loot-injection-review.json');
const city=require('../../integration/modules/city_supplies.json');
const pilot=require('./pilot-pack/data/expedition_bridge/expedition_tech/pilot.json');
const tech=new Set(['create','immersiveengineering']);
const output=path.join(__dirname,'sources.json');

function open(mods,prefix) {
  const matches=manifest.filter(m=>m.file.startsWith(prefix));
  assert.equal(matches.length,1,prefix);
  const pin=matches[0], jar=archive(path.join(mods,pin.file));
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),pin.file+' changed');
  return jar;
}

function supplies(json) {
  assert.equal(json.pools.length,1);
  const [p]=json.pools;
  assert.equal(p.rolls,1);
  assert.equal(p.conditions.length,1);
  assert.equal(p.conditions[0].condition,'minecraft:random_chance');
  const chance=p.conditions[0].chance;
  assert(chance>=0 && chance<=1 && Number.isFinite(chance));
  const weights={};
  let total=0;
  for(const e of p.entries) {
    assert(e.type==='minecraft:item' && Number.isSafeInteger(e.weight) && e.weight>0);
    assert(!e.conditions && !e.quality && !p.bonus_rolls);
    const ns=e.name.split(':')[0];
    weights[ns]=(weights[ns]||0)+e.weight;
    total+=e.weight;
  }
  assert(total>0);
  const industrial=Object.entries(weights).filter(([ns])=>tech.has(ns)).reduce((n,[,w])=>n+w,0);
  return {chance,total,weights,industrial,industrialRoll:Number((industrial/total*chance).toFixed(6))};
}

function wrappers(resources,instance) {
  const get=name=>{
    assert(Object.hasOwn(resources,name),'Missing '+name);
    if(instance)assert.deepEqual(JSON.parse(fs.readFileSync(path.join(instance,name),'utf8')),resources[name],name);
    return resources[name];
  };
  const root='kubejs/data/expedition/loot_tables/';
  const targets=new Set(get('kubejs/data/lostcities/lostcities/conditions/chestloot.json').values.map(v=>v.value));
  const counts={city_bonus:0,rail_bonus:0};
  for(const target of targets) {
    const prefix='expedition:city_wrappers/';
    assert(target.startsWith(prefix));
    const native=target.slice(prefix.length).replace('/',':');
    const bonus=native==='lostcities:chests/raildungeonchest'?'rail_bonus':'city_bonus';
    const pools=get(root+target.slice('expedition:'.length)+'.json').pools;
    assert.deepEqual(pools,[native,'expedition:'+bonus].map(name=>({rolls:1,entries:[{type:'minecraft:loot_table',name}]})),target);
    counts[bonus]++;
  }
  return {unique:targets.size,counts,city:supplies(get(root+'city_bonus.json')),rail:supplies(get(root+'rail_bonus.json'))};
}

function directTables(jar) {
  const files=jar.names.filter(n=>/^data\/[^/]+\/loot_tables\/(?!blocks\/).*\.json$/.test(n)).sort();
  const mentions=[];
  for(const file of files) {
    const raw=JSON.parse(jar.read(file).toString());
    if(/"(create|immersiveengineering|silentgear|tacz):/.test(JSON.stringify(raw)))mentions.push(file);
  }
  return {nonBlockTables:files.length,directNamespaceMentions:mentions};
}

function inspectSites(jar,dir) {
  const files=jar.names.filter(n=>n.startsWith('data/dungeons_arise/structures/'+dir+'/') && n.endsWith('.nbt')).sort();
  const samples=files.map(n=>readNbt(jar.read(n)));
  assert.deepEqual(inventory(samples),evidence.templates[dir],dir);
  const byTable={};
  for(const sample of samples)for(const b of sample.blocks) {
    const name=sample.palette[b.state].Name, table=b.nbt?.LootTable;
    if(!table || !['minecraft:chest','minecraft:barrel'].includes(name))continue;
    assert(!b.nbt.Items?.length,'Preset container');
    const [ns,id]=table.split(':');
    assert(jar.names.includes('data/'+ns+'/loot_tables/'+id+'.json'),table);
    const row=byTable[table]??={chest:0,barrel:0};
    row[name.slice(10)]++;
  }
  return {templates:files.length,byTable};
}

function audit(mods,instance) {
  const wda=open(mods,'DungeonsArise-'),dd=open(mods,'dimdoors-');
  const jars={create:open(mods,'create-'),immersiveengineering:open(mods,'ImmersiveEngineering-')};
  const ie=jars.immersiveengineering;
  const models=[...new Set(pilot.tiers.flat().map(o=>o.item))].sort();
  for(const item of models) {
    const [ns,id]=item.split(':');
    assert(tech.has(ns) && jars[ns].names.includes('assets/'+ns+'/models/item/'+id+'.json'),item);
  }
  const maps=Object.fromEntries(Object.keys(pilot.limits).map(key=>[key,inspectSites(wda,key.split(':')[1])]));
  const paths=ie.names.filter(n=>/^data\/immersiveengineering\/loot_tables\/(chests|entities|gameplay)\/.*\.json$/.test(n)).sort();
  const ext=Object.keys(city.resources).filter(n=>n.includes('city_wrappers/')).length;
  const lostCities=wrappers(city.resources,instance);
  assert.equal(ext,lostCities.unique);
  return {schema:1,wda:directTables(wda),dimdoors:directTables(dd),maps,models,
    create:directTables(jars.create),ieSourcePaths:paths,lostCities};
}

if(require.main===module) {
  const mods=process.env.MOZU_MODS;
  assert(mods,'Set MOZU_MODS to the pinned mods directory');
  const result=audit(mods,process.argv.includes('--check-instance')?path.dirname(mods):null);
  if(process.argv.includes('--write'))fs.writeFileSync(output,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(output,'utf8')));
  console.log('Verified '+result.models.length+' material models, '+result.lostCities.unique+' city wrappers and '+Object.keys(result.maps).length+' map sets');
}
module.exports={wrappers,supplies,directTables};
