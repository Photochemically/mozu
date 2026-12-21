'use strict';
const assert=require('node:assert/strict'),test=require('node:test');
const {generate,single,file}=require('./rewards.cjs');
const {summary,transition}=require('./side.cjs');
const {tables}=require(file);
test('all pinned side tables and weighted numerators reproduce the shipped input',()=>{
  assert.deepEqual(generate(),require(file));
  const a=Object.values(tables).filter(t=>t.kind==='brush');
  assert.equal(a.length,6);assert(a.every(t=>!t.unknownWeight));
  assert.equal(Object.values(tables).filter(t=>t.kind==='gift').length,5);
  assert.equal(Object.values(tables).filter(t=>t.kind==='award').length,3);
  assert.equal(tables['apotheosis:entity/treasure_goblin'].total,undefined);
  const well=tables['minecraft:archaeology/desert_well'];
  assert.equal(well.known36/well.total/36,2.46875);
  assert.equal(well.entries['minecraft:brewer_pottery_sherd'].weight,2);
  const orphan=single({pools:[{entries:[{type:'item',name:'test:new_item'}],rolls:1}]});
  assert.equal(orphan.unknownWeight,1);assert.equal(orphan.entries['test:new_item'].unit36,null);
  assert.throws(()=>single({pools:[{entries:[{type:'item',name:'test:x',functions:[{function:'other'}]}],rolls:1}]}));
});
const egg={stage:'SELECTED',root:'minecraft:archaeology/ocean_ruin_warm',
  items:[{item:'minecraft:sniffer_egg',count:1,unit36:432}],known36:432,unknown:0};
const event={stage:'GENERATED',root:'apotheosis:entity/treasure_goblin',
  items:[{item:'apotheosis:gem',count:1,dynamic:true,unit36:324},{item:'other:new',count:3}],known36:324,unknown:3};
const run=(...samples)=>({host:'minecraft:overworld',filter:'all',sideRewards:{samples,skipped:0}});
test('selection and actual drop remain separate, failed spawn is never counted as a success',()=>{
  const f=run(egg,event),g=run(egg,event,{...egg,parent:1,stage:'REJECTED'});
  transition(f,g);assert.throws(()=>transition(g,f));assert.equal(summary(f).pending,1);
  const r=summary(g);assert.equal(r.rejected,1);assert.equal(r.spawned,0);assert.equal(r.pending,0);
  assert.equal(r.byRoot[event.root].GENERATED.known36,324);
  assert.equal(r.unknownItems['other:new'],3);
  const changed=run(egg,{...egg,stage:'SPAWNED',parent:1,items:[{item:'test:changed',count:1}],known36:0,unknown:1});
  assert.equal(summary(changed).altered,1);assert.equal(summary(changed).spawned,1);
});
test('no duplicate result, out of scope samples, secrets, counterfeit prices or invented units',()=>{
  const drop={...egg,parent:1,stage:'SPAWNED'};
  for(const f of [run(drop),run(egg,drop,drop),run(event,drop),run({...egg,known36:0}),
        run({...egg,stage:'GENERATED'}),run({...event,unknown:0}),run({...egg,nonce:'hidden'}),
        run({...egg,items:[{...egg.items[0],unit36:433}],known36:433}),run(...Array(257).fill(event)),
        {...run(egg),host:'minecraft:the_nether'},{...run(egg),filter:'desert'},{...run(event),filter:'room'}])
    assert.throws(()=>summary(f));
});

test('starter package follows all seven pools, detects changed output and has no gear-test roots',()=>{
  const root='silentgear:starter_blueprints',t=tables[root];
  assert.equal(t.pools,7);assert.equal(Object.keys(t.entries).length,10);
  const groups=new Map();
  for(const [item,l] of Object.entries(t.entries)){
    assert(l.unit36>0);
    groups.set(l.pool,{item,count:1,unit36:l.unit36});
  }
  assert.equal(groups.size,7);
  const items=[...groups.values()];
  const sample=()=>({root,stage:'GENERATED',items,unknown:0,known36:items.reduce((a,i)=>a+i.unit36,0)});
  const normal=summary(run(sample())).byRoot[root];
  assert(normal.baseMean36>0&&!normal.packageChanges);
  items.pop();assert.equal(summary(run(sample())).byRoot[root].packageChanges,1);
  assert(!Object.keys(tables).some(k=>k.startsWith('silentgear:random_gear/')||k.startsWith('silentgear:test')));
});
test('locked gift and advancement callers distinguish possible from direct references',()=>{
  const {openJar}=require('../../loot-valuation/sources.cjs');
  const ie=openJar('ImmersiveEngineering-'),apo=openJar('Apotheosis-');
  const links={};
  for(const jar of [ie,apo])for(const name of jar.names.filter(n=>/^data\/[a-z_]+\/advancements\/.+\.json$/.test(n)))
    for(const root of JSON.parse(jar.read(name)).rewards?.loot||[])links[root]=(links[root]||0)+1;
  assert.deepEqual(links,{'immersiveengineering:advancements/shader_rare':6,
    'immersiveengineering:advancements/shader_masterwork':6,'apotheosis:book':1});
  const village=ie.read('blusunrize/immersiveengineering/common/world/Villages.class').toString('latin1');
  assert(village.includes('HeroGiftsTaskAccess'));
  for(const [id,t] of Object.entries(tables))if(t.kind==='gift')assert(village.includes(id.split(':')[1]));
  const sg=openJar('silent-gear'),sl=openJar('silent-lib');
  assert(sg.read('net/silentchaos512/gear/setup/SgItems.class').includes('starter_blueprints'));
  assert(sg.read('net/silentchaos512/gear/item/BlueprintPackageItem.class').includes('LootContainerItem'));
  assert(sl.read('net/silentchaos512/lib/item/LootContainerItem.class').includes('LootUtils'));
  assert(sl.read('net/silentchaos512/lib/util/LootUtils.class').includes('m_287195_'));
});
