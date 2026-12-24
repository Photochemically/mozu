'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {ID,inspect}=require('./pumpkin-check.cjs'),{pumpkin}=require('./dark-check.cjs');
const ns='born_in_chaos_v1:',dimension='dimdoors:dungeon_pockets';
function initial(t){
  const a={state:'ARMED',source:{dimension,x:-16,y:48,z:602},pocket:7,stageAdmissions:[],
    ecologyV1:{tier:t,bossEnabled:t===5,bossReserve:t===5?12:0,guardPoints:[0,0,3,7,15,14][t],
      coreProtected:true,followerSpent:0,followerLimit:0}};
  const p={id:'p',phase:'READY',seedExact:'9223372036854775807',structure:ns+'infernal_pumpkin',effectiveTier:t,
    destination:{dimension,nativePocketId:7,arrival:{...a.source,x:3}},recordedDefeatedBossIds:[],pumpkinTrigger:a};
  p.selection={id:ID,target:p.structure,provider:'BIC'};
  const report={reportSchema:2,runtimeAcceptancePassed:false,scope:'p',source:'current_server_memory',portalCount:1,
    ledgerLoadId:'first',gameTime:1,portals:[p],pumpkinInspection:{status:'OBSERVED',pocket:7,
      core:ns+'infernal_evil_pumpkin_s',support:'minecraft:grass_block',clearAbove:true,lockedCells:4}};
  const build={runtimeAcceptancePassed:false,reportSchema:1,state:'READY',portalPhaseAtFinish:'READY',
    portal:p.id,plannedPieceCount:1,seed:p.seedExact,structure:p.structure};
  if(t>1){
    const waves=t===4?1:0,battle=a.ecologyV1.guardPoints,roles=t===2?{melee:3}:t===3?{melee:3,ranged:2}:{elite:1,melee:3,ranged:2};
    const n=Object.values(roles).reduce((x,y)=>x+y),spent=t<4?battle:12;
    p.reinforcements={openingBudget:battle-waves*3,waveLimit:waves,reservedPoints:waves*3,battlePoints:battle,
      wavesClaimed:0,pointsSpent:0};
    build.encounterBudget={positions:8,retainedHostiles:0,budget:battle-waves*3,battlePoints:battle,reservedPoints:3*waves,
      reinforcementWaves:waves,placedRoles:roles,placedMembers:n,plannedMembers:n,placedMechanicPoints:t<4?0:1,
      usedPoints:spent,plannedPoints:spent,refundedPoints:0};
  }
  return [report,build];
}
test('five opening grades require a loaded four-cell lock and preserve large seeds',()=>{
  for(let t=1;t<=5;t++){
    const [r,b]=initial(t);
    assert.equal(inspect(r,b).tier,t);
    assert.throws(()=>inspect(r,{...b,seed:'9223372036854775808'}));
    r.pumpkinInspection.status='UNLOADED';
    assert.equal(inspect(r).inspection,'UNLOADED');
    assert.throws(()=>inspect(r,b));
  }
});
test('reject a moved altar, blocked core, lost lock, denied guard slot or an extra boss',()=>{
  for(const change of [(p,b,c)=>c.lockedCells--,(p,b,c)=>c.clearAbove=false,(p,b,c)=>c.core='minecraft:air',
      p=>p.pumpkinTrigger.source.z++,p=>p.pumpkinTrigger.ecologyV1.bossEnabled=true,p=>p.pumpkinTrigger.state='CLAIMED',
      p=>p.reinforcements.pointsSpent++,(_,b)=>b.placedMembers--,(_,b)=>b.placedMechanicPoints++,(_,b)=>b.placedRoles.boss=1]){
    const [r,b]=initial(4);
    change(r.portals[0],b.encounterBudget,r.pumpkinInspection);
    assert.throws(()=>inspect(r,b));
  }
});
function finale(branch){
  const [r]=initial(5),p=r.portals[0],a=p.pumpkinTrigger,lord=branch==='LORD';
  const types=lord?['lords_felsteed','lord_pumpkinhead_withouta_horse','lord_the_headless','lord_pumpkinhead_head']:
    ['felsteed','sir_pumpkinhead_without_horse','sir_the_headless','pumpkinhead'];
  r.pumpkinInspection={status:'UNLOADED'};
  const limit=lord?24:12,cost=lord?3:1;
  Object.assign(a.ecologyV1,{coreProtected:false,followerLimit:limit,followerSpent:cost});
  Object.assign(a,{branch,state:'JOINED',encounterId:'bic_pumpkin_'+branch.toLowerCase(),rootUuid:'root',
    rootType:ns+branch.toLowerCase()+'_pumpkinhead',acceptedHeadDeathUuid:'HEAD',defeated:true,
    stageAdmissions:['MOUNT','RIDER','BODY','HEAD'].map((role,i)=>({role,type:ns+types[i],
      entityUuid:role,parentUuid:i<2?'root':'RIDER',attempts:1,status:'JOINED'})),
    minions:{totalLimit:limit,liveLimit:limit/3,pending:0,occupied:0,confirmed:1,attempts:3,refused:1,blocked:1,
      members:[{parentUuid:'RIDER',entityUuid:'f',type:ns+(lord?'mrs_pumpkin':'mr_pumpkin'),cost,state:'KILLED'}]},
    rewardV1:{head:'HEAD',type:ns+types[3],stage:'FINAL',cancelledAtObservation:false,proposedItems:{'born_in_chaos_v1:bagof_candy':1}}});
  p.recordedDefeatedBossIds=[a.encounterId];
  return [r,{...structuredClone(r),ledgerLoadId:'second'}];
}
test('both final branches keep paid removals through a genuine reload without assuming pickup',()=>{
  for(const branch of ['SIR','LORD']){
    const pair=finale(branch);
    assert.equal(pumpkin(pair).pickupVerified,false);
    for(const edit of [a=>a.minions.members[0].parentUuid='other',a=>a.minions.members[0].cost++,
        a=>a.minions.members[0].entityUuid='other',a=>a.stageAdmissions[2].parentUuid='root',
        a=>a.ecologyV1.followerSpent=0,a=>a.minions.blocked++,a=>a.minions.pending++,
        a=>{a.minions.members[0].state='ACTIVE';a.minions.occupied=1;}]){
      const bad=structuredClone(pair);edit(bad[1].portals[0].pumpkinTrigger);
      assert.throws(()=>pumpkin(bad));
    }
  }
});
test('weighted cost still binds after retirement and the same bruiser cannot produce two dunces',()=>{
  const [r]=finale('LORD'),a=r.portals[0].pumpkinTrigger,m=a.minions,member=m.members[0];
  for(let i=1;i<=8;i++)m.members.push({...member,entityUuid:'f'+i});
  m.confirmed+=8;m.attempts+=8;a.ecologyV1.followerSpent=27;
  assert.throws(()=>inspect(r));
  Object.assign(member,{type:ns+'pumpkin_bruiser',state:'SPENT'});
  const child={...member,type:ns+'pumpkin_dunce',parentUuid:'f',state:'KILLED',cost:1};
  m.members[1]={...child,entityUuid:'f1'};
  m.members[2]={...child,entityUuid:'f2'};
  a.ecologyV1.followerSpent=23;
  assert.throws(()=>inspect(r));
  m.members[2].parentUuid='root';
  assert.equal(inspect(r).points,23);
});

const {diagnose,compare}=require('./pumpkin-recovery-check.cjs');
function claim(step){
  const [r]=initial(5),p=r.portals[0],a=p.pumpkinTrigger;
  p.participants=['one','two'].map(player=>({player,presence:'ACTIVE',temporarilyInLivingSpace:false}));
  Object.assign(a,{state:'CLAIMED',operatorUuid:'one',admissionStep:step,rootUuid:'r',rootType:ns+'sir_pumpkinhead',
    branch:'SIR',encounterId:'bic_pumpkin_sir',defeated:false});
  a.ecologyV1.followerLimit=12;
  r.pumpkinInspection.trackedV1=[{role:'ROOT',entityUuid:'r',evidence:'NOT_OBSERVED'}];
  return r;
}
function live(){
  const r=claim('ADMISSION'),a=r.portals[0].pumpkinTrigger,c=r.pumpkinInspection;
  a.state='JOINED';a.ecologyV1.coreProtected=false;c.core='minecraft:air';c.lockedCells=0;
  c.trackedV1[0].evidence='LIVE';
  a.minions={totalLimit:12,liveLimit:4,attempts:1,blocked:0,refused:0,pending:1,confirmed:0,occupied:1,
    members:[{parentUuid:'r',entityUuid:'m',state:'PENDING',type:ns+'mr_pumpkin',cost:1}]};
  a.ecologyV1.followerSpent=1;
  c.trackedV1.push({role:'FOLLOWER',entityUuid:'m',evidence:'NOT_OBSERVED'});
  return r;
}
test('only the prepared phase and a loaded intact column warrant a site check',()=>{
  const r=claim('PREPARED');
  assert.equal(diagnose(r).assessment,'CHECK_SITE_BEFORE_RESTORE');
  assert.equal(diagnose(r).active,2);
  assert.throws(()=>inspect(r));
  assert.equal(compare(r,initial(5)[0]).after.state,'ARMED');
  r.pumpkinInspection.status='UNLOADED';
  assert.equal(diagnose(r).assessment,'HOLD');
  assert.throws(()=>compare(r,initial(5)[0]));
  const u=claim('ADMISSION');
  assert.equal(diagnose(u).assessment,'HOLD');
  assert.throws(()=>compare(u,initial(5)[0]));
  u.pumpkinInspection.trackedV1[0].evidence='LIVE';
  assert.equal(diagnose(u).assessment,'RECONCILE_ORIGINALS');
  assert.equal(compare(u,live()).after.pending,1);
});
test('missing, retired, mismatched and live entities cannot be conflated after reload',()=>{
  const r=live(),s=structuredClone(r),m=s.portals[0].pumpkinTrigger.minions;
  s.ledgerLoadId='next';s.portals[0].participants[0].presence='DISCONNECTED';
  assert.equal(diagnose(r).assessment,'HOLD');assert.throws(()=>inspect(r));
  for(const evidence of ['MISMATCH','OTHER_DIMENSION','RETIRED_PRESENT']){
    s.pumpkinInspection.trackedV1[1].evidence=evidence;
    assert.equal(diagnose(s).assessment,'MANUAL_REVIEW');assert.throws(()=>compare(r,s));
  }
  s.pumpkinInspection.trackedV1[1].evidence='LIVE';
  assert.equal(diagnose(s).observedPending,1);
  m.members[0].state='ACTIVE';m.pending=0;m.confirmed=1;
  assert.ok(compare(r,s).ledgerReloaded);
  assert.equal(inspect(s).points,1);
  assert.throws(()=>compare(s,r));
  for(const edit of [x=>x.portals[0].pumpkinTrigger.operatorUuid='two',x=>x.pumpkinInspection.trackedV1.pop(),
    x=>x.pumpkinInspection.trackedV1[1].entityUuid='r',x=>x.portals[0].participants.shift(),
    x=>x.portals[0].pumpkinTrigger.minions.members[0].parentUuid='other']){
    const bad=structuredClone(s);edit(bad);assert.throws(()=>compare(r,bad));
  }
});
test('terminal receipts bind the operator, including after the original player exits',()=>{
  const pair=finale('LORD');
  for(const r of pair){
    const p=r.portals[0],a=p.pumpkinTrigger;
    p.participants=['one','two'].map(player=>({player,presence:'EXITED',temporarilyInLivingSpace:false}));
    a.operatorUuid='one';a.admissionStep='ADMISSION';
    r.pumpkinInspection.trackedV1=[{role:'ROOT',entityUuid:'root'},...a.stageAdmissions,
      {role:'FOLLOWER',entityUuid:'f'}].map(({role,entityUuid})=>({role,entityUuid,evidence:'NOT_OBSERVED'}));
  }
  pumpkin(pair);
  pair[1].portals[0].pumpkinTrigger.operatorUuid='two';
  assert.throws(()=>pumpkin(pair));
});
test('two visitors, exactly one observed operator and the same surviving teammate after a real reload',()=>{
  const {cooperative}=require('./pumpkin-recovery-check.cjs');
  const [start]=initial(5),s=live(),p=s.portals[0],m=p.pumpkinTrigger.minions;
  start.portals[0].participants=structuredClone(p.participants);
  m.members[0].state='ACTIVE';m.pending=0;m.confirmed=1;
  s.pumpkinInspection.trackedV1[1].evidence='LIVE';
  const r=structuredClone(s);r.ledgerLoadId='second';r.portals[0].participants[0].presence='EXITED';
  assert.equal(cooperative(start,s,r).teammateReturned,true);
  for(const edit of [x=>x.ledgerLoadId='first',x=>x.portals[0].participants[1].player='substitute',
    x=>x.portals[0].participants[0].presence='ACTIVE',x=>x.portals[0].participants[1].temporarilyInLivingSpace=true,
    x=>x.pumpkinInspection.trackedV1[0].evidence='NOT_OBSERVED',x=>x.pumpkinInspection.core=ns+'infernal_evil_pumpkin_s']){
    const bad=structuredClone(r);edit(bad);assert.throws(()=>cooperative(start,s,bad));
  }
  start.portals[0].participants.pop();
  assert.throws(()=>cooperative(start,s,r));
});
test('an interrupted successor cannot issue followers or be silently replaced on reload',()=>{
  const [r,s]=finale('LORD');
  const a=r.portals[0].pumpkinTrigger;
  a.stageAdmissions[1].status='PENDING';
  assert.throws(()=>diagnose(r));
  a.stageAdmissions.length=2;
  delete a.rewardV1;delete a.acceptedHeadDeathUuid;a.defeated=false;
  r.portals[0].recordedDefeatedBossIds=[];
  assert.throws(()=>diagnose(r));
  a.minions.members[0].parentUuid='root';
  assert.equal(diagnose(r).assessment,'MANUAL_REVIEW');
  const copy=structuredClone(r);
  copy.portals[0].pumpkinTrigger.stageAdmissions[1].entityUuid='new';
  assert.throws(()=>compare(r,copy));
  assert.throws(()=>compare(s,r));
});
