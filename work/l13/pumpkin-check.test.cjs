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
