'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {verify,compare}=require('../exterior/verify.cjs');
const {review}=require('../buildings/review.cjs');
function row(state='READY'){
  return {sample:'b',host:'minecraft:overworld',root:'minecraft:chests/abandoned_mineshaft',
    kind:'cart',profile:'field',cap36:3024,mode:'SETTLE',state:'FINAL',access:'player',
    raw36:108,planned36:108,protected36:108,held36:108,paid36:36,wouldRemove:0,removed:0,unpriced:0,watch:0,
    sources:{openedIn:'minecraft:the_nether',child:'NONE',observed:true,added:1,removed:0,eyesAdded:1,fruitAdded:0,
      bottlesRemoved:0,personal:3,gearItems:0,childRaw36:0,childLimit36:0,childKept36:0,dust:0,keptDust:0,paidPersonal:1,paidDust:0},
    parcel:{state,stacks:1,count:2,debit36:72}};
}
const snap=r=>({scope:'all_instances',exteriorLoot:[r]});
const bad=r=>assert.throws(()=>verify(snap(r)));
const step=(a,b)=>compare(snap(a),snap(b));
const menu=status=>({status,added:0,removed:0,unpriced:0,value36:0,debit36:0});
test('parcel holds are separate from slots and do not imply possession',()=>{
  const r=verify(snap(row()));
  assert.equal(r.sources.personalMissing,0);
  assert.equal(r.recovery.retained36,72);
  assert.equal(r.recovery.claimable,2);
  assert.equal(r.recovery.claimed,0);
  assert.equal(Object.values(r.groups)[0].paid36,36);
  const result=review(snap(row()),snap(row('CLAIMED')));
  assert.equal(result.recovery.claimed,2);
  assert.equal(result.recovery.claimable,0);
  assert.deepEqual(result.recovery.cases,[]);
});
test('legacy and survey shortages cannot create parcels',()=>{
  const r=row();delete r.parcel;
  assert.equal(verify(snap(r)).recovery.unproven,2);
  assert.throws(()=>step(r,row()));
  assert.throws(()=>step(row(),r));
  r.mode='SURVEY';
  assert.deepEqual(verify(snap(r)).recovery.cases[0].flags,['SURVEY_SHORT']);
  bad({...row(),mode:'SURVEY'});bad({...row(),access:'no_player'});
});
test('reject private payload, mismatched units, slots and owner leakage',()=>{
  for(const p of [{stacks:0},{count:3},{stacks:3},{debit36:73},{debit36:-1},{owner:'x'},{tag:{}},{state:'toString'}]){
    const r=row();Object.assign(r.parcel,p);bad(r);
  }
  bad({...row(),protected36:71});bad({...row(),interrupted:true});
  const other=row();other.parcel.debit36--;
  assert.throws(()=>step(row(),other));
});
test('unknown writes can be reconciled but never reset or replayed',()=>{
  for(const a of ['READY','WRITING','UNCERTAIN','CLAIMED']){
    step(row(a),row('CLAIMED'));
    if(a!=='READY')assert.throws(()=>step(row(a),row()));
  }
  assert.equal(step(row('WRITING'),row('UNCERTAIN')).after.recovery.uncertain,2);
  assert.throws(()=>step(row('UNCERTAIN'),row('WRITING')));
  assert.throws(()=>step(row('CLAIMED'),row('UNCERTAIN')));
});
test('closed menu and delayed grants cannot reuse reserved units',()=>{
  const r=row();
  r.menu={...menu('ADDED'),added:1,value36:3024,debit36:2916};
  verify(snap(r));r.menu.debit36++;bad(r);
  r.menu.debit36--;
  r.deliveries=[{key:'probe:torch',item:'minecraft:torch',to:'BOX',count:1,delay:1,unit36:18,
    state:'PAID',room36:18,sent:1,debit36:18}];
  bad(r);
});
test('interrupting menu observation does not permit quiet completion',()=>{
  const a={...row(),menu:menu('OBSERVING')},b={...a,interrupted:true};
  assert.equal(step(a,b).after.recovery.frozen,1);
  assert.throws(()=>step(b,a));
  assert.throws(()=>step(b,{...a,menu:menu('CLEAN')}));
  step(b,{...b,parcel:row('CLAIMED').parcel});
});
test('frozen fills retain their reservation and cannot turn into a payment',()=>{
  const a=row();delete a.parcel;delete a.paid36;delete a.sources.paidDust;delete a.sources.paidPersonal;
  a.state='HELD';const b={...a,interrupted:true};
  assert.deepEqual(step(a,b).after.recovery.cases[0].flags,['FROZEN_FILL']);
  assert.throws(()=>step(b,row()));
  assert.throws(()=>step(b,a));step(a,row());
});
test('record only a bound menu route on the correct physical source',()=>{
  const a={...row(),menu:menu('OBSERVING')},b={...row(),menu:menu('CLEAN'),menuPath:'recipe.range.combined.inv'};
  assert.equal(step(a,b).after.recovery.byMenuPath[b.menuPath],1);
  step(b,b);
  for(const menuPath of ['handler.engineer','pair','handler.range.pair','recipe.inv.inv','handler'+'.range'.repeat(9)+'.inv'])
    bad({...b,menuPath});
  assert.throws(()=>step(b,{...b,menuPath:'slot'}));
  bad({...a,menuPath:'slot'});
});
test('zero-priced personal original still requires a receipt',()=>{
  const r=row();r.parcel.debit36=0;r.unpriced=2;
  assert.equal(verify(snap(r)).recovery.claimable,2);
  r.sources.paidPersonal=3;bad(r);
});
