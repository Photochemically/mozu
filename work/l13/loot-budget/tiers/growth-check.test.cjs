'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {inspect,sequence,repeat,boss}=require('./growth-check.cjs');
const base=require('../../bridge/src/main/resources/b4/settlement-v1.json');
const tiers=require('../../bridge/src/main/resources/b4/tiers-v1.json');
function sample(i=2) {
  const id='10000000-1234-1234-1234-'+String(i).padStart(12,'0');
  const target='dungeons_arise:monastery',cost=i===1?0:792;
  const site={x:4,y:69,z:2};
  const p={id,structure:target,selection:{target,provider:'WDA'},phase:'READY',kind:'EXPLORATION',
    effectiveTier:5,destination:{nativePocketId:i},recordedDefeatedBossIds:[]};
  const used=[{...site,access:'no_player',table:'dungeons_arise:chests/monastery/monastery_barrels',
    goods36:cost,gemPoints:0,finalized:true,offeredGoldNuggets:0}];
  const growthFloor={before:i===1?0:55,after:i===1?55:0,order:i,state:i===1?'DRY':'PLACED',
    site,item:'kubejs:expedition_steelwoven_fiber',debit36:cost};
  const access={player:0,noPlayer:1,unknown:0,signedPairs:0,oneUsed:0,bothUsed:0,unpairedHalves:0,
    pairs:[],pairsTruncated:false,pendingExamples:[]};
  return {reportSchema:2,portalCount:1,portals:[p],source:'current_server_memory',runtimeAcceptancePassed:false,
    buildingLoot:{status:'registered',mode:'tiers',target,tier:5,signedSites:1,usedSites:1,truncated:false,
      access,used,gemCap:54,gemDebits:0,supply36:0,cap36:12960,goods36:cost,remaining36:12960-cost,
      growth:i===1?0:1,growthFloor,pendingSites:0}};
}
test('whole grave debit remains separate from the delivered growth award across reload',()=>{
  const d=sample(),l=d.buildingLoot;
  l.field={house:'',house36:0,crates:0,opened:0,crate36:0,graves:['grave_feral'],
    credits:3,terrain36:108,fixed36:927,total36:1035};
  l.remaining36-=1035;l.goods36+=1035;
  assert.equal(inspect(d).debit36,792);
  repeat(d,structuredClone(d));
  l.field.fixed36++;
  assert.throws(()=>inspect(d));
});
test('full catalog uses both original tables and extended accounts',()=>{
  const choices=Object.keys(tiers.targets);
  assert.equal(choices.length,25);
  for(const target of [...choices,'dungeons_arise:shiraz_palace','dungeons_arise:bandit_towers']) {
    const d=sample(),l=d.buildingLoot,p=d.portals[0],spec=tiers.targets[target];
    l.target=p.structure=p.selection.target=target;
    if(!spec)l.mode='settlement';
    l.used[0].table=spec?spec.roots[0]:Object.keys(base.tables).find(k=>k.includes('/'+target.split(':')[1]+'/'));
    l.cap36=tiers.capacities[spec?spec.size||'S':target.endsWith('palace')?'X':'M'][4];
    l.remaining36=l.cap36-792;
    assert.equal(inspect(d).debit36,792);
  }
});
test('shared sequence, exact credit and source across dimensions of evidence',()=>{
  const a=sample(1),b=sample();
  assert.deepEqual(sequence([a,b]).map(r=>r.debit36),[0,792]);
  assert.equal(repeat(b,structuredClone(b)).runtimeAcceptancePassed,false);
  assert.throws(()=>sequence([b,b]));assert.throws(()=>sequence([b,a]));
  assert.throws(()=>sequence([a,sample(3)]));
  const mixed=sample();mixed.buildingLoot.growthFloor.before=75;
  assert.throws(()=>sequence([a,mixed]));
});
test('single changed site, tier, held debit, eligible roll, cap or access fails closed',()=>{
  for(const mutate of [l=>l.tier=2,l=>l.growthFloor.site.x++,l=>l.used[0].goods36=0,
    l=>l.growthFloor.before=10,l=>l.growthFloor.after=35,l=>l.cap36++,l=>l.access.noPlayer=0,
    l=>l.used[0].table+='fake',l=>l.growth=0,l=>l.pendingSites=1,l=>l.truncated=true,
    l=>l.growthFloor.item='kubejs:other',l=>l.growthFloor.debit36=0,l=>l.remaining36--]) {
    const d=sample();mutate(d.buildingLoot);
    assert.throws(()=>inspect(d));
  }
});
test('held is reportable but cannot pass sequence or repeat validation',()=>{
  const d=sample();d.buildingLoot.growthFloor.state='HELD';
  const r=inspect(d);assert.equal(r.requiresReview,true);assert.equal(r.writeConfirmed,false);
  assert.throws(()=>repeat(d,d));assert.throws(()=>sequence([sample(1),d]));
});
test('armed and existing observations never invent delivery',()=>{
  const d=sample(1),l=d.buildingLoot;
  Object.assign(l.growthFloor,{state:'ARMED',order:0,after:0});delete l.growthFloor.site;
  assert.equal(inspect(d).writeConfirmed,false);assert.throws(()=>repeat(d,d));
  const e=sample();Object.assign(e.buildingLoot.growthFloor,{state:'EXISTING',debit36:0});
  assert.equal(inspect(e).writeConfirmed,false);
});
test('boss permit is paired with a terminal kill, never with a phase change',()=>{
  const a=sample(),p=a.portals[0];p.bossDropPermit='budget_boss_0';
  assert.throws(()=>boss(a,a));
  p.recordedDefeatedBossIds=[p.bossDropPermit];assert.equal(boss(a,a).finalDeathRecorded,true);
  for(const mutate of [q=>q.destination.nativePocketId++,q=>q.recordedDefeatedBossIds.push('budget_boss_1'),
    q=>delete q.bossDropPermit,q=>q.bossDropPermit='budget_boss_1',q=>q.id=sample(1).portals[0].id]){
    const d=structuredClone(a);mutate(d.portals[0]);assert.throws(()=>boss(a,d));
  }
});
