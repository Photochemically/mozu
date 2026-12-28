'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const {channels,audit,plans,paths,limboPath,ticket}=require('./relic-forging.cjs');
const lootTables=new Map(),src=require('./economy.cjs').sources({lootTables}),built=assemble();
const read=p=>JSON.parse(built.files.get(p).content);
test('both features are independently removable and retain existing data, textures and every prior route',()=>{
  const old=require('../../outputs/联动试用版-v0.23.0/文件清单.json').files;
  for(const relic_forging of [true,false])for(const limbo_trial of [true,false]){
    const now=assemble({...config,modules:{...config.modules,relic_forging,limbo_trial}});
    const wanted=old.map(r=>r.path).concat(relic_forging?paths:[],limbo_trial?[limboPath]:[]);
    assert.deepEqual([...now.files.keys()].sort(),wanted.sort());
    for(const row of old)if(row.path.includes('/data/')||row.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(now.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  }
});
test('all sixteen bills retain every ingot, separate identical loot from crafted substitutes and leave maintenance payable',()=>{
  assert.equal(src.archives,27);
  const rows=audit(built,src),all=plans(rows);
  assert.equal(new Set(all.map(p=>JSON.stringify(p.craft))).size,16);
  assert.deepEqual(all.map(p=>p.consumed.length).sort(),[0,1,1,1,1,2,2,2,2,2,2,3,3,3,3,4]);
  for(const p of all){
    assert.equal(p.ingots,24);
    assert.equal(new Set([...p.craft,...p.consumed]).size,4);
  }
  assert.equal(all.at(-1).unit36,900);
  const repair=read('kubejs/data/expedition/expedition_exchange/relics.json').sets.find(s=>s.family==='enigmaticlegacy:etherium');
  assert.equal(repair.material,all[0].craft[0]);
  assert.equal(repair.percent,10);
});
test('pinned alternatives cannot quietly become free, accept graded goods, lose conditions or add a second output',()=>{
  const patch=(key,obj)=>({...built,files:new Map(built.files).set(key,{content:Buffer.from(JSON.stringify(obj))})});
  for(const path of paths){
    for(const mutate of [r=>delete r.conditions,r=>r.key.Y.pop(),r=>delete r.key.Y[0].type,
      r=>r.key.Y[1].item='minecraft:iron_ingot',r=>r.pattern=r.pattern.map(s=>s.replace('Y',' ')),r=>r.result.count=2]){
      const r=read(path);mutate(r);
      assert.throws(()=>audit(patch(path,r),src));
    }
    assert.throws(()=>audit(patch('kubejs/data/example/recipes/bypass.json',{results:[{item:read(path).result.item}]}),src),/other recipe outputs/);
  }
});
test('world event offers partial industrial inputs only, and no new loot or spawning override',()=>{
  assert.deepEqual(read(limboPath),ticket);
  const data=src.read('data/dimdoors/recipes/tesselating/rift_pearl.json');
  assert.deepEqual(data.result,{item:ticket.offering});
  assert.equal(data.key.X.item,'dimdoors:stable_fabric');
  assert.equal(data.key.O.item,'minecraft:ender_pearl');
  const rows=audit(built,src);
  for(const reward of [ticket.steel,ticket.mechanisms]){
    assert.equal(rows.filter(r=>r.material===reward.item).length,1);
    assert(!reward.item.includes('etherium'));
  }
  const mod=require('./modules/limbo_trial.json');
  assert.deepEqual(Object.keys(mod.resources),[limboPath]);
});

test('end pool draws are conditional, and industrial speed never multiplies etherium',()=>{
  const report=channels(built,src,lootTables);
  assert.deepEqual(report.oneSet,{ore:24,furnaceTicks:9600,arcRecipeTicks:4800,arcRecipeEnergy:2457600});
  assert.deepEqual(report.rawUnit36,[360,432]);
  assert.equal(report.orders,30);assert.equal(report.milestoneOptions,8);
  assert.equal(report.conditionalEndPool.voidPearl,1/140);
  assert(Math.abs(report.conditionalEndPool.eyeAtLeastOnce-0.0725027)<1e-7);
  assert(Math.abs(report.conditionalEndPool.expectedOre-135/407)<1e-7);
  assert.equal(report.staticLootTablesScanned,2597);
});
test('detect direct sales, newly injected static loot and duplicated smelting',()=>{
  const path='kubejs/data/expedition/expedition_exchange/careers.json';
  const table=read(path);table.orders[0].result.item='enigmaticlegacy:ender_ring';
  assert.throws(()=>channels({...built,files:new Map(built.files).set(path,{content:JSON.stringify(table)})},src,lootTables),/shortcut/);
  const bad=new Map(lootTables).set('example','{"entries":[{"name":"enigmaticlegacy:etherium_chestplate"}]}');
  assert.throws(()=>channels(built,src,bad),/static loot/);
  const arc=structuredClone(built.recipes.etherium_arc);arc.results[0].count=2;
  assert.throws(()=>channels({...built,recipes:{etherium_arc:arc}},src,lootTables));
});
