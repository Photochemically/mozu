'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {derive,file,known}=require('./derive.cjs');
const {cases,hints,offer}=require('./replay.cjs');
const {encode}=require('../analyze.cjs');
const v=require(file),base=require(require('../settlement/derive.cjs').target);
const result=require('./results.json');
const mc=name=>'minecraft:'+name;
const item=k=>v.items[mc(k)]??base.items[mc(k)];

test('regenerate directory bindings, repaired roots, item rates, supplier costs and probabilities from pinned inputs',()=>{
  const fresh=derive();
  assert.deepEqual(fresh,v);
  assert.equal(encode(fresh),fs.readFileSync(file,'utf8').replaceAll('\r',''));
  assert.equal(Object.keys(v.items).length,63);
  assert.equal(Object.keys(v.bonuses).length,14);
  assert.equal(Object.keys(v.tables).length,75);
  assert.equal(Object.keys(v.targets).length,25);
  assert.equal(Object.values(v.targets).filter(t=>t.size===null).length,18);
});
test('extension is disjoint from both historical scopes and covers all observed roots exactly once',()=>{
  const names=Object.keys(v.targets);
  const roots=Object.values(v.targets).flatMap(t=>t.roots);
  assert.equal(new Set([...roots,...Object.keys(base.tables)]).size,89);
  assert.equal(new Set([...names,...known,...v.skipped]).size,29);
  assert.deepEqual(roots.sort(),Object.keys(v.tables).sort());
  assert(!Object.keys(v.items).some(k=>base.items[k]));
  assert.deepEqual(v.skipped,['dungeons_arise:coliseum','dungeons_arise:wishing_well']);
  assert.equal(v.tables['dungeons_arise:chests/mines_treasure_big'].priority,true);
  assert(!v.tables['dungeons_arise:chests/illager_fortress_small']);
});
test('material compression, dismantling and guarded identities conserve explicit costs',()=>{
  for(const [block,single] of [['diamond_block','diamond'],['netherite_block','netherite_ingot'],
    ['raw_iron_block','iron_ingot'],['redstone_block','redstone']])
    assert.equal(item(block).cost,9*item(single).cost);
  assert.equal(item('netherite_hoe').cost,36*60.5);
  assert.equal(item('netherite_leggings').salvage,7);
  assert.equal(item('gold_nugget').cost,24);
  assert.equal(v.restricted.length,21);
  for(const id of v.restricted)assert(['growth','apex'].includes((v.items[id]??base.items[id]).group));
  assert(v.injectionOnly.includes(mc('totem_of_undying')));
  assert(!v.injectionOnly.includes(mc('netherite_scrap')));
  for(const id of ['map','filled_map','bread'])assert.equal(item(id),undefined);
});
test('only an external development pack opts in and its share agrees with both older modes',()=>{
  const cfg=require('./pilot-pack/data/expedition_bridge/expedition_tech/tiers.json');
  assert.deepEqual(cfg,require('../settlement/pilot-pack/data/expedition_bridge/expedition_tech/settlement.json'));
  assert.deepEqual(cfg,require('../first-open/pilot-pack/data/expedition_bridge/expedition_tech/gems.json'));
  assert(!fs.existsSync(path.resolve(__dirname,'../../bridge/src/main/resources/data/expedition_bridge/expedition_tech/tiers.json')));
});
test('unmeasured containers and layouts stay separate and all 75 roots have a draw',()=>{
  const list=cases();
  assert.equal(list.filter(x=>x.kind==='layout').length,32);
  assert.equal(list.filter(x=>x.kind==='probe').length,22);
  assert.deepEqual([...new Set(list.flatMap(x=>Object.keys(x.counts)))].sort(),Object.keys(v.tables).sort());
  for(const {kind,counts} of list)if(kind==='probe')assert(Object.values(counts).every(n=>n===1));
  assert(list.some(x=>x.target==='dungeons_arise:merchant_campsite' && x.kind==='layout'));
  assert(list.some(x=>x.target==='dungeons_arise:merchant_campsite' && x.kind==='probe'));
});
test('pressure proxies do not change the base random stream or identify actual enchantments',()=>{
  const id=mc('book'),meta=hints({name:id,functions:[{function:mc('set_count')},{function:mc('enchant_with_levels'),treasure:true}]});
  const stack={id,count:4,meta};
  const raw=offer(stack,false,()=>assert.fail('drew extra random number'));
  assert.equal(raw.id,id);assert.equal(raw.count,1);assert.equal(raw.level,0);
  const stressed=offer(stack,true,()=>1);
  assert.equal(stressed.id,mc('enchanted_book'));assert.equal(stressed.level,3);assert(stressed.treasure);
  assert.equal(stack.count,4);
});
test('recorded control and pilot use equal trials, budgeted relief never hides filtered boxes',()=>{
  for(const [name,{totals:r,control:c}] of Object.entries(result.results)) {
    assert.equal(r.runs,2*5*result.trials*result.scenarios*(name.startsWith('probe')?result.probes:result.layouts));
    assert.equal(c.nonempty,r.nonempty);assert.equal(c.priority,r.priority);
    assert.equal(r.emptied,r.nuggetBoxes+r.residualEmpty);
    assert(r.nuggets>=r.nuggetBoxes && r.nuggets<=r.nuggetBoxes*3);
    assert.equal(r.residualPriority,0);
    assert.equal(c.nuggets,0);
    if(name.startsWith('probe'))assert(c.emptyPriority>0 && c.emptied>r.residualEmpty);
    else assert.equal(r.nuggetBoxes,0);
    assert(r.restrictedKept>0 && r.restrictedOffered>r.restrictedKept);
  }
});
