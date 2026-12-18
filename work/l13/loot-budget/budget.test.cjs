'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {measure,building,anyHit,maxKeep,plan,classifier,policy,classify,odds}=require('./budget.cjs');
const {trace}=require('./stages.cjs');
const {spread}=require('./spread.cjs');
const {readPrice,additional,calculate,encode,pilotPreview}=require('./analyze.cjs');
const expected=require('./results.json');
const stack=(id,count=1)=>({id,count});
const gear='minecraft:diamond_chestplate',sword='minecraft:diamond_sword',iron='minecraft:iron_ingot';
const dust='enigmaticlegacy:astral_dust',ingot='minecraft:netherite_ingot';
const item=name=>({type:'minecraft:item',name});
const scope=tier=>({kind:'exploration',tier,size:'M',fresh:true});
const make=(items,n=1)=>building(measure(new Map([['box',{pools:items.map(id=>({rolls:1,entries:[item(id)]}))}]]),
  readPrice),{box:n});
const close=(a,b)=>assert(Math.abs(a-b)<1e-9,a+' != '+b);
const find=(name,repair=false)=>expected.scenarios[0].buildings.find(b=>
  b.structure==='dungeons_arise:'+name && b.conditionalRepairs===repair);
const evidence=expected.stageEvidence;

test('same roll alternatives and repeated draws use one class probability',()=>{
  const t=new Map([['root',{pools:[{rolls:2,entries:[item(gear),item(sword),{type:'empty',weight:2}]}]}]]);
  const m=measure(t,readPrice)('root');
  close(m.hit.gear,0.75);
  close(m.items.get(gear).atLeastOnce,0.4375);
  close(m.points.gear,18);
  close(anyHit([{n:2,hit:m.hit}],'gear'),0.9375);
});

test('only active nested group entries receive an origin, parent and child odds both count',()=>{
  const t=new Map([
    ['root',{pools:[{rolls:1,entries:[{type:'loot_table',name:'child'},{type:'empty',weight:3}]}]}],
    ['child',{pools:[{rolls:1,source:'mod',entries:[{type:'group',children:[item(dust),{type:'empty'}]}]},
      {rolls:1,source:'dead',entries:[{...item(dust),weight:0}]}]}]
  ]);
  assert.deepEqual(trace(t,'root',[dust])[dust],{chance:0.125,origins:['root > child > mod']});
  t.delete('child');
  assert.throws(()=>measure(t,readPrice)('root'),/Missing table/);
});

test('class schedules cannot silently overlap, demote growth floors or absorb ordinary utility',()=>{
  for (const change of [p=>p.bulk.push(gear),p=>p.gear.push('minecraft:map'),
    p=>p.anyHitCeiling.growth[1]=0.01,p=>p.anyHitCeiling.gear[3]=2,p=>p.mainChestUpper[3]=1]) {
    const p=structuredClone(policy);change(p);
    assert.throws(()=>classifier(p));
  }
  assert.equal(classify('minecraft:bread'),'other');
});

test('only fresh managed ordinary instances use the resolved tier',()=>{
  const input=make([dust,ingot,gear,iron,'minecraft:map'],4);
  for(const kind of ['gold','personal','public','external','unknown'])
    assert.equal(plan(input,{...scope(2),kind}),null);
  assert.equal(plan(input,{...scope(2),fresh:false}),null);
  for (const tier of [0,6,2.5,undefined]) assert.throws(()=>plan(input,scope(tier)));
  assert.throws(()=>plan(input,{...scope(2),size:'?'}));
  for (const tier of [1,2,3,4,5]) {
    const row=plan(input,scope(tier));
    assert.equal(row.other,4);
    for(const k of ['growth','apex']) {
      if (tier<=2) assert.equal(row.keep[k],0);
      else assert(row.after[k]>0);
    }
    if (tier>=3) assert.equal(row.headroom,null);
  }
});

test('more containers do not raise the budget or evade a building-wide cap',()=>{
  const small=plan(make([gear,iron]),scope(3));
  const big=plan(make([gear,iron],400),scope(3));
  assert.equal(small.cap,big.cap);
  assert(big.keep.gear<small.keep.gear);
  close(big.after.gear,0.20);
  assert(big.retained<=big.cap);
  assert.equal(maxKeep([{n:1,hit:{gear:0}}],'gear',0.5),1);
  assert.equal(anyHit([{n:10,hit:{gear:1}}],'gear'),1);
  assert.throws(()=>anyHit([{n:1,hit:{gear:2}}],'gear'));
  assert.throws(()=>building(()=>null,{box:-2}));
});

test('additional costs share one envelope and never mint rewards or erase an overrun',()=>{
  const row=make([iron,gear],100);
  const p=plan(row,scope(2),{gem:10,extraGear:5,affixGain:4,boss:5,tech:8});
  close(p.charged,32);
  close(p.retained+p.charged,p.cap);
  const over=plan(row,scope(1),{tech:60});
  close(over.overrun,15);close(over.retained,0);
  for(const bad of [{gem:NaN},{tech:-1},{unknown:0}])assert.throws(()=>plan(row,scope(1),bad));
  assert.equal(plan(make(['minecraft:map']),scope(5)).retained,0);
});

test('bulk allocation retains a unit in the most original sites first and leaves other slots alone',()=>{
  const map={id:'minecraft:map',count:1,nbt:{display:'guide'}};
  const sites=[{key:'A',stacks:[stack(iron,64),map]},{key:'B',stacks:[stack(iron,64)]},
    {key:'C',stacks:[stack('minecraft:gold_ingot',64)]}];
  const original=structuredClone(sites);
  const s=spread(sites,12,readPrice,'fixture');
  assert.equal(s.touched,2);assert.equal(s.spent,12);
  assert.deepEqual(s.sites.find(r=>r.key==='A').slots[1],map);
  assert.deepEqual(s,spread([...sites].reverse(),12,readPrice,'fixture'));
  assert.deepEqual(sites,original);
  const all=spread(sites,14,readPrice,'fixture');
  assert.equal(all.touched,3);
  assert(all.sites.every(r=>r.slots[0].count===1));
});

test('ninths of ingots remain chargeable and unsupported stacks cannot be free',()=>{
  const single=(id,count)=>[{key:'a',stacks:[stack(id,count)]}];
  const r=spread(single('minecraft:iron_nugget',12),4,readPrice,'k');
  close(r.spent,4);assert.equal(r.sites[0].slots[0].count,9);
  assert.throws(()=>spread(single('minecraft:iron_block',1),9,readPrice,'k'));
  assert.throws(()=>spread(single(iron,65),4,readPrice,'k'));
  assert.throws(()=>spread([...single(iron,1),...single(iron,1)],10,readPrice,'k'));
});

test('price preview rejects conflicts and leaves the 257-entry baseline unchanged',()=>{
  const spec=(id,value)=>({schema:1,items:{[id]:{value,reason:'fixture',sources:['test']}}});
  assert.equal(additional(spec(ingot,70))(ingot),70);
  assert.equal(additional(spec(ingot,null))(ingot),undefined);
  assert.equal(readPrice(ingot),undefined);
  assert.throws(()=>additional(spec(iron,12)));
  assert.throws(()=>additional(spec(ingot,0)));
});

test('all pinned inputs reproduce the offline report including nested paths and overlay scenarios',()=>{
  const result=calculate();
  assert.deepEqual(result,expected);
  assert.deepEqual(JSON.parse(encode(result)),expected);
  assert.equal(result.layoutCount,43);
  assert.equal(evidence.wdaChestTables,130);
  assert.equal(evidence.templates,819);
  assert.equal(evidence.groups.length,29);
  assert.equal(evidence.enabled,false);
});

test('a child table, directory match and per-building observation remain distinct',()=>{
  const steel=evidence.routes['silentgear:crimson_steel_ingot'];
  assert.equal(steel.wdaTables,15);
  assert.deepEqual(steel.lowTierDirectories,['dungeons_arise:plague_asylum']);
  assert.match(steel.paths[0].origins[0],/potions > minecraft:chests\/nether_bridge > silentgear/);
  assert.equal(find('plague_asylum').before.growth[0],0);
  assert.deepEqual(find('plague_asylum').tiers[1].after.growth,[0,0]);
  assert(find('plague_asylum').tiers[2].after.growth[1]>0);
  assert.deepEqual(evidence.routes['minecraft:totem_of_undying'].lowTierDirectories,[]);
  assert.equal(evidence.native['dungeon/upwards_t_treasure'].scope,'gold');
});

test('ordinary city wrapper reaches dust without directly granting processed fibers',()=>{
  const city=evidence.external.city;
  assert.equal(evidence.routes[dust].wdaTables,0);
  assert.equal(city.city[0].profile,'ordinary');
  assert(Math.abs(city.city[0].viaEnd-city.conditionalChance/62)<1e-8);
  assert.equal(evidence.crafts.checked.length,4);
  assert.equal(evidence.crafts.oneBatch.requires['#forge:plates/steel'],1);
  for (const id of Object.keys(evidence.crafts.oneBatch.output))assert.equal(evidence.routes[id].wdaTables,0);
});

test('palace ordinary and elite storage jointly expose netherite',()=>{
  const p=find('shiraz_palace'),id='minecraft:netherite_chestplate';
  assert.equal(p.layouts,1);
  assert.deepEqual(p.references,[122,122]);
  const chances=evidence.routes[id].paths;
  assert.equal(chances.length,2);
  const miss=(suffix,n)=>(1-chances.find(x=>x.table.endsWith(suffix)).chance)**n;
  assert(Math.abs(p.individual[id][0]-(1-miss('_elite',7)*miss('_normal',6)))<1e-7);
  assert(p.individual[id][0]>0.97 && p.pending.includes(id));
  assert(p.tiers[4].missingManagedPrices.includes(id));
  assert.equal(p.tiers[1].after.apex[1],0);
});

test('every layout passes all five projections, no double-add of replacements or optional members',()=>{
  assert.deepEqual(find('bandit_towers',true).references,[72,117]);
  assert.deepEqual(find('bandit_towers').references,[65,110]);
  assert.equal(find('bandit_towers').tiers[0].oneIronPerSiteStress[1],11);
  assert.deepEqual(expected.scenarios[1].buildings.map(b=>b.structure),['dungeons_arise:plague_asylum','dungeons_arise:shiraz_palace']);
  for(const sc of expected.scenarios) for(const b of sc.buildings){
    assert.equal(b.tiers.length,5);
    for(const t of b.tiers) {
      for(const k of odds)assert(t.after[k][1]<=policy.anyHitCeiling[k][t.tier-1]+1e-8);
      assert(t.knownRetained[1]<=t.cap+1e-8);
      assert(t.withPilotKnownIncludingTech[1]<=t.cap+1e-8);
    }
  }
});

test('IV pilot preview corrects the two-draw inversion without increasing high-group odds',()=>{
  const p=pilotPreview(),third=find('monastery').tiers[2].techIfAllSigned[0];
  assert(p.original[1].expectedSignedValue<third);
  assert(p.proposed[1].expectedSignedValue>third);
  assert(p.proposed[1].expectedSignedValue<find('monastery').tiers[4].techIfAllSigned[0]);
  assert.equal(p.proposed[1].highGroupChance,0.2256);
  assert.deepEqual(p,expected.pilotPreview);
});
