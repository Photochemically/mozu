'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),{compare}=require('./seven-save-check.cjs');
test('quarantined never-arrived visitor retains the draw without excusing other pending routes',()=>{
  const {classifyTravel}=require('./seven-save-check.cjs');
  const player=[0,0,0,1],door=[0,0,0,2],site={Dimension:'minecraft:overworld',X:1,Y:2,Z:3};
  const p={Id:door,Phase:'FAILED',Kind:'EXPLORATION',HasArrived:0,Entrance:site,Exits:[],
    Participants:[{Player:player,State:'DISCONNECTED'}],ReturnAnchors:[{Player:player,Site:site}],
    Destination:{Dimension:'dimdoors:dungeon_pockets',Bounds:[0,0,0,16,16,16],Arrival:{...site,Dimension:'dimdoors:dungeon_pockets'}}};
  const op={Id:[0,0,0,3],Portal:door,Player:player,State:'PREPARED',Outcome:'DESTINATION',
    Route:'EXPLORATION_ENTER',Anchor:site,Source:site};
  const data={Schema:7,Travel:[op],Portals:[p]};
  const json=JSON.stringify(data);
  assert.deepEqual(classifyTravel(data),{heldBeforeArrival:1,otherPending:0,landed:0});
  assert.equal(JSON.stringify(data),json);
  for(const change of [t=>t.Portals[0].HasArrived=1,t=>t.Portals[0].Participants[0].State='ACTIVE',
      t=>t.Travel[0].Landing=p.Destination.Arrival,t=>t.Travel[0].Outcome='LIMBO',
      t=>t.Portals[0].Phase='READY',t=>t.Travel[0].Source.X=0,t=>t.Portals[0].Participants=[]]){
    const copy=JSON.parse(json);change(copy);
    assert.equal(classifyTravel(copy).otherPending,1);
  }
  op.State='LANDED';op.Landing=p.Destination.Arrival;
  assert.deepEqual(classifyTravel(data),{heldBeforeArrival:0,otherPending:1,landed:1});
});
function sample(){
  const id='00000000-0000-0000-0000-ffffffffffff',key=[0,0,65535,-1],name='dungeons_arise:keep_kayra';
  const dimension='dimdoors:dungeon_pockets',bounds=[-1,0,0,10,511,25],seed='8922345678910001111';
  const p={Id:key,Structure:name,Tier:5,Seed:seed,Phase:'READY',HasArrived:1,Participants:[{State:'EXITED'}],
    DefeatedBosses:[],Exits:[],Destination:{Dimension:dimension,Bounds:bounds,Pocket:7}};
  const data={Target:name,Portal:key,Tier:5,Pocket:7,Total36:1000,InitialV1:{Stock36:500},
    Sites:[{X:0,Y:98,Z:2,Table:'original',Used:1,Final:1,Goods:[72],Paid:2}]};
  const audit={scope:id,source:'current_server_memory',reportSchema:2,ledgerLoadId:'before',gameTime:18,
    capturedAtUtc:'2026-12-23T18:00:00Z',portals:[{id,structure:name,configuredTier:5,effectiveTier:5,phase:'READY',seedExact:seed,
      destination:{dimension,bounds,nativePocketId:7},exits:[],recordedDefeatedBossIds:[]}],
    buildingLoot:{status:'registered',mode:'tiers',target:name,signedSites:1,usedSites:1,truncated:false,cap36:1000,
      initial:{initialStock36:500},remaining36:356,pendingSites:0,supply36:0,goods36:572,gemDebits:2,
      used:[{x:0,y:98,z:2,table:'original',finalized:true,goods36:72,gemPoints:2}]}};
  p.Entrance={Dimension:'minecraft:overworld',X:1,Y:1,Z:0};
  p.Destination.Arrival={Dimension:dimension,X:0,Y:90,Z:2};
  audit.portals[0].entrance={dimension:'minecraft:overworld',x:1,y:1,z:0};
  audit.portals[0].destination.arrival={dimension,x:0,y:90,z:2};
  audit.runtimeAcceptancePassed=false;audit.portalCount=1;data.Mode=2;data.Sites[0].Access='PLAYER';
  audit.buildingLoot.tier=5;audit.buildingLoot.used[0].access='player';
  audit.buildingLoot.access={player:1,noPlayer:0,unknown:0,signedPairs:0,unpairedHalves:0,oneUsed:0,bothUsed:0,
    pairsTruncated:false,pairs:[],pendingExamples:[]};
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

test('a good historical receipt cannot mask an intervening conflicting load',()=>{
  const rows=sample(),[,,[last,first]]=rows;
  const middle=structuredClone(first);
  middle.capturedAtUtc='2026-12-23T18:00:06Z';middle.ledgerLoadId='mid';
  last.ledgerLoadId='last';rows[2].push(middle);
  assert.deepEqual(compare(...rows).pending,[]);
  middle.buildingLoot.cap36++;
  assert.deepEqual(compare(...rows).pending,['no_matching_prior_load']);
  last.ledgerLoadId='before';assert.throws(()=>compare(...rows),/revisited/);
  last.ledgerLoadId='last';middle.gameTime++;assert.throws(()=>compare(...rows),/reversed/);
  middle.gameTime--;middle.capturedAtUtc=last.capturedAtUtc;assert.throws(()=>compare(...rows),/duplicate/);
});
test('reject inconsistent saved position, operator, stock and signed double chest',()=>{
  for(const edit of [(a,l)=>l.portals[0].entrance.z++,(a,l)=>l.portals[0].destination.arrival.y++,
    a=>a.Sites[0].Access='NO_PLAYER',(a,l)=>{a.Sites[0].Paid=l.buildingLoot.used[0].gemPoints=-2;},
    (a,l)=>{a.InitialV1.Stock36=l.buildingLoot.initial.initialStock36=-10;},
    (a,l)=>l.buildingLoot.access.signedPairs=1]){
    const rows=sample();edit(rows[1][0],rows[2][0]);assert.throws(()=>compare(...rows));
  }
});
test('failed before reservation remains pending without a fictional destination',()=>{
  const rows=sample();
  delete rows[0].Destination;rows[0].Phase='FAILED';
  for(const r of rows[2]){delete r.portals[0].destination;r.portals[0].phase='FAILED';}
  assert.deepEqual(compare(...rows).pending,['not_ready']);
});
const {containers,cart,cartId}=require('./seven-storage.cjs');
const bounds=[-16,0,0,15,511,15];
test('read one chunk per group and distinguish evidence of a marker from a missing physical container',()=>{
  const sites=[{X:-2,Y:72,Z:0,Used:1},{X:-1,Y:72,Z:0,Table:'test:table',Seed:'8922345678910001111',Used:0},
    {X:0,Y:72,Z:5,Used:1}];
  const blocks=[{x:-2,y:72,z:0,id:'minecraft:chest',Items:[{Slot:3,id:'minecraft:stone',Count:1}]},
    {x:-1,y:72,z:0,id:'minecraft:barrel',LootTable:'test:table',LootTableSeed:sites[1].Seed}];
  let reads=0;
  const result=containers(bounds,sites,x=>{reads++;return x===-1?blocks:[]});
  assert.equal(reads,2);
  assert.deepEqual(result,{chunks:2,opened:1,deferred:1,withStone:1,unresolved:1});
  for(const edit of [v=>v[0].LootTable='restored',v=>v[1].LootTableSeed='8922345678910001112',
    v=>v[0].Items.push(v[0].Items[0]),v=>v.push(v[1]),v=>v[1].Items=v[0].Items]){
    const input=structuredClone(blocks);edit(input);
    assert.throws(()=>containers(bounds,sites,()=>input));
  }
  assert.throws(()=>containers(bounds,[{...sites[0],X:-33}],()=>[]));
});
test('follow a moved supply cart by its paired identifiers and signed negative berth',()=>{
  const id='00000000-0000-0000-0000-ffffffffffff',words=[0,0,65535,-1];
  const row={id:'minecraft:chest_minecart',UUID:cartId(id),Pos:[0.4,50,6.1],Items:[],
    ForgeData:{'expedition_bridge:mine_cart_v1':{Portal:words,Berth:String((-2n<<38n)|(5n<<12n)|50n)}}};
  const samples=[{state:'loaded',atBerth:true,originalContents:true,x:-2,y:50,z:5},
    {state:'loaded',atBerth:false,empty:true,x:0,y:50,z:6}];
  const run=items=>cart(bounds,id,words,samples,x=>x===0?items:[]);
  assert.deepEqual(run([row]),{empty:true,atBerth:false,observedAtOrigin:true,matchesLast:true});
  assert.equal(run([]),null);
  assert.throws(()=>run([row,row]));
  assert.throws(()=>run([{...row,UUID:words}]));
  assert.throws(()=>run([{...row,LootTable:'back'}]));
  assert.throws(()=>run([{...row,Pos:[-0.1,50,6.1]}]));
  assert.equal(run([{...row,Items:[{Slot:1,id:'minecraft:stone',Count:1}]}]).matchesLast,false);
});

test('configured difficulty and the selected reward tier are checked separately',()=>{
  const rows=sample(),[p,,states]=rows;
  p.Selection={Tier:5};p.Tier=0;
  for(const report of states)report.portals[0].configuredTier=0;
  assert.equal(compare(...rows).final,1);
  states[1].portals[0].effectiveTier=0;
  assert.throws(()=>compare(...rows));
});
