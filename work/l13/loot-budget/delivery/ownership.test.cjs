'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {verify,compare}=require('../exterior/verify.cjs');
const {inspect}=require('./transport.cjs');
const pilot=require('./probe.cjs').inspect;
function snap(){
  return {scope:'all_instances',exteriorLoot:[{sample:'a',root:'minecraft:chests/simple_dungeon',
    kind:'chest',host:'minecraft:overworld',profile:'field',cap36:3024,mode:'SETTLE',state:'FINAL',access:'player',
    raw36:36,planned36:36,protected36:0,held36:36,paid36:36,wouldRemove:0,removed:0,unpriced:0,watch:0,
    menuPath:'slot',menu:{status:'CLEAN',added:0,removed:0,unpriced:0,value36:0,debit36:0}}]};
}
function grants(){
  const s=snap();s.exteriorLoot[0].menuOwner='PLAYER_SLOTS';
  s.exteriorLoot[0].deliveries=[['paper','PLAYER',1,0,36],['torch','BOX',3,20,18],['bread','PLAYER',1,40,36]]
    .map(([id,to,count,delay,unit36])=>({key:'probe:'+id,item:'minecraft:'+id,to,count,delay,unit36,
      state:'PAID',room36:unit36*count,sent:count,debit36:unit36*count,proof:'READ_BACK'}));
  return s;
}
function detached(why){
  const s=grants();
  for(const g of s.exteriorLoot[0].deliveries.slice(1))Object.assign(g,{state:'DETACHED',room36:0,sent:0,debit36:0,proof:why});
  return s;
}
test('real recipient checks are separate from unsigned historic item counts',()=>{
  const s=grants();
  assert.equal(pilot(s,s).results[0].outcome,'delivered');
  assert.equal(verify(s).delivery.byProof.READ_BACK,3);
  const old=structuredClone(s);delete old.exteriorLoot[0].menuOwner;
  for(const g of old.exteriorLoot[0].deliveries)delete g.proof;
  assert.equal(pilot(old,old).results[0].outcome,'unproven');
  assert.throws(()=>compare(old,s));assert.throws(()=>compare(s,old));
});
test('menus without deliveries retain their own scope and cannot acquire a new owner on restart',()=>{
  const a=snap(),b=snap();a.exteriorLoot[0].menuOwner='OPENER_ONLY';b.exteriorLoot[0].menuOwner='PLAYER_SLOTS';
  assert.equal(verify(a).delivery.byMenuOwner.OPENER_ONLY,1);
  assert.throws(()=>compare(a,b));
  b.exteriorLoot[0].menuOwner='fake';assert.throws(()=>verify(b));
});
test('disconnect, lost source, shared menu or changed view never pass as a voluntary early close',()=>{
  for(const why of ['OWNER_LOST','FOREIGN_MENU','SOURCE_LOST','VIEW_CHANGED']){
    const s=detached(why);
    assert.equal(pilot(s,s).results[0].outcome,'otherDetach');
    assert(pilot(s,s).gaps.includes('earlyClose'));
  }
  const ok=detached('MENU_CLOSED');
  assert.equal(pilot(ok,ok).results[0].outcome,'detached');
  assert.throws(()=>compare(ok,detached('SOURCE_LOST')));
});
test('reject changed proof, unbound viewers, private identifiers and invented receipt phases',()=>{
  for(const proof of ['BOUND','LEGACY','CHECKED','RESTART',null]){
    const s=grants();s.exteriorLoot[0].deliveries[0].proof=proof;
    assert.throws(()=>verify(s));
  }
  const s=grants();delete s.exteriorLoot[0].menuPath;assert.throws(()=>verify(s));
  const b=grants();b.exteriorLoot[0].deliveries[0].owner='foreign';assert.throws(()=>verify(b));
});
test('restart cannot release an interrupted debit or replay it later',()=>{
  const a=grants(),b=grants();
  Object.assign(a.exteriorLoot[0].deliveries[2],{state:'WRITING',sent:0,proof:'CHECKED'});
  Object.assign(b.exteriorLoot[0].deliveries[2],{state:'UNCERTAIN',sent:0,proof:'RESTART'});
  assert.equal(compare(a,b).after.delivery.byProof.RESTART,1);
  assert.throws(()=>compare(b,grants()));
  b.exteriorLoot[0].deliveries[2].debit36=0;assert.throws(()=>compare(a,b));
});
function move(done){
  const s=snap();
  s.transportProbe={run:'11111111-1234-4abc-8000-123456789012',sample:'a',kind:'chest',...(done?{phase:'CHECKED',moved:true,counts:[3,3,3,3,3],changedSlots:[0,0,0,0]}:
    {phase:'TRACKED',counts:[3],changedSlots:[]})};
  return s;
}
test('all five observations require the same valid original and two distinct positions',()=>{
  const a=move(false),b=move(true);
  assert.equal(inspect(a,b).status,'consistent');
  assert.equal(inspect(a,a).status,'incomplete');
  assert.equal(inspect(snap(),b).status,'missing');
  assert.throws(()=>inspect(b,b));
  b.transportProbe.moved=false;assert.equal(inspect(a,b).status,'samePosition');
  b.transportProbe.sample='b';assert.throws(()=>inspect(a,b));
});
test('separate mount, transit, unmount and post-landing differences even at identical counts',()=>{
  for(const [i,phase] of ['mount','inTransit','unmount','afterLanding'].entries()){
    const b=move(true);b.transportProbe.changedSlots[i]=1;
    const r=inspect(move(false),b);
    assert.equal(r.status,'inventoryChanged');assert.deepEqual(r.changes,[phase]);
  }
});
test('unverifiable or stale evidence cannot be used as a clean relocation',()=>{
  const a=move(false),b=move(true);
  for(const field of [{counts:[3,5,3,3,3]},{changedSlots:[0,0,0]},{owner:'abc'},{moved:null},{kind:'barrel'},{run:'11111111-1234-4abc-8000-123456789013'}]){
    assert.throws(()=>inspect(a,{...b,transportProbe:{...b.transportProbe,...field}}));
  }
  for(const issue of ['REPLACED','WRONG_CARRIER','SOURCE_OCCUPIED','ACCOUNT_CHANGED']){
    const s=move(false);Object.assign(s.transportProbe,{phase:'ERROR',issue});
    assert.equal(inspect(a,s).status,issue);
  }
});
