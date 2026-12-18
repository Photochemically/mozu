'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {execFileSync}=require('node:child_process');
const {aggregate,resolver,trial,evaluate,calculate,prices,requestExposure}=require('./estimate.cjs');
const {resolve,prepare}=require('./tags.cjs');
const saved=require('./observed.json'),fixtures=require('./layouts.json');
const {result,required,all}=calculate();
const scope=id=>'dungeons_arise:'+id;
const root='dungeons_arise:chests/';
const table=root+'monastery/monastery_barrels';
const item='minecraft:diamond_chestplate';
const roll=(chance=0.5)=>({pools:[{rolls:1,conditions:[{condition:'random_chance',chance}],entries:[{type:'item',name:item}]}]});

test('generated summaries match the locked originals, no double-counting of variants or tiers',()=>{
  assert.deepEqual(result,require('./results.json'));
  assert.equal(required.entries.length,42);
  assert.equal(Object.keys(required.perTable).length,21);
  assert.deepEqual(saved.counts,{notReady:2,unmatched:0,partial:10,verified:5});
  assert.equal(saved.layouts.length,2);
  assert.equal(saved.layouts.flatMap(x=>x.tiers).reduce((a,b)=>a+b),5);
  assert.equal(saved.excludedSites.noTable,28);
  assert.deepEqual(required.buildings.map(r=>r.layouts),[10,1,1,14,16]);
  assert.equal(new Set(fixtures.map(x=>x.structure+'#'+x.variant)).size,40);
});
test('all 19 phase one unit scores reproduce before applying the 99 supplemental prices',()=>{
  const old=require('../samples.json').samples;
  assert.equal(old.length,19);
  for(const row of result.samples){
    assert.equal(row.phase1,old.find(x=>x.id===row.id).knownValue);
    assert.equal(row.unpricedUnits,0);
  }
  assert.equal(result.scoring.additional,99);
  assert.deepEqual(required.unpriced,['silentgear:arrow']);
  assert.deepEqual(all.unpriced,require('./supplement.json').pending.slice().sort());
  const p=prices(require('./supplement.json'));
  assert.equal(9*p.get('minecraft:iron_nugget'),4);
  assert.throws(()=>prices({groups:[{items:['minecraft:iron_ingot'],value:1}]}));
});
test('three independent 50% tables give 87.5%, not 150%; a certain hit stays finite',()=>{
  const get=resolver(new Map([['a',roll()],['b',roll()],['c',roll(1)]]));
  assert.deepEqual(aggregate(get,{a:2,b:1}).risks[item],{atLeastOne:0.875,expectedUnits:1.5});
  assert.equal(aggregate(get,{c:5}).risks[item].atLeastOne,1);
  assert.throws(()=>aggregate(get,{a:-2}));
  assert.throws(()=>aggregate(get,{a:1,missing:1}),/Missing table/);
  assert.throws(()=>evaluate(get,{structure:scope('monastery'),tables:{a:1}}));
});
test('source attribution and root-only Apotheosis requests never multiply on subtable calls',()=>{
  const child=roll(1);child.pools[0].source='silentgear';
  const parent={pools:[{rolls:4,entries:[{type:'loot_table',name:'child'}]}]};
  const get=resolver(new Map([['root',parent],['child',child]]));
  const x=aggregate(get,{root:2});
  assert.equal(x.bySource.silentgear,x.known);
  assert.deepEqual(requestExposure(x.references),{equipment:0.6,gems:0.4});
  assert.equal(x.risks[item].expectedUnits,8);
});
test('conditional repairs change the possible total only once and only for the audited tower',()=>{
  for(const row of required.entries.filter(x=>x.origin==='rotationFixture')){
    const actual=fixtures.find(x=>x.structure===row.structure && x.variant===row.variant);
    const n=Object.values(actual.conditionalRepairs).reduce((a,b)=>a+b,0);
    assert.equal(row.base.references,Object.values(actual.tables).reduce((a,b)=>a+b,0));
    if(n){
      assert.equal(row.structure,scope('bandit_towers'));
      assert.equal(row.ifRepaired.references,row.base.references+n);
      assert(row.ifRepaired.known>row.base.known);
    }else assert.equal(row.ifRepaired,null);
  }
  const tower=required.buildings.find(x=>x.structure===scope('bandit_towers'));
  assert.deepEqual(tower.intact.references,[65,110]);
  assert.deepEqual(tower.withConditionalRepairs.references,[72,117]);
  assert.deepEqual(tower.intact.atLeastOne[item],[0.809337,0.947462]);
});
test('tier gates and exclusive pilot draw caps follow the actual eligible table count',()=>{
  const monastery=scope('monastery'),map=root+'monastery/monastery_map';
  assert(trial(monastery,{[map]:8}).byTier.every(x=>x.signed===0));
  assert(trial(monastery,{[table]:1,[map]:8}).byTier.every(x=>x.signed===1));
  const real=required.buildings.find(x=>x.structure===scope('thornborn_towers'));
  assert.deepEqual(real.tech.map(x=>x.draws[0]),[1,2,2,3,3]);
  assert.deepEqual(real.tech[4].highGroup,[0.699237,0.699237]);
  assert.deepEqual(real.tech[3].highGroup,[0.318528,0.318528]);
  assert.deepEqual(required.entries.find(x=>x.structure===scope('merchant_campsite')).tech.eligible,7);
});
test('pinned Forge expanded tags emit a single stack directly, bypassing the parent function',()=>{
  const jar=process.env.MOZU_NAMED_FORGE_JAR || path.resolve(__dirname,
    '../../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10_mapped_official_1.20.1/forge-1.20.1-47.4.10_mapped_official_1.20.1.jar');
  assert(fs.existsSync(jar),'Set MOZU_NAMED_FORGE_JAR to the Gradle Forge mapped 47.4.10 JAR');
  const cls='net.minecraft.world.level.storage.loot.entries.TagEntry';
  const api=execFileSync('javap',['-J-Duser.language=en','-p','-c','-classpath',jar,cls,cls+'$1'],{encoding:'utf8'});
  assert(/expandTag\([\s\S]*?getTagOrEmpty[\s\S]*?new\s+.*TagEntry\$1/.test(api));
  const method=api.slice(api.lastIndexOf('public void createItemStack('));
  assert(method.includes('ItemStack."<init>":(Lnet/minecraft/core/Holder;)V') && method.includes('Consumer.accept'));
  assert(!method.includes('LootItemFunction'));
});
test('expanded tag members compete at full weight, unrecognized functions and cycles fail closed',()=>{
  const a={type:'minecraft:tag',expand:true,name:'a',weight:2,functions:[{function:'minecraft:set_count',count:10}]};
  const pool={rolls:1,entries:[a,{type:'item',name:item,weight:1}]};
  const get=()=>resolver(prepare(new Map([[table,{pools:[pool]}]]),new Map([['a',['x','y']]])))(table);
  assert.equal(get().get('x').expected,0.4);
  assert.equal(get().get(item).atLeastOnce,0.2);
  a.functions[0].function='minecraft:explosion_decay';
  assert.throws(get);
  assert.throws(()=>resolve(new Map([['minecraft:x',['#minecraft:x']]]),false),/cyclic/);
});
test('optional arrows exposed as two scenarios, no effect on other buildings',()=>{
  assert.equal(required.tagSizes['minecraft:arrows'],4);
  assert.equal(all.tagSizes['minecraft:arrows'],9);
  assert.equal(required.tagSizes['minecraft:fishes'],6);
  assert.equal(all.tagSizes['minecraft:music_discs'],21);
  assert.deepEqual(Object.keys(result.conditionalTables).map(k=>k.split('_').at(-1)),['cells','treasure']);
  for(const row of required.buildings.filter(b=>b.structure!==scope('plague_asylum')))
    assert.deepEqual(row,all.buildings.find(b=>b.structure===row.structure));
});
