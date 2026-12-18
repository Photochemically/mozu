'use strict';
const assert=require('node:assert/strict');
const {openJar,openMc}=require('../loot-valuation/sources.cjs');
const {tagInputs,resolve,prepare}=require('../loot-valuation/building/tags.cjs');
const {effectiveTables}=require('../external-loot-review/sources.cjs');
const {build}=require('../loot-valuation/build-injections.cjs');
const {tables:graphOf,containers}=require('../silent-gear-review/source-paths.cjs');
const {catalogFacts}=require('../enigmatic-loot-review/audit-enigmatic-loot.cjs');
const evidence=require('../enigmatic-loot-review/enigmatic-loot-review.json');
const {analyzeTable}=require('../loot-valuation/loot-table.cjs');
const {policy,classify}=require('./budget.cjs');
const dictionary=require('../loot-valuation/values.json').items;
const sorted=xs=>[...new Set(xs)].sort();
const round=x=>Number(x.toFixed(8));
const end='minecraft:chests/end_city_treasure', dust='enigmaticlegacy:astral_dust';

// Only this pinned iron axe has two extra attribute operations. Preserve the identity,
// never pretend to know the value of its modifiers or remove conditions/counts.
function prepareAxe(map) {
  const key='dungeons_arise:chests/illager_fort/illager_fort_treasure';
  const table=map.get(key);
  let count=0;
  const pools=table.pools.map(p=>({...p,entries:p.entries.map(e=>{
    if (!e.functions?.some(f=>f.function==='minecraft:set_attributes')) return e;
    assert.equal(e.name,'minecraft:iron_axe');
    assert.equal(e.type,'minecraft:item');
    assert.deepEqual(e.functions.map(f=>f.modifiers?.[0]?.attribute),
      ['minecraft:generic.knockback_resistance','minecraft:generic.attack_damage']);
    assert(e.functions.every(f=>f.function==='minecraft:set_attributes' && !f.conditions && f.modifiers.length===1));
    count++;
    return {...e,functions:[],flags:['set_attributes']};
  })}));
  assert.equal(count,1);
  return new Map(map).set(key,{...table,pools});
}
function inputs() {
  const injections=build();
  assert.deepEqual(injections,require('../loot-valuation/injections.json'));
  const base=prepareAxe(effectiveTables(injections)),tags=tagInputs();
  return [false,true].map(optional=>prepare(base,resolve(tags,optional),{allWda:true}));
}

// Enumerate even templates with no EL injection. Group by directory only, not by
// assumed spawn probability. The actual layouts are a separate, stronger data set.
function scanTemplates(roots) {
  const catalog=catalogFacts();
  assert.deepEqual(catalog,evidence.wda.catalog);
  const wda=openJar('DungeonsArise-'), mc=openMc();
  assert.equal(wda.sha256,evidence.sha256.wda);
  assert.equal(openJar('dimdoors-').sha256,evidence.sha256.dimdoors);
  const targets=[...roots,...mc.names.filter(n=>n.startsWith('data/minecraft/loot_tables/chests/') && n.endsWith('.json'))
    .map(n=>'minecraft:'+n.slice('data/minecraft/loot_tables/'.length,-5))];
  const graph=graphOf(wda,mc,targets);
  const refs=containers(wda,graph,[],catalog);
  assert.equal(refs.templates,evidence.wda.crossReference.templates);
  assert.deepEqual(refs.unresolved,evidence.wda.crossReference.unresolved);
  const byTarget=new Map(catalog.entries.map(e=>[e.target,new Set()]));
  for (const [file,counts] of Object.entries(refs.matchedTemplates)) {
    const t='dungeons_arise:'+file.split('/')[0];
    for (const id of Object.keys(counts)) byTarget.get(t).add(id);
  }
  return {catalog,byTarget,templates:refs.templates,missing:Object.keys(refs.unresolved).length,
    referencedGaps:refs.catalogGaps};
}

function inspect(tables,id) {
  const r=analyzeTable(tables,id);
  assert(r.complete,id+' '+r.warnings.join(', '));
  return r.items;
}
function candidates() {
  const restricted=Object.keys(dictionary).filter(id=>dictionary[id].restricted);
  assert.deepEqual(restricted.sort(),[...policy.growth,...policy.artifact].sort());
  return [...restricted,...policy.gear,...policy.apex,...Object.keys(policy.convertibleSources),
    'minecraft:diamond_block','minecraft:emerald_block'];
}

// Reconstruct origins without treating a child hit rate as an unconditional chance.
// Each root probability is measured through the full roll tree, exactly once.
function trace(tables,root,items) {
  const r=analyzeTable(tables,root,{traceOrigins:true});
  assert(r.complete,root+' '+r.warnings.join(', '));
  return Object.fromEntries(items.filter(k=>r.items.has(k)).map(k=>{
    const row=r.items.get(k);
    assert(row.sources.size && Math.abs([...row.sources.values()].reduce((a,b)=>a+b,0)-row.expected)<1e-8);
    return [k,{chance:round(row.atLeastOnce),origins:sorted(row.sources.keys())}];
  }));
}

function recipes() {
  const a=require('../../integration/build.cjs').assemble();
  const fiber='kubejs:expedition_astral_fiber',thread='kubejs:expedition_steelwoven_fiber';
  const checks=[];
  for (const [prefix,item,inputs] of [
    ['astral_fiber',fiber,[dust,'dimdoors:stable_fabric','dimdoors:stable_fabric']],
    ['steelwoven_fiber',thread,[fiber,fiber,'#forge:plates/steel']]]) {
    for (const mode of ['weaving','mixing']) {
      const key=prefix+'_'+mode,r=a.recipes[key],mix=mode==='mixing';
      assert.equal(r.type,mix?'create:mixing':'dimdoors:shaped_tesselating');
      if (mix) assert.equal(r.heatRequirement,'heated');
      const ingredients=mix?r.ingredients:[...r.pattern.join('')].map(ch=>r.key[ch]);
      assert.deepEqual(ingredients.map(x=>x.item??'#'+x.tag).sort(),inputs.slice().sort());
      assert.deepEqual(mix?r.results:[r.result],[{item,count:2}]);
      checks.push(key);
    }
  }
  return {checked:checks,oneBatch:{requires:{[dust]:1,'dimdoors:stable_fabric':2,'#forge:plates/steel':1},
    intermediate:{[fiber]:2},output:{[thread]:2}}};
}
function report(tables,optional) {
  const roots=sorted([...tables.keys()].filter(k=>k.startsWith('dungeons_arise:chests/')));
  const {catalog,byTarget,templates,missing,referencedGaps}=scanTemplates(roots);
  const watch=candidates(),compared=[...roots,...[...byTarget.values()].flatMap(set=>[...set])];
  const perRoot={};
  const effects={};
  for (const id of sorted(compared)) {
    const hits=trace(tables,id,watch), other=inspect(optional,id);
    assert.deepEqual(watch.filter(k=>Object.hasOwn(hits,k)),watch.filter(k=>other.has(k)));
    for (const [k,v] of Object.entries(hits)) {
      const p=round(other.get(k).atLeastOnce);
      if (p!==v.chance) (effects[id]??={})[k]=p;
    }
    perRoot[id]=hits;
  }
  const groups=catalog.entries.map(e=>{
    const used=sorted(byTarget.get(e.target));
    const hits=sorted(used.flatMap(id=>Object.keys(perRoot[id])));
    assert(e.tiers.length===e.tierWeights.length);
    return {target:e.target,positiveTiers:e.tiers.filter((_,i)=>e.tierWeights[i]>0),roots:used,hits};
  });
  const routes=Object.fromEntries(watch.map(k=>{
    const entries=groups.filter(g=>g.hits.includes(k));
    return [k,{group:classify(k),wdaTables:roots.filter(id=>perRoot[id][k]).length,
      lowTierDirectories:entries.filter(g=>g.positiveTiers.some(t=>t<=2)).map(g=>g.target),
      paths:sorted(entries.flatMap(g=>g.roots)).filter(id=>perRoot[id][k])
        .map(id=>({table:id,...perRoot[id][k]}))}];
  }));
  const native={};
  for (const key of [...catalog.nativeTargets.map(k=>k.slice(9)),'dungeon/upwards_t_treasure']) {
    const meta=evidence.dimdoors.generators[key];
    native[key]={scope:key==='dungeon/upwards_t_treasure'?'gold':'catalog',
      tables:meta.refs.map(id=>({id,hits:trace(tables,id,watch)}))};
  }
  const repairs=evidence.wda.crossReference.repairs.map(r=>({from:r.original,to:r.substitute,
    hits:trace(tables,r.substitute,watch)}));
  const external=require('../external-loot-review/results.json');
  const root=external.lostCitiesHook.rows.filter(r=>r.target===end);
  assert.equal(root.length,1);
  const chance=inspect(tables,root[0].wrapper).get(dust).atLeastOnce;
  const city=external.cityProfiles.weighted.map(row=>{
    const viaEnd=chance*root[0].factor/row.totalWeight;
    for (const scenario of row.scenarios) assert(Math.abs(scenario.watch[dust]-viaEnd)<1e-6);
    return {profile:row.scenario,viaEnd:round(viaEnd)};
  });
  return {enabled:catalog.enabled,wdaChestTables:roots.length,templates,unresolvedNames:missing,
    referencedGaps,groups,routes,optionalChanceOverrides:effects,repairs,native,
    external:{direct:external.samples.filter(s=>s.role==='full').map(s=>({table:s.table,hits:trace(tables,s.table,watch)})),
      city:{wrapper:root[0].wrapper,child:end,item:dust,conditionalChance:round(chance),city}},
    crafts:recipes()};
}
module.exports={inputs,report,trace,candidates,prepareAxe};
