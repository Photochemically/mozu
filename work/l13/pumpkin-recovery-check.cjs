'use strict';
// No edits, no automatic recovery. Evidence is restricted to loaded entities and one server snapshot.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {parse}=require('./field-check.cjs');
const {inspect,evidence}=require('./pumpkin-check.cjs');

function diagnose(r){
  const summary=inspect(r,undefined,true);
  assert.equal(summary.tier,5);
  const p=r.portals[0],a=p.pumpkinTrigger,c=r.pumpkinInspection;
  const rows=evidence(a,c);
  const pending=new Set([...(a.state==='CLAIMED'?[a.rootUuid]:[]),
    ...a.stageAdmissions.filter(s=>s.status==='PENDING').map(s=>s.entityUuid),
    ...(a.minions?.members||[]).filter(m=>m.state==='PENDING').map(m=>m.entityUuid)]);
  const observed=rows||[];
  const conflicts=observed.filter(x=>['OTHER_DIMENSION','MISMATCH','RETIRED_PRESENT'].includes(x.evidence));
  const verified=observed.filter(x=>pending.has(x.entityUuid)&&x.evidence==='LIVE').length;
  const visitors=p.participants||[];
  for(const v of visitors){
    assert.ok(v.player&&['ENTERING','ACTIVE','DISCONNECTED','AWAITING_RESPAWN','EXITED'].includes(v.presence));
    assert.equal(typeof v.temporarilyInLivingSpace,'boolean');
  }
  assert.equal(new Set(visitors.map(v=>v.player)).size,visitors.length);
  let assessment='NO_PENDING';
  if(conflicts.length||rows===null)assessment='MANUAL_REVIEW';
  else if(a.admissionStep==='PREPARED'){
    const core=c.core==='minecraft:air'||c.core==='born_in_chaos_v1:infernal_evil_pumpkin_s';
    assessment=observed[0].evidence==='NOT_OBSERVED'&&c.status==='OBSERVED'&&c.clearAbove&&
      c.support==='minecraft:grass_block'&&core?'CHECK_SITE_BEFORE_RESTORE':'HOLD';
  }else if(pending.size)assessment=verified?'RECONCILE_ORIGINALS':'HOLD';
  return {...summary,branch:a.branch,operatorRecorded:!!a.operatorUuid,step:a.admissionStep,assessment,
    participants:visitors.length,active:visitors.filter(v=>v.presence==='ACTIVE'&&!v.temporarilyInLivingSpace).length,
    pending:pending.size,observedPending:verified,conflicts:conflicts.length,
    unobserved:rows===null?null:rows.filter(x=>x.evidence==='NOT_OBSERVED').length};
}
function compare(first,second){
  const before=diagnose(first),after=diagnose(second);
  assert.ok(first.gameTime<=second.gameTime);
  const p=first.portals[0],q=second.portals[0],a=p.pumpkinTrigger,b=q.pumpkinTrigger;
  for(const k of ['id','destination','selection','seedExact'])assert.deepEqual(p[k],q[k]);
  assert.deepEqual(a.source,b.source);
  assert.equal(before.conflicts+after.conflicts,0);
  if(a.state!=='ARMED'){
    if(b.state==='ARMED'){
      assert.equal(before.assessment,'CHECK_SITE_BEFORE_RESTORE');
      assert.equal(after.inspection,'OBSERVED');
    }else{
      for(const k of ['rootUuid','branch','operatorUuid'])assert.equal(a[k],b[k]);
      if(a.admissionStep==='ADMISSION')assert.equal(b.admissionStep,a.admissionStep);
      if(a.state==='JOINED')assert.equal(b.state,'JOINED');
      if(a.acceptedHeadDeathUuid){
        assert.equal(b.acceptedHeadDeathUuid,a.acceptedHeadDeathUuid);
        assert.equal(b.minions.members.length,a.minions.members.length);
      }
      if(a.defeated)assert.equal(b.defeated,true);
      if(a.rewardV1){
        assert.ok(b.rewardV1);
        for(const key of ['head','type','proposedItems','cancelledAtObservation'])
          assert.deepEqual(a.rewardV1[key],b.rewardV1[key]);
      }
      for(const x of a.stageAdmissions){
        const y=b.stageAdmissions.find(s=>s.role===x.role);assert.ok(y);
        assert.equal(x.entityUuid,y.entityUuid);
        assert.ok(y.attempts>=x.attempts);
        if(x.status==='JOINED')assert.deepEqual(x,y);
        if(x.status==='PENDING')assert.ok(['PENDING','JOINED'].includes(y.status));
      }
      if(a.minions){
        assert.ok(b.minions.attempts>=a.minions.attempts&&b.minions.refused>=a.minions.refused);
      }
      for(const x of a.minions?.members||[]){
        const y=b.minions.members.find(s=>s.entityUuid===x.entityUuid);assert.ok(y);
        assert.deepEqual({...x,state:y.state},y);
        if(x.state!=='PENDING')assert.notEqual(y.state,'PENDING');
        if(x.state==='KILLED'&&x.type.endsWith(':pumpkin_bruiser'))assert.ok(['KILLED','SPENT'].includes(y.state));
        else if(!['ACTIVE','PENDING'].includes(x.state))assert.equal(y.state,x.state);
      }
      assert.ok(after.points>=before.points);
    }
  }
  return {before,after,ledgerReloaded:first.ledgerLoadId!==second.ledgerLoadId,runtimeAcceptancePassed:false};
}
// This proves shared ledger identity and a surviving teammate's access, not packet timing.
function cooperative(start,summoned,resumed){
  const first=compare(start,summoned),next=compare(summoned,resumed);
  assert.equal(first.ledgerReloaded,false);
  assert.equal(next.ledgerReloaded,true,'需要重新读取存档');
  assert.equal(first.before.state,'ARMED');
  assert.equal(first.before.inspection,'OBSERVED');
  const active=r=>new Set(r.portals[0].participants.filter(v=>v.presence==='ACTIVE'&&!v.temporarilyInLivingSpace).map(v=>v.player));
  const original=active(start),together=active(summoned),remaining=active(resumed);
  const winner=summoned.portals[0].pumpkinTrigger.operatorUuid;
  assert.ok(winner&&original.has(winner)&&together.has(winner)&&!remaining.has(winner),'需要记录触发者及其离场');
  const exit=resumed.portals[0].participants.find(v=>v.player===winner);
  assert.ok(['DISCONNECTED','EXITED'].includes(exit.presence)&&!exit.temporarilyInLivingSpace);
  assert.ok([...original].some(id=>id!==winner&&together.has(id)&&remaining.has(id)),'需要同一位队友重进');
  for(const r of [summoned,resumed]){
    const a=r.portals[0].pumpkinTrigger;
    assert.equal(inspect(r).state,'JOINED');
    assert.equal(a.stageAdmissions.length,0,'请在首领转阶段前完成对照');
    assert.equal(r.pumpkinInspection.status,'OBSERVED');
    assert.equal(r.pumpkinInspection.core,'minecraft:air');
    assert.ok(r.pumpkinInspection.trackedV1.some(x=>x.role==='ROOT'&&x.evidence==='LIVE'),'需在原首领附近导出');
  }
  return {branch:first.after.branch,initialVisitors:original.size,sameOperator:true,sameRoot:true,
    teammateReturned:true,ledgerReloaded:true,runtimeAcceptancePassed:false};
}
module.exports={diagnose,compare,cooperative};
if(require.main===module){
  const files=process.argv.slice(2);
  const coop=files[0]==='--coop';
  if(coop)files.shift();
  assert.ok(coop?files.length===3:files.length===1||files.length===2,
    'node pumpkin-recovery-check.cjs 单门快照.json [后续同门快照.json] 或 --coop 触发前.json 入场后.json 队友重进.json');
  const reports=files.map(f=>parse(fs.readFileSync(f,'utf8')));
  console.log(JSON.stringify(coop?cooperative(...reports):reports.length===1?diagnose(reports[0]):compare(...reports),null,2));
}
