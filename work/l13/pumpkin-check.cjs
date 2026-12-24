'use strict';
// Compare a v11 scoped server audit with a terminal build, or inspect a live native chain.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {parse}=require('./field-check.cjs');
const ID='expedition_bridge:external_v11/infernal_pumpkin',BIC='born_in_chaos_v1:',DIM='dimdoors:dungeon_pockets';
const COST=new Map(Object.entries({mr_pumpkin:1,pumpkin_dunce:1,pumpkin_bomb:2,senor_pumpkin:2,mrs_pumpkin:3,pumpkin_bruiser:3}));
const TYPES={
  LORD:['lords_felsteed','lord_pumpkinhead_withouta_horse','lord_the_headless','lord_pumpkinhead_head'],
  SIR:['felsteed','sir_pumpkinhead_without_horse','sir_the_headless','pumpkinhead']
};
const roles=['MOUNT','RIDER','BODY','HEAD'];
function count(n){assert.ok(Number.isSafeInteger(n)&&n>=0);return n;}
function validate(p,diagnostic=false){
  const a=p.pumpkinTrigger,e=a.ecologyV1,t=count(p.effectiveTier),d=p.destination,s=a.source;
  assert.ok(t>=1&&t<=5&&p.phase==='READY'&&p.selection.id===ID&&p.selection.provider==='BIC');
  assert.equal(p.structure,BIC+'infernal_pumpkin');
  assert.equal(p.selection.target,p.structure);
  assert.equal(d.dimension,DIM);
  assert.equal(a.pocket,count(d.nativePocketId));
  assert.equal(s.dimension,DIM);
  assert.ok([s.x,s.y,s.z].every(Number.isSafeInteger));
  assert.deepEqual(d.arrival,{...s,x:s.x+19});
  const points=[0,0,3,7,15,14][t],waves=t===4?1:0;
  assert.equal(e.tier,t);assert.equal(e.guardPoints,points);
  assert.equal(e.bossEnabled,t===5);assert.equal(e.bossReserve,t===5?12:0);
  assert.equal(e.coreProtected,a.state!=='JOINED');
  if(t===1)assert.equal(p.reinforcements,undefined);
  else {
    const r=p.reinforcements;
    assert.deepEqual([r.openingBudget,r.battlePoints,r.reservedPoints,r.waveLimit],[points-3*waves,points,3*waves,waves]);
    assert.ok(count(r.wavesClaimed)<=waves&&count(r.pointsSpent)<=3*r.wavesClaimed);
  }
  const stages=a.stageAdmissions;
  assert.ok(Array.isArray(stages));
  if(a.state==='ARMED'){
    for(const key of ['rootUuid','branch','minions','acceptedHeadDeathUuid','rewardV1','rootType','encounterId','defeated','operatorUuid','admissionStep'])
      assert.equal(a[key],undefined);
    assert.deepEqual([e.followerLimit,e.followerSpent,stages,p.recordedDefeatedBossIds],[0,0,[],[]]);
    return [];
  }
  assert.ok(t===5 && ['SIR','LORD'].includes(a.branch)&&a.rootUuid&&
    (a.state==='JOINED'||diagnostic&&a.state==='CLAIMED'),'祭坛未确认入场，请保留现场');
  if(a.operatorUuid!==undefined||a.admissionStep!==undefined){
    assert.ok(a.operatorUuid&&p.participants.filter(x=>x.player===a.operatorUuid).length===1);
    assert.ok(a.admissionStep==='ADMISSION'||a.state==='CLAIMED'&&a.admissionStep==='PREPARED');
  }
  const lord=a.branch==='LORD',limit=lord?24:12,m=a.minions,seen=new Set([a.rootUuid]);
  assert.equal(a.rootType,BIC+(lord?'lord':'sir')+'_pumpkinhead');
  assert.equal(a.encounterId,'bic_pumpkin_'+a.branch.toLowerCase());
  assert.deepEqual(p.recordedDefeatedBossIds,a.defeated?[a.encounterId]:[]);
  if(a.state==='CLAIMED'){
    assert.deepEqual([a.defeated,e.followerLimit,e.followerSpent,stages],[false,limit,0,[]]);
    for(const k of ['minions','acceptedHeadDeathUuid','rewardV1'])assert.equal(a[k],undefined);
    return [];
  }
  assert.ok(stages.length<=4);
  for(const [i,stage] of stages.entries()){
    if(i)assert.equal(stages[i-1].status,'JOINED','未确认的前一形态不能产生后继');
    assert.equal(stage.role,roles[i]);assert.equal(stage.type,BIC+TYPES[a.branch][i]);
    assert.equal(stage.parentUuid,i<2?a.rootUuid:stages[1].entityUuid);
    assert.ok(stage.entityUuid&&!seen.has(stage.entityUuid)&&count(stage.attempts)>=1&&stage.attempts<=3);
    assert.ok(stage.status==='JOINED'||diagnostic&&['PENDING','REFUSED'].includes(stage.status),'存在未确认或被拒绝的转阶段');
    seen.add(stage.entityUuid);
  }
  if(a.defeated||a.acceptedHeadDeathUuid){
    assert.equal(stages.length,4);assert.equal(a.acceptedHeadDeathUuid,stages[3].entityUuid);
    assert.equal(stages[3].status,'JOINED');
  }
  const members=m.members,bruisers=new Set();
  assert.deepEqual([m.totalLimit,m.liveLimit,e.followerLimit],[limit,limit/3,limit]);
  let occupied=0,paid=0,pending=0;
  for(const x of members){
    assert.ok(x.entityUuid&&!seen.has(x.entityUuid)&&x.type.startsWith(BIC));
    const kind=x.type.slice(BIC.length);
    assert.ok(COST.has(kind)&&lord===(kind!=='mr_pumpkin'));
    assert.equal(x.cost,COST.get(kind));paid+=x.cost;
    assert.ok(['ACTIVE','KILLED','REMOVED','SPENT'].includes(x.state)||diagnostic&&x.state==='PENDING','存在未确认的仆从');
    assert.ok(x.parentUuid && (x.parentUuid===a.rootUuid ||
      stages[1]?.status==='JOINED'&&x.parentUuid===stages[1].entityUuid ||
      kind==='pumpkin_bomb'&&stages[3]?.status==='JOINED'&&x.parentUuid===stages[3].entityUuid ||
      kind==='pumpkin_dunce'&&bruisers.delete(x.parentUuid)));
    if(x.state==='SPENT'){assert.equal(kind,'pumpkin_bruiser');bruisers.add(x.entityUuid);}
    if(x.state==='PENDING')pending++;
    if(x.state==='ACTIVE'||x.state==='PENDING')occupied++;
    seen.add(x.entityUuid);
  }
  assert.equal(m.pending,pending);assert.equal(m.confirmed,members.length-pending);assert.equal(m.occupied,occupied);
  assert.equal(count(m.attempts),count(m.blocked)+count(m.refused)+members.length);
  assert.ok(occupied<=m.liveLimit&&paid<=limit);assert.equal(e.followerSpent,paid);
  return members;
}
function evidence(a,check){
  if(a.state==='ARMED'){assert.equal(check.trackedV1,undefined);return [];}
  if(!a.operatorUuid&&check.trackedV1===undefined)return null;
  const wanted=new Map([[a.rootUuid,'ROOT'],...a.stageAdmissions.map(s=>[s.entityUuid,s.role]),
    ...(a.minions?.members||[]).map(m=>[m.entityUuid,'FOLLOWER'])]);
  assert.equal(check.trackedV1.length,wanted.size);
  for(const row of check.trackedV1){
    assert.ok(wanted.has(row.entityUuid)&&wanted.get(row.entityUuid)===row.role);
    wanted.delete(row.entityUuid);
    assert.ok(['NOT_OBSERVED','OTHER_DIMENSION','MISMATCH','NOT_LIVE','LIVE','RETIRED_PRESENT'].includes(row.evidence));
  }
  return check.trackedV1;
}
function inspect(report,build,diagnostic=false){
  assert.ok(report.source==='current_server_memory'&&report.reportSchema===2&&report.ledgerLoadId&&
    report.runtimeAcceptancePassed===false&&report.portalCount===1&&report.portals.length===1);
  const p=report.portals[0],t=p.effectiveTier,a=p.pumpkinTrigger;
  assert.ok(report.scope&&report.scope===p.id);count(report.gameTime);
  const members=validate(p,diagnostic),check=report.pumpkinInspection;
  const tracked=evidence(a,check);
  if(!diagnostic&&tracked)for(const row of tracked){
    assert.ok(!['MISMATCH','OTHER_DIMENSION','RETIRED_PRESENT'].includes(row.evidence),'存在跨实例或残留实体');
    if(row.evidence==='LIVE'){
      if(row.role==='FOLLOWER')assert.equal(members.find(m=>m.entityUuid===row.entityUuid).state,'ACTIVE');
      else if(a.defeated)assert.fail('击败后仍观测到存活的首领链实体');
    }
  }
  const summary={portal:p.id,tier:t,state:a.state,members:members.length,points:a.ecologyV1.followerSpent,
    inspection:check.status,runtimeAcceptancePassed:false};
  if(check.status==='OBSERVED'){
    assert.equal(check.pocket,a.pocket);
    if(a.state==='ARMED'){
      assert.equal(check.core,BIC+'infernal_evil_pumpkin_s');assert.equal(check.support,'minecraft:grass_block');
      assert.equal(check.clearAbove,true);assert.equal(check.lockedCells,4);
    }else assert.equal(check.lockedCells,a.state==='CLAIMED'?4:0);
  }else assert.equal(check.status,'UNLOADED','口袋身份未确认');
  if(!build)return summary;
  assert.equal(check.status,'OBSERVED','请在祭坛附近导出初始快照');
  assert.equal(a.state,'ARMED');
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'&&build.portalPhaseAtFinish==='READY');
  assert.equal(build.portal,p.id);assert.equal(build.structure,p.structure);
  assert.equal(build.plannedPieceCount,1);assert.match(p.seedExact,/^-?\d+$/);assert.equal(build.seed,p.seedExact);
  const b=build.encounterBudget;
  if(t===1)assert.equal(b,undefined);
  else {
    const r=p.reinforcements;
    assert.deepEqual([b.budget,b.battlePoints,b.reservedPoints,b.reinforcementWaves,b.positions,b.retainedHostiles],
      [r.openingBudget,r.battlePoints,r.reservedPoints,r.waveLimit,8,0]);
    assert.equal(count(r.wavesClaimed),0);
    const limits={melee:4,ranged:t>=3?2:0,elite:t<4?0:t===4?1:2};
    let n=0,total=0;
    for(const [role,k] of Object.entries(b.placedRoles)){
      assert.ok(count(k)<=limits[role]);n+=k;total+=k*({melee:1,ranged:2,elite:4})[role];
    }
    assert.ok(b.placedRoles[t===2?'melee':t===3?'ranged':'elite']>0);
    assert.equal(n,b.placedMembers);assert.equal(n,b.plannedMembers);
    assert.equal(total+count(b.placedMechanicPoints),b.usedPoints);
    assert.ok(b.usedPoints<=b.budget&&b.usedPoints===b.plannedPoints&&b.refundedPoints===0);
    summary.guards=n;summary.guardPointsUsed=b.usedPoints;
  }
  return summary;
}
module.exports={ID,validate,inspect,evidence};
if(require.main===module){
  const args=process.argv.slice(2);
  assert.ok(args.length===1||args.length===2,'node pumpkin-check.cjs 指定实例快照.json [首次生成报告.json]');
  console.log(JSON.stringify(inspect(...args.map(file=>parse(fs.readFileSync(file,'utf8')))),null,2));
}
