'use strict';
// Inputs are locked table weights and offline policy projections. No spawn
// frequency, player acquisition rate or number of buildings per hour is inferred.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {risk}=require('./check.cjs'),{allowance}=require('./receipts.cjs');
const policy=require('../../bridge/src/main/resources/b4/supplements-v2.json');
const {tables}=require('../../bridge/src/main/resources/b4/side-rewards-v1.json');
const {mainChestUpper}=require('../policy.json'),fixed=require('./projection.json');
const {rows}=require('../exterior/results.json');
const round=x=>Number(x.toFixed(5));
const sum=values=>values.reduce((x,y)=>x+y,0);
const weights=new Map(),unknown=[];
for(const [id,t] of Object.entries(tables)){
  if(!['gift','brush'].includes(t.kind))continue;
  const entries=Object.values(t.entries);
  assert.equal(sum(entries.map(e=>e.weight)),t.total);
  if(t.unknownWeight){unknown.push({id,weight:t.unknownWeight,total:t.total});continue}
  assert(entries.every(e=>Number.isSafeInteger(e.unit36)&&e.unit36>0));
  assert.equal(sum(entries.map(e=>e.unit36*e.weight)),t.known36);
  weights.set(id.split('/').at(-1),entries);
}
function draws(names){
  let dist=new Map([[0,1]]);
  for(const name of names){
    const next=new Map(),entries=weights.get(name);
    assert(entries,'未知或定价不完整的样本不能作为零收入 '+name);
    for(const [amount,n] of dist)for(const {unit36,weight} of entries){
      const key=amount+unit36,value=(next.get(key)||0)+n*weight;
      assert(Number.isSafeInteger(value));next.set(key,value);
    }
    dist=next;
  }
  return dist;
}
function profile(names){
  const d=draws(names),den=sum([...d.values()]);assert(Number.isSafeInteger(den)&&den>0);
  const mean=fn=>round(sum([...d].map(([n,w])=>fn(n)*w/den)));
  const grades=[1,2,3,4,5];
  const ordered=[...d].sort(([a],[b])=>a-b);
  function percentile(fraction){
    let total=0;
    for(const [n,w] of ordered){total+=w;if(total>=den*fraction)return round(n/36)}
    throw new Error('weight overflow');
  }
  const graceSensitivity=[8,12,16].map(grace=>{
    const room=(g,n)=>Math.max(0,policy.byGrade[g-1]-Math.max(0,n/36-grace));
    return {grace,wholeUnits:grades.map(g=>mean(n=>Math.floor(room(g,n)))),
      cannotBuyOne:grades.map(g=>mean(n=>Number(room(g,n)<1)))};
  });
  return {median:percentile(0.5),p90:percentile(0.9),graceSensitivity,
    draws:names,weight:den,income:mean(n=>n/36),aboveGrace:mean(n=>Number(n>policy.grace*36)),
    oldRoom:mean(n=>allowance(0,n,0)/36),
    gradeRoom:grades.map(g=>mean(n=>allowance(g,n,0)/36)),
    zeroShare:grades.map(g=>mean(n=>Number(!allowance(g,n,0)))),
    afterFiveUsed:grades.map(g=>mean(n=>allowance(g,n,180)/36))};
}
function calculate(){
  assert.deepEqual(policy.byGrade,mainChestUpper.map(x=>Math.ceil(policy.maximum*Math.sqrt(x/mainChestUpper.at(-1)))));
  const patterns={
    empty:[],well:['desert_well'],pyramid:['desert_pyramid'],shop:['machinist'],
    ruin:['ocean_ruin_cold','ocean_ruin_warm'],trail:['trail_ruins_common','trail_ruins_rare'],
    expedition:['desert_pyramid','desert_pyramid','desert_well','ocean_ruin_warm','engineer'],
    festival:['machinist','electrician','engineer','outfitter'],
    stress:['desert_pyramid','desert_pyramid','ocean_ruin_warm','trail_ruins_rare','machinist','electrician','outfitter']
  };
  for(const id of weights.keys())if(!Object.values(patterns).some(a=>a.length===1&&a[0]===id))patterns[id]=[id];
  const groups=fixed.rows.map(g=>{
    const grades=g.sites.map(([root,floor])=>risk(root,floor)[1]).sort((a,b)=>b-a);
    const pair=grades.slice(0,2),old=pair.length*policy.maximum;
    const max=sum(pair.map(i=>policy.byGrade[i-1]));
    const mean=g.baseline.forward,stress=g.stress.forward;
    assert(mean>0&&stress>0&&max<=old);
    return {name:g.name,sites:grades.length,topGrades:pair,baseline:mean,stress,oldTwo:old,newTwo:max,
      oldRatio:round(old/mean),newRatio:round(max/mean),newStressRatio:round(max/stress),
      orderGap:g.baseline.meanOrderGap,orderPeak:g.baseline.maxOrderGap,
      lowerOrder:round(Math.min(g.baseline.forward,g.baseline.reverse)),
      stressDelta:round((stress-mean)/mean),reverseWiped:g.baseline.reverseEmptyAfterCut};
  });
  const caps=earned=>[1,2,3,4,5].map(i=>allowance(i,36*earned,0));
  const flat=Array(5).fill(allowance(0,0,0)),graded=caps(0);
  const cases={flat:{players:2,caps:flat},graded:{players:2,caps:graded},solo:{players:1,caps:graded},
    both20:{players:2,caps:caps(20)},reserved:{players:2,caps:graded,protect:1},
    shielded:{players:2,caps:graded,protect:2},saturated:{players:2,caps:graded,stress:true},
    shielded_stress:{players:2,caps:graded,protect:2,stress:true},
    guarded:{players:2,caps:graded,protect:3},guarded_stress:{players:2,caps:graded,protect:3,stress:true},
    first20:{players:2,caps:caps(20),other:graded,protect:3},
    second20:{players:2,caps:graded,other:caps(20),protect:3},
    both20_guarded:{players:2,caps:caps(20),protect:3},solo_guarded:{players:1,caps:graded,protect:3}};
  for(const n of [1,2,4])for(const stress of [false,true])
    cases['open'+n+(stress?'_stress':'')]={players:2,caps:graded,protect:3,opener:n,stress};
  cases.solo_open={...cases.solo_guarded,opener:1};
  cases.both20_open={...cases.both20_guarded,opener:1};
  const delivery=require('./project.cjs').calculate(cases);
  const external={},pressures=[];
  for(const row of rows){
    const avg=row.scenarios.map(s=>s.mean);
    assert(avg.length&&avg.every(Number.isFinite)&&row.limit>0);
    if(Math.max(...avg)>row.limit)pressures.push({id:row.id,limit:row.limit,highestMean:Math.max(...avg)});
    const x=external[row.profile]??={tables:0,meanAboveLimit:0,maximumRatio:0};
    x.tables++;
    if(Math.max(...avg)>row.limit)x.meanAboveLimit++;
    x.maximumRatio=Math.max(x.maximumRatio,round(Math.max(...avg)/row.limit));
  }
  const active=groups.filter(g=>g.topGrades[0]>=4).map(g=>g.name);
  const verified=sum(active.flatMap(id=>['open1','open1_stress'].flatMap(key=>['forward','reverse']
    .map(order=>delivery[id][key][order].verified))));
  return {schema:2,kind:'offline_conditional_envelopes',policy,mainChestUpper,
    carryPolicy:{scale:4,opener36:36,threshold:4,active,verified},
    sampledBuildingDraws:fixed.draws,groups,external,pressures,excluded:unknown,cases,delivery,
    scenarios:Object.fromEntries(Object.entries(patterns).map(([k,v])=>[k,profile(v)]))};
}
if(require.main===module){
  const report=calculate(),dest=path.join(__dirname,'calibration.json');
  if(process.argv[2]==='--write')fs.writeFileSync(dest,JSON.stringify(report,null,2)+'\n');
  else assert.deepEqual(report,require(dest));
  for(const g of report.groups)console.log(g.name,g.oldTwo,g.newTwo,g.oldRatio,g.newRatio,g.stressDelta);
  for(const id of ['shop','expedition','festival','stress']){
    const s=report.scenarios[id];console.log(id,s.income,s.aboveGrace,s.gradeRoom.join('/'));
  }
}
module.exports={calculate,draws,profile};
