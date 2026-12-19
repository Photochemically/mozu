'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {settle,run}=require('./analyze.cjs');

test('未命中、超阶和超支各自独立，不重抽也不改抽便宜货',()=>{
  assert.deepEqual(settle([-1,4,1,1,0],2,10),{raw:40,overTier:1,overBudget:1,kept:2,paid:10});
  assert.deepEqual(settle([5,-1],5,108),{raw:40,overTier:1,overBudget:0,kept:0,paid:0});
  assert.throws(()=>settle([6],5,108));
});
test('同栋按实际顺序消费，先到的昂贵宝石可能占用更多预算',()=>{
  assert.equal(settle([0,0,2],3,10).paid,8);
  assert.equal(settle([2,0,0],3,10).paid,10);
});
test('11 个布局两种标签复算。已付宝石从强化分配中只扣一次',()=>{
  const data=run();
  assert.deepEqual(data,require('./results.json'));
  assert.equal(data.layouts,11);
  for(const mode of [data.required,data.optional])for(const tiers of Object.values(mode)) {
    assert.equal(tiers.length,5);
    for(const t of tiers) {
      assert(t.combined[1]<=t.cap[0]);
      assert(t.paid[1]<=t.allowance[0]);
      assert(t.priorPlusPaid[0]>t.cap[0]);
      assert(t.paid[0]>0 && t.paid[1]<t.raw[0]);
    }
  }
});
