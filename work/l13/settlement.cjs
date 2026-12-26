'use strict';
const {infill,prefix}=require('./settlement-grid.cjs');
// Read-only paired reports. No extrapolation from possible starts and no claim of runtime acceptance.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const {inspect,compare,extended,locate}=require('./routing-pair.cjs');
const {site,checkRest}=require('./village-farm.cjs');
const farm='born_in_chaos_v1:farm',int=Number.isSafeInteger;
const key=r=>r.x+','+r.z;
const distance=(x,z,a,b)=>Math.max(Math.abs(x-a),Math.abs(z-b));
function evidence(run,routed){
  const q=run.q,s=q.settlements;
  assert.equal(s?.version,2,'需要新建的第二版双世界');
  for(const [rows,cap] of [[s.buffers,256],[s.preserved,256],[s.farmConflicts,64]]){
    assert.ok(rows.length<=(routed?cap:0),'对照世界被改写或记录超限');
    assert.equal(new Set(rows.map(key)).size,rows.length,'重复保护记录');
    for(const r of rows)assert.ok(int(r.x)&&int(r.z));
  }
  for(const r of [...s.buffers,...s.preserved]){
    assert.match(r.structure,/^[a-z0-9_.-]+:[a-z0-9_./-]+$/);
    const border=s.buffers.includes(r);
    if(border){
      assert.ok(int(r.neighborX)&&int(r.neighborZ));
      assert.equal(distance(r.x,r.z,r.neighborX,r.neighborZ),1,'隔离带超出相邻范围');
    }
    const source=run.chunks.get(border?r.neighborX+','+r.neighborZ:key(r));
    if(source)assert.ok(r.structure===farm?source.land.farms:source.land.villages,'保护记录缺少对应引用');
  }
  for(const r of s.farmConflicts){
    assert.ok(int(r.attempts)&&r.attempts>=0&&r.attempts<=24);
    const c=run.chunks.get(key(r));
    if(!('targetX' in r)&&!('targetZ' in r)){
      assert.ok(!c?.starts.includes(farm),'冲突放弃却写入了农场');
      continue;
    }
    assert.ok(int(r.targetX)&&int(r.targetZ)&&r.attempts>0);
    const d=distance(r.x,r.z,r.targetX,r.targetZ);
    assert.ok(d>0&&d<=5,'换址越界');
    if(c){
      assert.ok(c.starts.includes(farm)&&c.farms?.length===1,'换址丢失');
      const [x,,z]=c.farms[0].origin;
      assert.deepEqual([x,z],[16*r.targetX,16*r.targetZ],'换址未兑现');
    }
  }
}
// One observation per deterministic slot. Never multiply outcomes across overlapping exports.
// Unknown histories and pending chunks stay visible and never count as failed terrain.
function remember(seen,next){
  const prev=seen.get(next.id);
  if(prev){
    for(const k of ['x','z','door','wildTicket','spaced','alternates','pads','predictedTier','predictedMap','job'])
      assert.deepEqual(prev[k],next[k],'同一候选的预排变化');
    if(prev.attempted){
      if(!next.attempted)return;
      for(const k of ['matches','placedX','placedY','placedZ'])assert.equal(prev[k],next[k],'重复记录落点冲突');
      if(prev.land&&next.land)assert.equal(prev.land,next.land,'落门区域变化');
      if(prev.decision!=='UNOBSERVED'&&next.decision!=='UNOBSERVED'){
        assert.equal(prev.decision,next.decision,'终态冲突');
        assert.deepEqual(prev.probes,next.probes,'终态选址证据变化');
      }
      if(prev.decision!=='UNOBSERVED'||next.decision==='UNOBSERVED'&&prev.land)return;
    }
  }
  seen.set(next.id,next);
}
function distribution(seen,chunks){
  const table={},chosen=[],decisions={},shift={base:0,axial:0,extended:0};
  const add=(o,k,n=1)=>{o[k]=(o[k]||0)+n};
  const wilderness={observed:0,denied:0,tickets:0,waiting:0,placed:0,shiftedNear:0,rejected:0,unexplained:0};
  let reads=0,hits=0,open=0,unexplained=0,placedUnknown=0,spaced=0;
  for(const s of seen.values()){
    const land=s.land??'UNKNOWN';
    const row=table[land]??={slots:0,spaced:0,open:0,placed:0,byDecision:{},probes:{},tested:0};
    row.slots++;
    if(land==='WILD'){
      wilderness.observed++;
      if(!s.wildTicket)wilderness.denied++;
      else{
        wilderness.tickets++;
        if(s.matches){wilderness.placed++;if(extended(s))wilderness.shiftedNear++;}
        else if(!s.attempted)wilderness.waiting++;
        else if(s.decision==='UNOBSERVED')wilderness.unexplained++;
        else wilderness.rejected++;
      }
    }
    if(s.spaced){
      spaced++;row.spaced++;
      if(s.matches||s.attempted&&s.decision!=='UNOBSERVED'&&!s.decision.startsWith('WAIT_'))add(row,'resolved');
    }
    if(!s.attempted){row.open++;open++;}
    if(s.attempted&&!s.matches&&s.decision==='UNOBSERVED')unexplained++;
    add(decisions,s.decision);add(row.byDecision,s.decision);
    if(s.probes){
      reads+=s.probes.reads;hits+=s.probes.hits;
      if(s.probes.sealed)add(row,'sealed');
      if(s.probes.capped)add(row,'capped');
      for(const key of ['extraTried','extraClipped'])if(key in s.probes)add(row,key,s.probes[key]);
      if(s.probes.clipped)add(row,'clipped',s.probes.clipped);
      for(const [why,n] of Object.entries(s.probes.attempts)){add(row.probes,why,n);row.tested+=n;}
    }
    if(!s.matches)continue;
    for(const p of chosen)assert.ok(Math.hypot(s.placedX-p.placedX,s.placedZ-p.placedZ)>=48,'相邻窗口的门过近');
    chosen.push(s);
    if(land==='UNKNOWN')placedUnknown++;
    row.placed++;
    if(extended(s)&&infill(((s.placedX&15)<<4)|(s.placedZ&15),s.x,s.z))add(row,'infillPlaced');
    add(shift,extended(s)?'extended':s.placedX===s.x&&s.placedZ===s.z?'base':'axial');
  }
  // Denied wilderness rolls count as a resolved candidate. Waiting/unobserved
  // or non-fresh chunks are never silently charged as a failed site.
  const calibration={};
  for(const land of ['VILLAGE','CITY','WILD']){
    const r=table[land],resolved=r?.resolved??0,placed=r?.placed??0;
    calibration[land]={spaced:r?.spaced??0,resolved,pending:(r?.spaced??0)-resolved,placed,
      placementRate:resolved?placed/resolved:null,capped:r?.capped??0};
  }
  const placed=chosen.length;
  return {freshChunks:chunks.size,slots:seen.size,spaced,open,unexplained,placed,placedUnknown,decisions,table,shift,calibration,
    wilderness,fieldChecks:{columnsRead:reads,reused:hits},doorsPerThousandFreshChunks:chunks.size?1000*placed/chunks.size:null,
    observedSettlementShare:placed&&!placedUnknown?((table.CITY?.placed||0)+(table.VILLAGE?.placed||0))/placed:null};
}
function sessionSummary(sessions){
  if(!sessions.size)return null;
  const result={sessions:sessions.size,chunks:0,cappedSessions:0,candidates:0,placed:0,waiting:0,writing:0,byLand:{}};
  for(const rows of sessions.values()){
    let prior;
    for(const item of rows.sort((a,b)=>a.revision-b.revision)){
      if(prior){
        if(prior.revision===item.revision)assert.deepEqual(prior,item,'同版全程统计冲突');
        assert.ok(item.chunks>=prior.chunks&&item.candidates>=prior.candidates&&(!prior.capped||item.capped),'全程统计回退');
        for(const [land,counts] of Object.entries(prior.byLand))
          for(const [k,n] of Object.entries(counts))if(k!=='WAIT'&&k!=='WRITING')
            assert.ok(item.byLand[land]?.[k]>=n,'终态统计回退');
      }
      prior=item;
    }
    const totals=require('./routing-pair.cjs').census({census:prior});
    for(const key of ['placed','waiting','writing'])result[key]+=totals[key];
    result.cappedSessions+=Number(prior.capped);
    result.chunks+=prior.chunks;
    result.candidates+=prior.candidates;
    for(const [land,counts] of Object.entries(prior.byLand)){
      const group=result.byLand[land]??={};
      for(const [k,n] of Object.entries(counts))group[k]=(group[k]??0)+n;
    }
  }
  result.resolved=result.candidates-result.waiting-result.writing;
  result.placedPerThousandChunks=result.chunks?1000*result.placed/result.chunks:null;
  const wild=result.byLand.WILD;
  result.settlementShare=result.placed?1-((wild?.PLACED??0)+(wild?.SHIFTED??0))/result.placed:null;
  return result;
}
// Deduplicated, routed-only field observation. This can also read historical v1 exports.
// Does not replace the paired farm, career, structure and restart checks below.
function field(reports){
  assert.ok(reports.length);
  const seen=new Map(),chunks=new Map(),sessions=new Map();
  const scans=new Map();
  let cohort;
  for(const report of reports){
    const {q,chunks:window}=inspect(report,'routed');
    const id=[q.pair,q.seedGroup,q.settlements?.version??1,q.settlements?.padRadius??0,q.settlements?.wildRadius??0,q.settlements?.infillLimit??0,q.settlements?.infillChecks??0];
    cohort??=id;assert.deepEqual(id,cohort,'混用布局或世界');
    if(q.settlements?.census){
      if(!scans.has(q.session))scans.set(q.session,[]);
      scans.get(q.session).push(q.settlements.census);
    }
    const stats=q.settlements?.villagePreviews;
    if(stats){
      const old=sessions.get(q.session);
      if(!old||old.hits+old.misses<stats.hits+stats.misses)sessions.set(q.session,stats);
    }
    for(const [k,c] of window)if(c.fresh){
      const list=c.slots.map(s=>s.id);
      if(chunks.has(k))assert.deepEqual(chunks.get(k),list,'同一区块的候选缺失');
      chunks.set(k,list);
      for(const s of c.slots)remember(seen,s);
    }
  }
  const totals=[...sessions.values()].reduce((sum,v)=>({hits:sum.hits+v.hits,misses:sum.misses+v.misses}),{hits:0,misses:0});
  return {layout:cohort[2],padRadius:cohort[3],wildRadius:cohort[4],infillLimit:cohort[5],infillChecks:cohort[6],reports:reports.length,...distribution(seen,chunks),
    census:sessionSummary(scans),previewSessions:sessions.size,villagePreviewTotals:sessions.size?totals:null,runtimeAcceptancePassed:false};
}
function summarize(groups){
  assert.ok(groups.length);
  const seen=new Map(),chunks=new Set(),preserved=new Set(),buffers=new Set(),moves=new Map();
  const changed=new Set(),pending=new Set(),farms=new Set(),after=new Set(),village=new Set();
  let pair,seedGroup,layout;
  for(const [control,routed,reload] of groups){
    const a=inspect(control,'control'),b=inspect(routed,'routed'),z=reload&&inspect(reload,'routed');
    const {unwitnessed}=compare(control,routed,reload);
    for(const [side,keys] of Object.entries(unwitnessed))if(keys.length)
      pending.add(side+' 结构生成时段未取证 '+keys.length+' 区块');
    pair??=b.q.pair;seedGroup??=b.q.seedGroup;
    const revision=[b.q.settlements?.padRadius??0,b.q.settlements?.wildRadius??0,b.q.settlements?.infillLimit??0,b.q.settlements?.infillChecks??0];
    layout??=revision;
    assert.deepEqual(revision,layout,'混用选址版本');
    assert.equal(b.q.pair,pair,'混用双世界');assert.equal(b.q.seedGroup,seedGroup);
    evidence(a,false);evidence(b,true);if(z)evidence(z,true);
    const s=b.q.settlements;
    for(const r of s.preserved)if(b.chunks.get(key(r))?.fresh)preserved.add(key(r));
    for(const r of s.buffers)if(b.chunks.get(key(r))?.fresh)buffers.add(key(r));
    for(const r of s.farmConflicts){
      const k=key(r);
      if(moves.has(k))assert.deepEqual(r,moves.get(k),'换址记录变化');
      moves.set(k,r);
      if(!('targetX' in r))changed.add(k+' 冲突点无可用农场位置');
    }
    for(const [k,c] of b.chunks){
      const l=a.chunks.get(k);
      if(!c.fresh||!l?.fresh||c.startsThisSession===false||l.startsThisSession===false)continue;
      chunks.add(k);
      if(c.land.overlap==='UNLOADED')pending.add(k+' 共同引用起点未加载');
      else if(c.land.overlap&&c.land.overlap!=='CLEAR')changed.add(k+' 农场与村庄仍冲突或起点异常');
      for(const id of l.starts)if(id===farm||id.startsWith('minecraft:village_')){
        if(!c.starts.includes(id))changed.add(k+' 缺少 '+id);
        else if(id!==farm)village.add(k);
      }
      if(c.starts.includes(farm)){
        assert.equal(c.farms?.length,1,'缺少完整小农场');
        const f=c.farms[0];
        assert.ok(Array.isArray(f.soilLoss),'缺少田地明细');
        if(s.wildRadius)assert.ok(f.access,'缺少农场通路');
        const [x,,y]=f.origin;
        if(!moves.has(k)&&(x!==c.x*16||y!==c.z*16))pending.add(k+' 需导出换址时的报告');
        const state=site(f,'routed',routed.gameTime);
        if(s.wildRadius&&state.arrival==='CLAIMED')assert.equal(state.firstAccess,'CLEAR','认岗前缺少通行证据');
        for(const msg of state.changed)changed.add(k+' '+msg);
        for(const msg of state.pending)pending.add(k+' '+msg);
        farms.add(k);
        const re=z?.chunks.get(k);
        if(re){
          assert.equal(re.farms?.length,1);
          const r=re.farms[0];
          assert.deepEqual(r.origin,f.origin);assert.equal(r.rotation,f.rotation);
          if(s.wildRadius)assert.ok(r.access,'缺少重载农场通路');
          const check=site(r,'routed',reload.gameTime);
          for(const msg of check.changed)changed.add(k+' 重载 '+msg);
          for(const msg of check.pending)pending.add(k+' 重载 '+msg);
          if(f.farmers.length&&r.farmers.length){
            assert.equal(r.farmers[0].id,f.farmers[0].id);
            checkRest(f.farmers[0],r.farmers[0],routed.gameTime);
            if(state.firstAccess!==undefined)assert.equal(check.firstAccess,state.firstAccess,'首次通行记录变化');
            if(state.stationWorkAt!==undefined)assert.equal(check.stationWorkAt,state.stationWorkAt,'首次到岗记录变化');
          }
          if(s.wildRadius&&check.stationWorkAt===undefined)pending.add(k+' 重载时尚无原站实际工作证据');
          after.add(k);
        }
      }
      for(const proposal of c.slots)remember(seen,proposal);
    }
  }
  const sample=distribution(seen,chunks);
  const {decisions,open}=sample,byLand={},actual={CITY:0,VILLAGE:0,WILD:0,UNKNOWN:0},doors=[];
  for(const [land,row] of Object.entries(sample.table))byLand[land]=row.slots;
  for(const s of seen.values())if(s.matches){
    const land=s.land??'UNKNOWN';
    doors.push({x:s.placedX,y:s.placedY,z:s.placedZ,kind:s.door,land});
    actual[land]++;
  }
  if(sample.unexplained)pending.add('缺少已消费候选的拒绝原因');
  if(!chunks.size)pending.add('缺少双方同址新区块');
  if(!village.size)pending.add('缺少保留的村庄起点');
  if(!farms.size||after.size<farms.size)pending.add('缺少农场或重载');
  if(!preserved.size||!buffers.size)pending.add('缺少原址保护或相邻避让证据');
  if(![...moves.values()].some(r=>'targetX' in r&&farms.has(key(r))))pending.add('尚未核实一次成功换址');
  if(!actual.CITY||!actual.VILLAGE||!decisions.WILDERNESS)pending.add('缺少城市门、村庄门或野外拒绝样本');
  if(actual.UNKNOWN||open)pending.add('落门区域未知或仍在等待');
  return {runtimeAcceptancePassed:false,pairedFreshChunks:chunks.size,protected:preserved.size,buffered:buffers.size,
    villageStarts:village.size,farms:farms.size,reloadedFarms:after.size,conflicts:[...moves.values()],
    slots:seen.size,byLand,decisions,open,actual,doors,
    sample,observedSettlementShare:sample.observedSettlementShare,
    changed:[...changed],pending:[...pending]};
}
// Only for deliberately selected ticket windows. These are biased; do not
// report doors per thousand chunks or merge with the ordinary field sample.
function targets(layout,report){
  const {q,slots,chunks}=inspect(report,'routed');
  assert.ok(q.settlements?.wildRadius,'需要新版野外选址');
  locate(report,layout);
  const windows=layout.windows.filter(w=>w.centerX===q.centerX&&w.centerZ===q.centerZ);
  assert.equal(windows.length,1,'抽样中心重复');
  const w=windows[0];
  const predicted=w.slots.filter(s=>s.wildTicket&&s.spaced&&distance(s.x>>4,s.z>>4,w.centerX,w.centerZ)<=4)
    .map(s=>({id:s.id,x:s.x,z:s.z,door:s.door,shortPads:prefix(s.pads,s.x,s.z,q.settlements.wildRadius,q.settlements.wildLimit)}));
  assert.ok(predicted.length&&w.ticketTargets?.length,'请选择定向窗口');
  assert.deepEqual(w.ticketTargets,predicted,'目标清单变化');
  const observations=predicted.map(p=>{
    const slot=slots.get(p.id),chunk=chunks.get((p.x>>4)+','+(p.z>>4));
    if(!slot)return {...p,outcome:'NOT_OBSERVED'};
    const outcome=!chunk.fresh?'PRIOR_CHUNK':!slot.land||slot.land==='UNRESOLVED'?'UNKNOWN':
      slot.land!=='WILD'?'NOT_WILD':slot.matches?'PLACED':!slot.attempted?'PENDING':
      slot.decision==='UNOBSERVED'?'UNKNOWN':'REFUSED';
    return {...p,outcome,land:slot.land,decision:slot.decision,probes:slot.probes,
      ...(slot.matches?{position:[slot.placedX,slot.placedY,slot.placedZ]}:{})};
  });
  return {targetedOnly:true,runtimeAcceptancePassed:false,observations};
}
module.exports={summarize,field,targets};
if(require.main===module){
  const paths=process.argv.slice(2);
  if(paths[0]==='--targets'){
    assert.equal(paths.length,3,'settlement.cjs --targets layout.json routed.json');
    const samples=targets(JSON.parse(fs.readFileSync(paths[1],'utf8')),parse(fs.readFileSync(paths[2],'utf8')));
    console.log(JSON.stringify(samples,null,2));
    return;
  }
  if(paths[0]==='--field'){
    const report=field(paths.slice(1).map(p=>parse(fs.readFileSync(p,'utf8'))));
    console.log(JSON.stringify(report,null,2));
    return;
  }
  const step=paths[0]==='--reload'?3:2;
  if(step===3)paths.shift();
  assert.ok(paths.length&&paths.length%step===0,'settlement.cjs [--reload] A.json B.json [B-reload.json] ...');
  const groups=[];
  while(paths.length)groups.push(paths.splice(0,step).map(p=>parse(fs.readFileSync(p,'utf8'))));
  const result=summarize(groups);console.log(JSON.stringify(result,null,2));
  if(result.changed.length)process.exitCode=1;
  else if(result.pending.length)process.exitCode=2;
}
