'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {calculate,preview,compare}=require('./analyze.cjs');
const {defaults}=require('./runtime.cjs');
const {measure}=require('../budget.cjs');
const report=require('./results.json');
const id='silentgear:arrow',normal='minecraft:arrow',root=report.roots[0],table=root.table;
const item={name:id,type:'minecraft:item',weight:root.weight,flags:['expanded:minecraft:arrows']};
const make=(...entries)=>new Map([[table,{pools:[{rolls:2,entries}]}]]);
const get=m=>measure(m,name=>name===normal?0.5:undefined);

test('constructor defaults, no universal price and no 64/256-times reward',()=>{
  assert.deepEqual(report.proof.requiredParts,['main','rod','fletching']);
  assert.deepEqual(report.proof.missingStats,{ranged_damage:0,projectile_speed:1,projectile_accuracy:1});
  assert.equal(report.proof.maxDamage-report.proof.constructedInitialDamage,64);
  assert.equal(report.proof.expandedMemberCount,1);
  assert.equal(report.raw.value,null);
  assert.deepEqual(report.proposal,{id:normal,unitsPerHit:1,value:0.5});
});

test('unexpected per-stat defaults fail the audit even with the same registry names',()=>{
  const instructions=Object.entries(report.proof.missingStats).flatMap(([key,v])=>[
    '0: ldc // String '+key,'1: invokestatic SilentGear.getId:','2: fconst_'+v,
    '3: invokespecial ItemStat."<init>":','4: putstatic '+key.toUpperCase()+':Lnet/silentchaos512/gear/api/stats/ItemStat;']);
  assert.deepEqual(defaults(instructions),report.proof.missingStats);
  instructions[2]='2: fconst_1';
  assert.throws(()=>defaults(instructions));
});

test('preview preserves existing weight, source, and untreated tables',()=>{
  const m=make(item,{...item,name:normal});
  const other='minecraft:chests/simple_dungeon';
  m.set(other,{pools:[{rolls:1,entries:[item]}]});
  const out=preview(m,[root]);
  assert.equal(out.get(other),m.get(other));
  assert.equal(m.get(table).pools[0].entries[0].name,id);
  assert.deepEqual(out.get(table).pools[0].entries,[{...item,name:normal},{...item,name:normal}]);
  assert.throws(()=>preview(m,[{...root,table:other}]));
});

test('never assume bare components for an explicit, tiered, conditional or ambiguous entry',()=>{
  for(const change of [{flags:[]},{flags:['expanded:minecraft:arrows','set_nbt']},{type:'minecraft:tag'},
    {functions:[{function:'silentgear:select_tier'}]},{conditions:[{}]},{weight:1},{nbt:{}}])
    assert.throws(()=>preview(make({...item,...change}),[root]));
  assert.throws(()=>preview(make(item,item),[root]));
  assert.throws(()=>preview(make(item,{...item}),[root]));
  assert.throws(()=>preview(make(item),[root,root]));
  assert.throws(()=>preview(make({...item,name:normal}),[root]));
  const modified=make(item);
  modified.get(table).pools[0].functions=[{function:'minecraft:set_nbt'}];
  assert.throws(()=>preview(modified,[root]));
});

test('repeated rolls use the union probability, shared sites never multiply by player count',()=>{
  const m=make(item,{...item,name:normal}),next=preview(m,[root]);
  const one=compare(get(m),get(next),{[table]:1},0.5);
  assert.deepEqual([one.tagStacks,one.tagHit,one.normalHit,one.normalHitAfter],[1,0.75,0.75,1]);
  const two=compare(get(m),get(next),{[table]:2},0.5);
  assert.deepEqual([two.tagStacks,two.tagHit,two.normalHitAfter,two.replacementPoints],[2,0.9375,1,1]);
});

test('unknown prices unrelated to arrows remain visible',()=>{
  for(const s of report.scenarios) {
    const missing=s.byTable.filter(r=>r.otherPending.length);
    assert.equal(missing.length,1);
    assert(missing[0].table.endsWith('/illager_fort_barrels'));
    assert.deepEqual(missing[0].otherPending,['minecraft:cocoa_beans','minecraft:firework_rocket']);
  }
});

test('all seven roots, both tag sets and all fifteen layouts use the same replacement unit',()=>{
  assert.equal(report.roots.length,7);
  assert.deepEqual(report.scenarios.map(s=>s.includeOptional),[false,true]);
  for(const s of report.scenarios) {
    assert.equal(s.byTable.length,7);
    assert.deepEqual(s.buildings.map(b=>b.layouts),[14,1]);
    for(const r of s.byTable) {
      assert(Math.abs(r.replacementPoints-r.tagStacks/2)<1e-8);
      assert(Math.abs(r.knownAfter-r.knownBefore-r.replacementPoints)<2e-8);
      assert(r.normalHitAfter>r.normalHit && r.normalHitAfter<=r.normalHit+r.tagHit+2e-8);
    }
  }
  assert(report.scenarios[0].buildings[0].tagHit[1]>report.scenarios[1].buildings[0].tagHit[1]);
});

test('pinned Forge, Silent Gear, WDA and effective tables reproduce the report',()=>{
  assert.deepEqual(calculate(),report);
});
