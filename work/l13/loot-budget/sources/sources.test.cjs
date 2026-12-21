'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {verify,compare}=require('../exterior/verify.cjs');
const {review}=require('../buildings/review.cjs');
const {audit,destination,targets}=require('./audit.cjs');
const {calculate,file}=require('./simulate.cjs');
const policy=require('../../bridge/src/main/resources/b4/city-rewards-v1.json');
const prefix='expedition:city_wrappers/minecraft/chests/';
const world='minecraft:overworld',nether='minecraft:the_nether';
function sample(){
  return {scope:'all_instances',exteriorLoot:[{sample:'a',host:world,root:prefix+'end_city_treasure',profile:'city',
    cap36:3600,mode:'SETTLE',state:'FINAL',kind:'chest',access:'player',raw36:2880,planned36:720,protected36:0,
    held36:720,paid36:720,wouldRemove:3,removed:3,unpriced:0,watch:4,
    building:{id:'city/lostcities:foo/-1/4',family:'street',grade:2,floor:0,sites:1,limit36:3312,budget36:3312,
      share36:3312,bonusShare36:463,dynamic36:463,allowed36:3312,bonusLimit36:463,asked36:0,granted36:0,
      paidBonus36:0,conversions:0,extras:0,gems:0,wouldRestore:0,wouldBlock:0,ambiguous:0},
    sources:{openedIn:world,child:'VERIFIED',observed:true,added:0,removed:0,eyesAdded:0,fruitAdded:0,bottlesRemoved:0,
      personal:0,gearItems:0,childRaw36:2880,childLimit36:2384,childKept36:720,dust:4,keptDust:1,paidPersonal:0,paidDust:1}}]};
}
function cart(){
  const row=sample().exteriorLoot[0];delete row.building;
  Object.assign(row,{sample:'b',root:'minecraft:chests/abandoned_mineshaft',kind:'cart',profile:'field',cap36:3024,
    raw36:0,planned36:0,held36:0,paid36:0,wouldRemove:0,removed:0,watch:0,unpriced:1});
  Object.assign(row.sources,{child:'NONE',openedIn:nether,added:1,eyesAdded:1,removed:2,bottlesRemoved:1,personal:1,
    childRaw36:0,childLimit36:0,childKept36:0,dust:0,keptDust:0,paidDust:0});
  return row;
}
test('pinned modifier declarations, dynamic list transitions and movement hooks',()=>{
  const live=audit();assert.deepEqual(live,require(destination));
  assert.equal(live.globalDeclarations.length,11);assert.equal(live.gearChildTables.length,5);
  assert.equal(live.gearPrices.length,8);
});
test('additional target scan reads only injection declarations and reports overlaps',t=>{
  const fs=require('node:fs'),path=require('node:path');
  const root=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'mozu-loot-'));
  const child=path.join(root,'tacz_loot_injectors');fs.mkdirSync(child);
  const inside=path.join(child,'target.json'),outside=path.join(root,'irrelevant.json');
  t.after(()=>{fs.unlinkSync(inside);fs.unlinkSync(outside);fs.rmdirSync(child);fs.rmdirSync(root)});
  const name='minecraft:chests/simple_dungeon';
  fs.writeFileSync(outside,'not JSON');fs.writeFileSync(inside,JSON.stringify({loot_tables:[name,name,'test:none']}));
  assert.deepEqual(targets(root),{files:1,ids:[name,'test:none'],direct:[name]});
  if(process.env.MOZU_LOOT_TARGETS){
    const live=targets(process.env.MOZU_LOOT_TARGETS);
    assert(live.files>0);assert.deepEqual(live.ids,['minecraft:chests/spawn_bonus_chest']);assert.deepEqual(live.direct,[]);
  }
});
test('replay Java ceilings with actual city wrappers and preserve supplemental rows in the sample',()=>{
  const s=calculate();assert.deepEqual(s,require(file));
  assert.equal(s.uniqueDraws,6144);assert.equal(s.decisions,36864);
  const k=new Set(s.rows.map(r=>[r.root,r.family,r.size].join(' ')));
  for(const name of policy.tables)for(const family in policy.families)for(const size of [1,13])
    assert(k.delete([prefix+name,family,size].join(' ')));
  assert.equal(k.size,0);
  for(const r of s.rows){
    assert.equal(r.empty,0);assert.equal(r.extras,r.retained);assert(r.extras>=r.oldExtras);
    assert(r.newDust<=r.starHits*policy.families[r.family][1]);assert(r.adjusted>0);
  }
});
test('weighted mixed layouts preserve unselected groups and carry across both opening orders',()=>{
  const {mix,file}=require('./mix.cjs'),s=mix();assert.deepEqual(s,require(file));
  assert.equal(s.draws,98304);assert.equal(s.rows.length,6);
  for(const size of [3,13,32]){
    const a=s.rows.filter(r=>r.size===size);
    assert.deepEqual(a.map(r=>r.scenario),['no_literature','literature']);
    assert.equal(a[0].hits,a[1].hits);assert.equal(a[0].buildings,a[1].buildings);
    for(const r of a){
      assert(r.buildings>0&&r.buildings<s.trials&&r.hits>=r.buildings);
      for(const p of [r.forward,r.reverse]){
        assert(p.changed>0&&p.changed<=r.buildings);
        assert.equal(p.empty,0);assert.equal(p.oldEmpty,0);
        assert(p.after<p.before&&p.bonus>=p.oldBonus&&p.dust<=p.oldDust);
      }
    }
  }
});
test('opening dimension is not the account and a failed personal delivery is visible',()=>{
  const s=sample(),row=cart();s.exteriorLoot.push(row);
  const result=review(s,s),a=result.allExteriorSources;
  assert.equal(a.verified,1);assert.equal(a.away,1);assert.equal(a.observed,2);
  assert.equal(a.playerOffers,1);assert.equal(a.personalMissing,1);assert.equal(a.eyesAdded,1);assert.equal(a.bottlesRemoved,1);
  assert.equal(result.sites,1);assert.equal(a.byChild['SETTLE street end_city_treasure'].paidDust,1);
  row.sources.paidPersonal=1;assert.equal(verify(s).sources.personalMissing,0);
  row.sources.openedIn='other:dungeon';assert.throws(()=>verify(s));
});
test('do not accept a moved block, an invented child or an inconsistent modifier delta',()=>{
  for(const change of [{openedIn:nether},{child:'NONE'},{observed:false},{keptDust:2},{paidDust:2},{childLimit36:2385},
    {eyesAdded:1},{personal:1},{removed:1,bottlesRemoved:2},{added:1,eyesAdded:1,fruitAdded:1}]){
    const a=sample();Object.assign(a.exteriorLoot[0].sources,change);assert.throws(()=>verify(a),JSON.stringify(change));
  }
  const s=sample(),row=cart();s.exteriorLoot.push(row);
  row.access='no_player';assert.throws(()=>verify(s));
});
test('no secondary debit under missing evidence and no retroactive attribution to old rows',()=>{
  const s=sample(),r=s.exteriorLoot[0];
  r.sources.child='UNPROVEN';assert.throws(()=>verify(s));
  Object.assign(r.sources,{observed:false,childRaw36:0,childLimit36:0,childKept36:0,dust:0,keptDust:0,paidDust:0});
  const a=verify(s).sources;assert.equal(a.unknown,1);assert.equal(a.unproven,1);assert.equal(a.verified,0);
  delete r.sources;assert.equal(verify(s).sources,undefined);
  s.exteriorLoot.push(cart());assert.equal(verify(s).sources.legacy,1);
});
test('held evidence cannot be rewritten, downgraded or prematurely paid',()=>{
  const s=sample(),r=s.exteriorLoot[0];r.state='HELD';delete r.paid36;delete r.building.paidBonus36;
  assert.throws(()=>verify(s));delete r.sources.paidDust;delete r.sources.paidPersonal;
  assert.equal(verify(s).sources.held,1);assert.equal(compare(s,sample()).advanced,1);
  r.sources.removed=1;assert.throws(()=>compare(s,sample()));
  delete r.sources;assert.throws(()=>compare(s,sample()));
});
test('missing dust is measured against actual base delivery, never the affix or bonus channel',()=>{
  const s=sample(),r=s.exteriorLoot[0];
  r.sources.paidDust=0;assert.throws(()=>verify(s));
  r.paid36=0;assert.equal(verify(s).sources.dustMissing,1);
  r.sources.paidDust=1;assert.throws(()=>verify(s));
  r.paid36=720;r.sources.childKept36=719;assert.throws(()=>verify(s));
  r.sources.childKept36=720;r.sources.dust=5;assert.throws(()=>verify(s));
});
test('separate player, automation and travelled samples even on the same table',()=>{
  const s=sample(),a=cart(),b=cart(),c=cart();
  b.sample='c';b.access='no_player';c.sample='d';c.sources.openedIn=world;
  Object.assign(b.sources,{personal:0,added:0,eyesAdded:0,bottlesRemoved:0,removed:0});
  s.exteriorLoot.push(a,b,c);
  const v=verify(s).sources;
  assert.equal(v.travelledByMode['SETTLE minecraft:overworld minecraft:the_nether'],2);
  assert.equal(Object.keys(v.byAccess).length,4);
  assert.equal(v.byAccess[['SETTLE','player',world,nether,a.root].join(' ')].eyesAdded,1);
  assert.equal(v.byAccess[['SETTLE','no_player',world,nether,b.root].join(' ')].eyesAdded,0);
  assert.equal(v.byAccess[['SETTLE','player',world,world,c.root].join(' ')].personal,1);
});
test('survey keeps the real payment separate from the simulated dust cap',()=>{
  const s=sample(),r=s.exteriorLoot[0];Object.assign(r,{mode:'SURVEY',held36:2880,paid36:2880,removed:0});
  r.sources.paidDust=4;
  const g=verify(s).sources.byChild['SURVEY street end_city_treasure'];assert.equal(g.keptDust,1);assert.equal(g.paidDust,4);
  r.sources.paidDust=5;assert.throws(()=>verify(s));
});
