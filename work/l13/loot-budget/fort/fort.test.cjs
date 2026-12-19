'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {calculate,pressure,validate}=require('./analyze.cjs');
const {openJar}=require('../../loot-valuation/sources.cjs');
const report=require('./results.json');
const near=(a,b)=>assert(Math.abs(a-b)<1e-7);

test('locked recipe, projectile, template and both table simulations reproduce the report',()=>{
  assert.deepEqual(calculate(),report);
});
test('a plain rocket and a different four-star stack cannot inherit the price',()=>{
  const raw=openJar('DungeonsArise-').read('data/dungeons_arise/loot_tables/chests/illager_fort/illager_fort_barrels.json');
  assert.equal(validate(raw).explosionParameter,13);
  for(const [a,b] of [['Flight:3b','Flight:1b'],['16777024','16777023'],['Type:2','Type:1']]) {
    assert.throws(()=>validate(raw.toString().replace(a,b)));
  }
});
test('cocoa stays 1 in 4 and rocket odds account for optional tag competitors',()=>{
  for(const [i,s] of report.scenarios.entries()) {
    const [c,r]=s.items;
    assert.deepEqual([c.value,c.expected,c.hit,c.points],[.5,.625,.25,.3125]);
    assert.equal(r.value,5);
    near(r.hit,1/(i?80:75));
    near(r.expected,8.5/(i?80:75));
    assert.deepEqual(Object.keys(s.unpriced),['silentgear:arrow']);
    near(s.withOrdinaryArrowPreview-s.known,.5*s.unpriced['silentgear:arrow']);
  }
});
test('a 16-count hit is capped once across the building, without reroll',()=>{
  const single=pressure(1,1,0,0,5);
  assert.equal(single.expected,8.5);
  for(const [i,k] of report.proposedRocketCap.entries()) {
    const exact=Array.from({length:16},(_,j)=>Math.min(j+1,k)).reduce((a,b)=>a+b,0)/16;
    near(single.meanAfterCap[i],exact);
  }
  assert.deepEqual(pressure(8,1,0,0,5).meanAfterCap,report.proposedRocketCap);
  assert.equal(pressure(0,1,0,1,5).any,0);
  assert.throws(()=>pressure(1,-.1,0,0,5));
});
test('29 fixed barrels, two guarded aliases and optional rooms are separate assumptions',()=>{
  const {body,withRepairs,fullIndependentRooms,allBarrelRooms}=report.scenarios[0].rockets;
  assert.deepEqual(report.sites.repairs,['part_0@19,17,10','part_1@18,17,11']);
  near(body.any,1-(74/75)**29);
  near(withRepairs.any,1-(74/75)**31);
  near(fullIndependentRooms.any,1-(74/75)**31*(1-1/675)**15);
  near(allBarrelRooms.any,1-(74/75)**46);
});
