'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),{compare}=require('./seven-save-check.cjs');
function sample(){
  const id='00000000-0000-0000-0000-ffffffffffff',key=[0,0,65535,-1],name='dungeons_arise:keep_kayra';
  const dimension='dimdoors:dungeon_pockets',bounds=[-1,0,0,10,511,25],seed='8922345678910001111';
  const p={Id:key,Structure:name,Tier:5,Seed:seed,Phase:'READY',HasArrived:1,Participants:[{State:'EXITED'}],
    DefeatedBosses:[],Exits:[],Destination:{Dimension:dimension,Bounds:bounds,Pocket:7}};
  const data={Target:name,Portal:key,Tier:5,Pocket:7,Total36:1000,InitialV1:{Stock36:500},
    Sites:[{X:0,Y:98,Z:2,Table:'original',Used:1,Final:1,Goods:[72],Paid:2}]};
  const audit={scope:id,source:'current_server_memory',reportSchema:2,ledgerLoadId:'before',gameTime:18,
    capturedAtUtc:'2026-12-23T18:00:00Z',portals:[{id,structure:name,effectiveTier:5,phase:'READY',seedExact:seed,
      destination:{dimension,bounds,nativePocketId:7},exits:[],recordedDefeatedBossIds:[]}],
    buildingLoot:{status:'registered',mode:'tiers',target:name,signedSites:1,usedSites:1,truncated:false,cap36:1000,
      initial:{initialStock36:500},remaining36:356,pendingSites:0,supply36:0,goods36:572,gemDebits:2,
      used:[{x:0,y:98,z:2,table:'original',finalized:true,goods36:72,gemPoints:2}]}};
  const next=structuredClone(audit);next.capturedAtUtc='2026-12-23T18:00:12Z';
  return [p,[data],[next,audit]];
}
test('disk agreement is separate from a new load, boss permit and player exit',()=>{
  const rows=sample(),[p,,[last]]=rows;
  assert.deepEqual(compare(...rows).pending,['no_matching_prior_load']);
  last.ledgerLoadId='after';assert.deepEqual(compare(...rows).pending,[]);
  p.BossDropPermit='budget_boss_0';p.Participants[0].State='DISCONNECTED';
  assert.deepEqual(compare(...rows).pending,['exit_unconfirmed','drop_without_final_kill']);
  p.Phase=last.portals[0].phase='FAILED';
  assert.deepEqual(compare(...rows).pending,['not_ready']);
});
test('refuse crossed accounts, exact seed changes, swapped rows, unfinished claims and invalid balances',()=>{
  for(const edit of [(p,a)=>a.Pocket++,(p,a)=>a.Portal=[0,0,65535,0],p=>p.Seed='8922345678910001112',
    (p,a)=>a.Sites[0].Final=0,(p,a)=>a.Sites[0].Paid++,(p,a)=>a.Sites[0].X++,
    (p,a,l)=>l.buildingLoot.remaining36++,(p,a,l)=>l.buildingLoot.truncated=true]){
    const rows=sample();edit(rows[0],rows[1][0],rows[2][0]);assert.throws(()=>compare(...rows));
  }
});
test('a changed source after reload cannot certify persistence even with the same total',()=>{
  const rows=sample();rows[2][0].ledgerLoadId='after';
  rows[2][1].buildingLoot.used[0].table='different';
  assert.deepEqual(compare(...rows).pending,['no_matching_prior_load']);
});
