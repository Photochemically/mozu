'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {triplet}=require('./routing-pair.fixtures.cjs');
const {inspect,compare,locate}=require('./routing-pair.cjs');
const {scout,pairMarkers}=require('./routing-lab.cjs');
const {summarize}=require('./settlement.cjs');
const q=r=>r.towerRouting.comparison,c=r=>q(r).chunks[0],slot=r=>c(r).slots[0];
function pair(){
  const all=triplet();
  for(const [i,r] of all.entries()){
    q(r).policy={...q(r).policy,settlements:true,regionChunks:4};
    q(r).settlements={version:2,wildDivisor:128,preserved:[],buffers:[],farmConflicts:[]};
    c(r).land={villages:1,farms:0,other:0};
    // Keep the reference sample separate from any farm start.
    c(r).starts=c(r).starts.filter(x=>x!=='born_in_chaos_v1:farm');
    delete r.towerRouting.fieldSites['born_in_chaos_v1:farm'];
    slot(r).wildTicket=false;
    if(i===1)slot(r).land='VILLAGE';
  }
  return all;
}
function refused(r,land,decision){
  const s=slot(r);
  for(const k of ['placedX','placedY','placedZ','phase','physical','matches'])delete s[k];
  Object.assign(s,{land,decision,attempted:!decision.startsWith('WAIT'),pendingChunk:decision.startsWith('WAIT')});
}
test('old markers and layouts remain separate, including a same-pair version swap',()=>{
  const [a,b,z]=pair();
  const seed={settings:{gen:{seed:'-9007199254740993'}}};
  assert.ok(pairMarkers(seed,seed,'aa','bb',q(a).pair,true).every(m=>m.format==='mozu_v11_pair_2'));
  assert.equal(compare(a,b,z).placed,1);
  assert.throws(()=>compare(triplet()[0],b),/different_layout_version/);
  assert.throws(()=>summarize([triplet()]),/第二版/);
  q(b).policy.regionChunks=12;
  assert.throws(()=>inspect(b,'routed'),/incorrect_layout/);
});
test('duplicate exports do not double count, reloaded unobserved slot still checks its identity',()=>{
  const group=pair(),[a,b,z]=group;
  q(b).settlements.preserved.push({x:-1,z:0,structure:'minecraft:village_plains'});
  q(b).settlements.buffers.push({x:-2,z:0,neighborX:-1,neighborZ:0,structure:'minecraft:village_plains'});
  const s=summarize([group,group]);
  assert.equal(s.actual.VILLAGE,1);assert.equal(s.slots,1);assert.equal(s.protected,1);
  assert.equal(s.observedSettlementShare,1);assert.equal(s.runtimeAcceptancePassed,false);
  slot(z).wildTicket=true;
  assert.throws(()=>compare(a,b,z),/changed_after_reload/);
});
test('a farm, unrelated structure or building plan can veto an otherwise valid village slot',()=>{
  for(const source of ['farms','other','building']){
    const [,b]=pair();
    if(source==='building')slot(b).land='BUILDING';
    else c(b).land[source]=1;
    if(source==='farms')c(b).land.overlap='CLEAR';
    assert.throws(()=>inspect(b,'routed'),/protected_ref|land_missing/);
  }
});
test('distinguish rural veto from terrain refusal and require an independent winning ticket',()=>{
  const [a,b]=pair();c(b).land.villages=0;
  slot(b).land='WILD';
  assert.throws(()=>inspect(b,'routed'),/wild_roll/);
  refused(b,'WILD','WILDERNESS');
  assert.equal(summarize([[a,b]]).decisions.WILDERNESS,1);
  slot(b).wildTicket=true;
  assert.throws(()=>inspect(b,'routed'),/wild_refusal/);
  slot(b).decision='TERRAIN';inspect(b,'routed');
});
test('missing village home is a pending probe, no terminal debit or imaginary village',()=>{
  const [a,b]=pair();
  refused(b,'UNRESOLVED','WAIT_VILLAGE');
  assert.equal(summarize([[a,b]]).open,1);
  slot(b).pendingChunk=false;
  assert.throws(()=>inspect(b,'routed'),/village_missing/);
});
test('v2 validates native protection and records conflict loss instead of treating a missing farm as success',()=>{
  const [a,b]=pair();
  const s=q(b).settlements;
  s.farmConflicts.push({x:-1,z:0,attempts:24});
  assert.match(summarize([[a,b]]).changed[0],/冲突点/);
  s.farmConflicts[0].targetX=100;s.farmConflicts[0].targetZ=0;
  assert.throws(()=>summarize([[a,b]]),/越界/);
  s.farmConflicts=[];
  s.buffers.push({x:-1,z:0,neighborX:-3,neighborZ:0,structure:'minecraft:village_plains'});
  assert.throws(()=>summarize([[a,b]]),/隔离带/);
  s.buffers=[];s.preserved.push({x:-1,z:0,structure:'born_in_chaos_v1:farm'});
  assert.throws(()=>summarize([[a,b]]),/引用/);
});
test('the Java settlement scout includes independent rural rolls and nearby potential farm sites',()=>{
  const windows=scout('-9007199254740993',true,true);
  assert.ok(windows.some(w=>w.potentialConflict&&w.potentialConflict.gap<=4));
  assert.ok(windows.every(w=>w.slots.every(s=>typeof s.wildTicket==='boolean')));
  assert.ok(windows.flatMap(w=>w.slots).length>150);
  const [,b]=pair(),{id,x,z,door,spaced,alternates,wildTicket}=slot(b);
  const layout={schema:1,pair:q(b).pair,settlements:2,windows:[{centerX:-1,centerZ:0,slots:[{id,x,z,door,spaced,alternates,wildTicket}]}]};
  assert.equal(locate(b,layout).doors.length,1);
  layout.windows[0].slots[0].wildTicket=true;
  assert.throws(()=>locate(b,layout),/offline_layout_mismatch/);
});
