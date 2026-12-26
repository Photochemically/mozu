'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {triplet}=require('./routing-pair.fixtures.cjs');
const {inspect,compare,locate}=require('./routing-pair.cjs');
const {scout,pairMarkers}=require('./routing-lab.cjs');
const {summarize}=require('./settlement.cjs');
const q=r=>r.towerRouting.comparison,c=r=>q(r).chunks[0],slot=r=>c(r).slots[0];
function calibrated(){
  const rows=pair();
  for(const [i,r] of rows.entries()){
    Object.assign(q(r).settlements,{padRadius:8,villagePreviews:{hits:i,misses:i,entries:i}});
    slot(r).pads=[0x95,0x97,0x35];
    if(i)Object.assign(slot(r),{placedX:-7,placedZ:7});
    if(i===1)slot(r).probes={attempts:{RIM:1,UTILITY:1,GEOMETRY:1,SPACE:1,OK:1},reads:39,hits:10};
  }
  return rows;
}
test('confirm pad, cached column counters, overlapping exports and separate session history',()=>{
  const group=calibrated(),[,b,z]=group;
  const {field}=require('./settlement.cjs');
  const combined=summarize([group,group]);
  const summary=field([b,z,b]);
  assert.equal(combined.sample.shift.extended,1);
  assert.equal(combined.sample.table.VILLAGE.probes.UTILITY,1);
  assert.equal(summary.table.VILLAGE.tested,5);
  assert.equal(summary.table.VILLAGE.placed,1);
  assert.deepEqual(summary.calibration.VILLAGE,{spaced:1,resolved:1,pending:0,placed:1,placementRate:1,capped:0});
  assert.equal(summary.calibration.CITY.placementRate,null);
  assert.equal(summary.doorsPerThousandFreshChunks,1000);
  assert.deepEqual(summary.fieldChecks,{columnsRead:39,reused:10});
  assert.deepEqual(summary.villagePreviewTotals,{hits:3,misses:3});
  assert.equal(summary.observedSettlementShare,1);
  assert.equal(summary.runtimeAcceptancePassed,false);
  assert.equal(field([triplet()[1]]).observedSettlementShare,null);
  assert.throws(()=>field([pair()[1],b]),/混用/);
});
test('reject forged pads or final decisions, invalid counts and radial jumps',()=>{
  for(const [change,why] of [
    [s=>s.pads.push(0x95),/pad_list/],[s=>s.pads.reverse(),/pad_geometry/],
    [s=>s.pads.push(0x11),/pad_geometry/],[s=>s.pads=[0xb5],/pad_geometry/],
    [s=>s.pads.splice(1,1),/pad_site/],[s=>s.placedX+=16,/unsafe_shift/],
    [s=>delete s.probes,/probes_missing/],[s=>s.probes.reads=999,/probe_count/],
    [s=>s.probes.attempts.OK=2,/probe_result/],[s=>s.probes.attempts.SPACE=2,/pad_order/],
    [s=>s.probes.attempts.RIM=0,/probe_reason/]
  ]){
    const [,b]=calibrated();change(slot(b));assert.throws(()=>inspect(b,'routed'),why);
  }
  const [a,b]=calibrated();
  q(a).settlements.villagePreviews={hits:0,misses:1,entries:1};
  assert.throws(()=>inspect(a,'control'),/preview_stats/);
  slot(b).land='WILD';slot(b).wildTicket=true;c(b).land.villages=0;
  assert.throws(()=>inspect(b,'routed'),/pad_site/);
});
test('ticketed wilderness shift must be in the short prefix, unique and from the same revision',()=>{
  const {field}=require('./settlement.cjs');
  const [a,b,z]=calibrated();
  for(const r of [a,b,z]){
    Object.assign(q(r).settlements,{wildRadius:4,wildLimit:4});
    slot(r).wildTicket=true;
    c(r).land.villages=0;
  }
  slot(b).land='WILD';
  const row=field([b,z,b]).wilderness;
  assert.equal(field([b,z,b]).calibration.WILD.placementRate,1);
  assert.deepEqual(row,{observed:1,denied:0,tickets:1,waiting:0,placed:1,shiftedNear:1,rejected:0,unexplained:0});
  assert.equal(compare(a,b,z).placed,1);
  const {id,x,z:z0,door,spaced,alternates,wildTicket,pads}=slot(b);
  const layout={schema:1,pair:q(b).pair,settlements:2,windows:[{centerX:-1,centerZ:0,
    slots:[{id,x,z:z0,door,spaced,alternates,wildTicket,pads}],
    ticketTargets:[{id,x,z:z0,door,shortPads:[0x95,0x97]}]}]};
  const {targets}=require('./settlement.cjs');
  assert.equal(targets(layout,b).observations[0].outcome,'PLACED');
  assert.equal(targets(layout,z).observations[0].outcome,'PRIOR_CHUNK');
  const other=structuredClone(b);slot(other).land='CITY';
  assert.equal(targets(layout,other).observations[0].outcome,'NOT_WILD');
  assert.equal(targets(layout,b).doorsPerThousandFreshChunks,undefined);
  layout.windows[0].ticketTargets[0].shortPads.push(0x35);
  assert.throws(()=>targets(layout,b),/目标清单变化/);
  const old=calibrated()[1];
  assert.throws(()=>field([b,old]),/混用布局/);
  const earlier=structuredClone(b);
  q(z).settlements.wildLimit=5;assert.throws(()=>inspect(z,'routed'),/wild_limits/);
  slot(b).placedX=-13;slot(b).placedZ=5;
  assert.throws(()=>inspect(b,'routed'),/pad_site/);
  slot(b).pads=[0x75,0x95,0x73,0x77,0x97];
  slot(b).placedX=-7;slot(b).placedZ=7;
  assert.throws(()=>inspect(b,'routed'),/pad_site/);
  const more=structuredClone(b);
  Object.assign(q(more).settlements,{wildRadius:8,wildLimit:32});
  slot(more).probes.attempts={FLOOR:5+slot(more).alternates,OK:1};
  assert.doesNotThrow(()=>inspect(more,'routed'));
  assert.throws(()=>field([earlier,more]),/混用布局/);
  slot(b).pads=[0x95,0x75];assert.throws(()=>inspect(b,'routed'),/pad_tie_order/);
});
test('ticket winners with no valid ground have to exhaust the short list only',()=>{
  const {field}=require('./settlement.cjs');
  const [,b]=calibrated();
  Object.assign(q(b).settlements,{wildRadius:4,wildLimit:4});
  c(b).land.villages=0;slot(b).wildTicket=true;
  refused(b,'WILD','TERRAIN');
  slot(b).probes={attempts:{SPACE:5},reads:12,hits:5};
  assert.equal(field([b,b]).wilderness.rejected,1);
  slot(b).probes.attempts.SPACE=4;assert.throws(()=>inspect(b,'routed'),/probe_truncated/);
  slot(b).probes.attempts.SPACE=6;assert.throws(()=>inspect(b,'routed'),/probe_count/);
});
test('terrain consumes the entire legal search, retries do not accumulate rejected positions',()=>{
  const [a,b]=calibrated();
  refused(b,'VILLAGE','TERRAIN');
  slot(b).probes={attempts:{FLOOR:3,LANE:1},reads:30,hits:8};
  assert.throws(()=>inspect(b,'routed'),/probe_truncated/);
  slot(b).probes.attempts.GEOMETRY=2;
  const earlier=structuredClone(b);
  refused(earlier,'VILLAGE','WAIT_ROOF');
  slot(earlier).probes={attempts:{FLOOR:1,WAIT:1},reads:26,hits:0};
  const {field}=require('./settlement.cjs');
  const pending=field([earlier]).calibration.VILLAGE;
  assert.equal(pending.pending,1);assert.equal(pending.placementRate,null);
  const result=summarize([[a,earlier],[a,b]]);
  assert.equal(result.sample.calibration.VILLAGE.placementRate,0);
  assert.equal(result.sample.calibration.VILLAGE.resolved,1);
  assert.equal(result.sample.table.VILLAGE.tested,6);
  assert.equal(result.sample.open,0);
  assert.equal(result.sample.placed,0);
  const drift=structuredClone(b);
  slot(drift).probes.hits++;
  assert.throws(()=>summarize([[a,b],[a,drift]]),/终态/);
});
test('cross-check pad coordinates against Java preflight, including denial on reload',()=>{
  const [a,b,z]=calibrated();
  const {id,x,z:zz,door,spaced,alternates,wildTicket,pads}=slot(b);
  const sample={id,x,z:zz,door,spaced,alternates,wildTicket,pads:[...pads]};
  const layout={schema:1,pair:q(b).pair,settlements:2,windows:[{centerX:-1,centerZ:0,slots:[sample]}]};
  assert.equal(compare(a,b,z,layout).verifiedAfterReload,1);
  sample.pads.pop();
  assert.throws(()=>compare(a,b,z,layout),/offline_layout_mismatch/);
  slot(z).pads.pop();
  assert.throws(()=>compare(a,b,z),/changed_after_reload/);
});
test('new observations cannot mix old radius, relabel villages or lose settled evidence',()=>{
  const [a,b]=calibrated();
  const old=structuredClone([a,b]);
  for(const r of old){
    delete q(r).settlements.padRadius;
    delete q(r).settlements.villagePreviews;
    delete slot(r).pads;delete slot(r).probes;
  }
  slot(old[1]).placedX=-5;slot(old[1]).placedZ=5;
  assert.throws(()=>summarize([[a,b],old]),/混用选址/);
  refused(b,'CITY','TERRAIN');
  assert.throws(()=>inspect(b,'routed'),/village_label/);
  delete slot(b).land;
  assert.throws(()=>inspect(b,'routed'),/land_missing/);
});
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
  const selected=windows.filter(w=>w.ticketTargets);
  assert.equal(selected.length,2);
  for(const w of selected){
    for(const other of windows)if(other!==w)
      assert.ok(Math.max(Math.abs(w.centerX-other.centerX),Math.abs(w.centerZ-other.centerZ))>=36);
    for(const target of w.ticketTargets){
      const s=w.slots.find(p=>p.id===target.id);
      assert.ok(s.wildTicket&&s.spaced&&target.shortPads.length<=32);
      assert.deepEqual(require('./settlement-replay.cjs').nearby({legacy:[((s.x&15)<<4)|(s.z&15)],pads:s.pads}),target.shortPads);
    }
  }
  const [,b]=pair(),{id,x,z,door,spaced,alternates,wildTicket}=slot(b);
  const layout={schema:1,pair:q(b).pair,settlements:2,windows:[{centerX:-1,centerZ:0,slots:[{id,x,z,door,spaced,alternates,wildTicket}]}]};
  assert.equal(locate(b,layout).doors.length,1);
  layout.windows[0].slots[0].wildTicket=true;
  assert.throws(()=>locate(b,layout),/offline_layout_mismatch/);
});

test('infill is a separate settlement-only pass, never a wilderness extension or mixed cohort',()=>{
  const {field}=require('./settlement.cjs');
  const [,b]=calibrated(),s=slot(b);
  Object.assign(q(b).settlements,{wildRadius:8,wildLimit:32,infillLimit:48});
  const old=structuredClone(b);delete q(old).settlements.infillLimit;
  assert.throws(()=>field([old,b]),/混用布局/);
  s.pads.push(0x84,0x86);
  Object.assign(s,{placedX:-8,placedZ:6});
  s.probes.attempts={FLOOR:s.alternates+5,OK:1};
  assert.equal(field([b]).table.VILLAGE.infillPlaced,1);
  s.pads.push(0x55);
  assert.throws(()=>inspect(b,'routed'),/pad_order/);s.pads.pop();
  s.land='WILD';s.wildTicket=true;c(b).land.villages=0;
  assert.throws(()=>inspect(b,'routed'),/pad_site/);
  q(b).settlements.infillLimit=49;
  assert.throws(()=>inspect(b,'routed'),/infill_limit/);
});

test('only villages may report horizontal exclusions and a sealed window cannot place',()=>{
  const group=calibrated(),[,b]=group;
  const p=slot(b).probes;
  p.clipped=1;p.sealed=false;
  assert.equal(summarize([group]).sample.table.VILLAGE.clipped,1);
  p.clipped=2;
  assert.throws(()=>summarize([group]),/invalid_village_mask/);
  p.clipped=0;p.sealed=true;
  assert.throws(()=>summarize([group]),/invalid_village_mask/);
  refused(b,'VILLAGE','TERRAIN');
  Object.assign(p,{attempts:{GEOMETRY:1},hits:0,reads:0});
  assert.doesNotThrow(()=>inspect(b,'routed'));
  p.sealed=false;
  assert.throws(()=>inspect(b,'routed'),/probe_truncated/);
});

test('ranked village infill stops only after 32 detail checks and accounts for every filtered pad',()=>{
  const [,b]=calibrated(),s=slot(b);
  Object.assign(q(b).settlements,{wildRadius:8,wildLimit:32,infillLimit:80,infillChecks:32});
  const {infill}=require('./settlement-grid.cjs');
  const r=p=>((p>>4)-(s.x&15))**2+((p&15)-(s.z&15))**2;
  const more=Array.from({length:256},(_,i)=>i).filter(p=>(p>>4)>=2&&(p>>4)<=13&&(p&15)>=2&&(p&15)<=13
    &&![0,9].includes(r(p))&&infill(p,s.x,s.z)===2).sort((a,b)=>r(a)-r(b)||a-b);
  refused(b,'VILLAGE','TERRAIN');
  s.pads.push(...more.slice(0,50));
  Object.assign(s.probes,{attempts:{GEOMETRY:14,SPACE:s.alternates+4+32},sealed:false,clipped:14,
    extraClipped:14,extraTried:32,capped:true});
  const read=()=>inspect(b,'routed');
  read();
  s.probes.capped=false;assert.throws(read,/probe_truncated/);
  s.probes.capped=true;
  for(const patch of [{extraTried:33},{extraClipped:13},{clipped:13},{extraTried:31}]){
    const old={...s.probes};Object.assign(s.probes,patch);
    assert.throws(read,/invalid_infill_checks/);s.probes=old;
  }
  q(b).settlements.infillChecks=33;assert.throws(read,/infill_limit/);
  delete q(b).settlements.infillChecks;q(b).settlements.infillLimit=48;
  s.pads.pop();s.pads.pop();
  assert.throws(read,/unexpected_infill_checks/);
});
test('infill replay crosses old rank limit on clipped plots but never borrows a 29th check',()=>{
  const {infillTrial}=require('./settlement-replay.cjs');
  const order=Array.from({length:80},(_,i)=>i);
  const mask={possible:p=>p>=40};
  assert.deepEqual(infillTrial(order,mask,p=>p===66),{tried:27,visited:67,success:true,capped:false});
  assert.deepEqual(infillTrial(order,mask,p=>p===68),{tried:28,visited:68,success:false,capped:true});
  assert.deepEqual(infillTrial(order,null,p=>p===28),{tried:28,visited:28,success:false,capped:true});
});

test('calibrated exports retain the old reader but isolate 28 and 32 detail cohorts',()=>{
  const {field}=require('./settlement.cjs');
  const [a,b,z]=calibrated();
  for(const r of [a,b,z])Object.assign(q(r).settlements,{wildRadius:8,wildLimit:32,infillLimit:80,infillChecks:28});
  Object.assign(slot(b).probes,{extraTried:0,extraClipped:0,capped:false,clipped:0,sealed:false});
  assert.equal(field([b,z]).infillChecks,28);
  q(z).settlements.infillChecks=32;
  assert.throws(()=>field([b,z]),/混用布局/);
  assert.throws(()=>compare(a,b,z),/different_layout_version/);
});

test('dequeued cohort survives window changes and counts only final native placements once per session',()=>{
  const {field}=require('./settlement.cjs');
  const [a,b,z]=calibrated();
  const start={revision:13,chunks:10,capped:false,candidates:4,
    byLand:{UNKNOWN:{WAIT:1,SPACING:1},WILD:{WILDERNESS:1},VILLAGE:{WRITING:1}}};
  const end={revision:14,chunks:10,capped:false,candidates:4,
    byLand:{UNKNOWN:{WAIT:1,SPACING:1},WILD:{WILDERNESS:1},VILLAGE:{SHIFTED:1}}};
  const later=structuredClone(b);
  q(b).settlements.census=start;
  q(later).settlements.census=end;
  q(z).settlements.census={revision:4,chunks:2,capped:false,candidates:1,byLand:{WILD:{PLACED:1,tickets:1}}};
  assert.equal(field([b]).census.placed,0);
  assert.equal(field([b]).census.writing,1);
  const result=field([later,b,later,z]).census;
  assert.equal(result.sessions,2);
  assert.equal(result.placed,2);assert.equal(result.settlementShare,0.5);
  assert.equal(result.waiting,1);assert.equal(result.resolved,4);
  for(const delta of [{revision:13},{chunks:8193},{capped:true},{candidates:5},
    {byLand:{WILD:{PLACED:1},UNKNOWN:{WAIT:1,SPACING:2}}},
    {byLand:{UNKNOWN:{WAIT:1,SPACING:2},BUILDING:{PLACED:1}}}]){
    q(later).settlements.census={...end,...delta};
    assert.throws(()=>field([later]),/census/);
  }
  q(a).settlements.census=start;
  assert.throws(()=>inspect(a,'control'),/census/);
  q(later).settlements.census={...end,byLand:{...end.byLand,UNKNOWN:{WAIT:1,SPACING:1},WILD:{WILDERNESS:1},VILLAGE:{PLACED:1}}};
  const conflict=structuredClone(later);q(conflict).settlements.census=end;
  assert.throws(()=>field([later,conflict]),/冲突/);
});
