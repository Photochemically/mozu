'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {allowance}=require('./receipts.cjs');
const {calculate,profile,draws}=require('./calibrate.cjs');
const policy=require('../../bridge/src/main/resources/b4/supplements-v2.json');
test('校准结果与原始权重、建筑样本及当前五档曲线完全一致',()=>{
  const r=calculate();assert.deepEqual(r,require('./calibration.json'));
  assert.equal(r.groups.length,12);assert.equal(r.sampledBuildingDraws,19872);
  assert.deepEqual([policy.version,policy.windowTicks,policy.grace,policy.maximum],[2,12000,12,24]);
  assert.deepEqual(r.scenarios.empty.gradeRoom,[9,12,15,19,24]);
  assert.deepEqual(r.groups.find(x=>x.name==='village').topGrades,[1,1]);
  assert.equal(r.groups.find(x=>x.name==='bastion').newTwo,43);
  assert.equal(r.groups.find(x=>x.name==='village').newTwo,18);
  assert(r.groups.every(g=>g.newRatio<=g.oldRatio));
  assert.deepEqual(r.pressures.map(x=>x.id.split('/').at(-1)).sort(),['bastion_treasure','buried_treasure','end_city_treasure']);
  for(const g of r.groups){
    const row=r.delivery[g.name];
    for(const [name,band] of Object.entries(r.cases)){
      for(const order of ['forward','reverse']){
        const impact=row[name][order];
        assert(impact.issued>=0&&impact.issued<=(name==='flat'?g.oldTwo:g.newTwo));
        assert(Math.abs(impact.issued-impact.baseDisplaced-impact.net)<0.0011);
        assert(impact.paidSites<=g.sites*216&&impact.zeroBuildings<=216);
        assert(impact.issued<=band.players*Math.max(...band.caps)/36);
        assert.equal(impact.emptyAfterCut,0);
        assert(impact.firstPaid<=216&&impact.firstPaid<=impact.paidSites);
        if(band.protect===2)assert.equal(impact.baseDisplaced,0);
      }
    }
  }
  assert(r.delivery.village.flat.forward.issued>r.delivery.village.graded.forward.issued);
  assert.equal(Object.values(r.external).reduce((v,e)=>v+e.tables,0),78);
});
test('未知价格主动排除，已知单表和组合严格按条目权重计算',()=>{
  assert.throws(()=>draws(['gunsmith']));
  assert.equal(profile(['machinist']).income,16);
  assert.equal(profile(['machinist']).aboveGrace,0.5);
  assert.deepEqual(profile(['machinist']).gradeRoom,[5,8,11,15,20]);
  assert.equal(profile(['desert_well']).income,2.46875);
  assert.equal(profile(['desert_well','machinist']).income,18.46875);
});
test('跨楼只用一个余额，先低后高、先高后低与分数尾差均不多发',()=>{
  for(let income=0;income<1800;income+=17)for(let g=1;g<=5;g++){
    const cap=allowance(g,income,0),top=allowance(5,income,0);
    assert(cap<=top&&top===allowance(0,income,0));
    for(let other=1;other<=5;other++){
      const paid=Math.floor(cap/18)*18;
      assert.equal(paid+allowance(other,income,paid),Math.max(paid,allowance(other,income,0)));
    }
  }
  assert.equal(allowance(1,720,0),36);
  assert.equal(allowance(1,0,864),0);
  assert.equal(allowance(5,0,324),540);
});
