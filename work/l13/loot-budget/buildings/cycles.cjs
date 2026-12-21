'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs');
const {isDeepStrictEqual:same}=require('node:util');
const mb=new Map(Object.entries({COAL:500,BLOCK:5000,LOG:250,WATER:1000,LAVA:1000,HONEY:250,TEA:250,OIL:1000,OAK:125,SYRUP:1000,CHOCOLATE:1000,PLANT:1000,ETHANOL:1000,DIESEL:1000}));
const solid=r=>['COAL','BLOCK','LOG'].includes(r);
const oven=r=>r.step==='COKE'||r.step==='CAN';
const dimensions=['minecraft:overworld','minecraft:the_nether','minecraft:the_end'];
const keys=(obj,list)=>assert.deepEqual(Object.keys(obj).sort(),list.sort());
const max=2048;
function transition(a,b){
  const first=a.liquidJournal,last=b.liquidJournal;
  if(!first)return;
  assert(last&&(!first.limited||last.limited),'液体记录消失或丢失截断信号');
  assert.deepEqual(last.rows.slice(0,first.rows.length),first.rows,'已见过的液体记录改变');
}

// A linked can follows a continuous stock history inside a single oven.
// Unobserved initial contents never acquire an implied cost. Reusing a
// physical container changes only shell balances, never earned points.
function summary(journal,offset=0){
  keys(journal,['rows','limited']);
  const {rows,limited}=journal;
  assert(typeof limited==='boolean'&&Array.isArray(rows)&&rows.length>0&&rows.length<=max);
  assert(!limited||rows.length===max);
  assert(Number.isSafeInteger(offset)&&offset>=0&&offset<=rows.length);
  const used=new Set(),source=[],origin=[],totals={cokes:0,coal:0,oilMb:0,cans:0,coalCans:0,otherCans:0,
    returned:{bucket:0,bottle:0},spent:{bucket:0,bottle:0},linked:{},unlinked:0,honeyBottles:0,honeyBuckets:0,treated:0,linkedPlanks:0,usedOilBuckets:0,limited};
  for(const [i,row] of rows.entries()){
    const {step,route,host,before,after,previous}=row,has=Object.hasOwn(row,'previous');
    keys(row,['step','route','host','before','after',...(has?['previous']:[])]);
    assert(['COKE','CAN','EMPTY','FILL','TREAT'].includes(step)&&mb.has(route)&&dimensions.includes(host));
    assert.equal(step==='COKE',solid(route));
    assert.equal(step==='TREAT',route==='OAK');
    if(step==='CAN')assert.equal(route,'OIL');
    const cap=oven(row)?12000:step==='EMPTY'?1500:1000;
    assert([before,after].every(n=>Number.isSafeInteger(n)&&n>=0&&n<=cap));
    assert.equal(['COKE','EMPTY'].includes(step)?after-before:before-after,mb.get(route));
    if(has){
      assert(Number.isSafeInteger(previous)&&previous>=1&&previous<=i&&!used.has(previous),'重复或未知的液体来源');
      const prev=rows[previous-1];used.add(previous);
      assert.equal(prev.host,host);assert.equal(before,prev.after);assert(before>0);
      if(oven(row))assert(oven(prev));
      else{
        assert(step==='FILL'||step==='TREAT');
        if(prev.step==='EMPTY'){
          assert(prev.before===0&&(route===prev.route||prev.route==='OIL'&&route==='OAK'||prev.route==='SYRUP'&&route==='HONEY'));
          origin[i]=previous;
        }else{
          assert(prev.step===step&&prev.route===route&&prev.previous);
          origin[i]=origin[previous-1];
        }
      }
    }
    if(i<offset)continue;
    if(oven(row)){
      const known=before===0||has&&source[previous-1];
      source[i]=!!known&&(step==='CAN'||route==='COAL');
      if(step==='COKE'){
        totals.cokes++;totals.oilMb+=mb.get(route);
        if(route==='COAL')totals.coal++;
      }else{
        totals.cans++;totals.spent.bucket++;
        if(source[i])totals.coalCans++;else totals.otherCans++;
      }
    }else if(step==='TREAT'){
      totals.treated++;
      if(origin[i]>offset){
        totals.linkedPlanks++;
        if(!after)totals.usedOilBuckets++;
      }
    }else{
      const shell=mb.get(route)===250?'bottle':'bucket';
      if(step==='EMPTY')totals.returned[shell]++;
      else{
        totals.spent[shell]++;
        if(origin[i]>offset&&rows[origin[i]-1].route==='SYRUP'&&route==='HONEY'){
          totals.honeyBottles++;
          if(!after)totals.honeyBuckets++;
        }else if(origin[i]>offset)totals.linked[route]=(totals.linked[route]||0)+1;
        else totals.unlinked++;
      }
    }
  }
  const {source36,scenarios}=require('./fluids.json').treatedWood;
  totals.sensitivity=scenarios.map(({fraction,held36,creosote36})=>({
    fraction,input36:totals.coal*source36,solid36:totals.coal*held36,oil36:totals.coal*creosote36,
    ofOilInCans36:totals.coalCans*2*creosote36
  }));
  // Standalone sensitivity. A bucket entering the drain is not proof of
  // transfer from any observed oven. Never add this to coal, loot or cash.
  totals.woodEstimate=require('./fluids.json').treatedWood.scenarios.map(({fraction,perPlank36})=>({
    fraction,perPlank36,forLinked36:perPlank36*totals.linkedPlanks
  }));
  return totals;
}
function verify(a,b,c,mode='both'){
  assert(['both','oven','loop','wood','bottles'].includes(mode),'选择 both、oven、loop、wood 或 bottles');
  const {compare}=require('../exterior/verify.cjs');
  const [start,paid,last]=[a,b,c].map(x=>x.buildingDiscovery);
  const gaps=new Set();
  assert([start,paid,last].every(x=>x?.witnessed&&x.batch&&x.host===start.host&&x.run===start.run));
  for(const pair of [[a,b],[b,c]]){
    const check=compare(...pair);
    if(check.missingPending||check.after.discovery.session.needsReview)gaps.add('review');
  }
  if(!paid.running||paid.batch.paused||!last.batch.paused||last.batch.resumes!==paid.batch.resumes||
      paid.batch.resumes!==start.batch.resumes+(start.batch.paused?1:0))gaps.add('boundary');
  if(!same(paid.liquidJournal,last.liquidJournal))gaps.add('changedAfterReload');
  const s=paid.liquidJournal?summary(paid.liquidJournal,start.liquidJournal?.rows.length||0):null;
  if(s?.limited)gaps.add('truncated');
  if(['both','oven'].includes(mode)&&!s?.coalCans)gaps.add('needCoalAndCan');
  if(['both','loop'].includes(mode)&&!Object.keys(s?.linked||{}).length)gaps.add('needLinkedCycle');
  if(mode==='wood'&&!s?.usedOilBuckets)gaps.add('needEightPlanks');
  if(mode==='bottles'&&!s?.honeyBuckets)gaps.add('needFourBottles');
  return {mode,observed:s,gaps:[...gaps]};
}
if(require.main===module){
  const [a,b,c,mode,...other]=process.argv.slice(2);
  assert(a&&b&&c&&!other.length,'node cycles.cjs A.json B.json C.json [both|oven|loop|wood|bottles]');
  const result=verify(...[a,b,c].map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^﻿/,''))),mode);
  console.log(JSON.stringify(result,null,2));
  if(result.gaps.length)process.exitCode=2;
}
module.exports={summary,transition,verify};
