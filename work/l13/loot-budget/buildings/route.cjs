'use strict';
// Require a single source line through every requested step in the interval.
// A full pickup of an unrelated stack cannot finish the route of a moved one.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {compare}=require('../exterior/verify.cjs'),{replay}=require('./receipts.cjs');
function trace(rewards,host,start,path){
  const events=rewards?.receipts||[];
  assert(Number.isSafeInteger(start)&&start>=0&&start<=events.length);
  assert(/^(?:(?:MERGE|TRAVEL|BELT|EJECT|DISPATCH),){0,16}(?:PICKUP|CART|HOPPER|FUNNEL|ENGINEERING|BELT_FUNNEL|DELIVER)$/.test(path),
    '终点须为 PICKUP、CART、HOPPER、FUNNEL、BELT_FUNNEL、DELIVER 或 ENGINEERING，途经步骤使用 MERGE、TRAVEL、DISPATCH、BELT 或 EJECT');
  const steps=path.split(','),offset=new Map(events.map((e,i)=>[e,i]));
  const progress=new Map(),seen={},locations={};
  let arrivals=0,amount=0,unpriced=0,value36=0;
  const sources=new Set();
  replay(rewards,host,(e,lines,parts)=>{
    if(offset.get(e)<start)return;
    seen[e.action]=(seen[e.action]||0)+1;
    let matched=false;
    for(const [i,k] of lines.entries()){
      const n=progress.get(k)||0;
      if(steps[n]!==e.action)continue;
      if(!parts){progress.set(k,n+1);continue}
      const part=parts[i],source=rewards.samples[part.sample-1];
      const item=source.items[part.slot];
      matched=true;amount+=part.amount;sources.add(source.root);
      locations[e.intake.host]=(locations[e.intake.host]||0)+part.amount;
      if(item.unit36)value36+=item.unit36*part.amount;
      else unpriced+=part.amount;
    }
    if(matched)arrivals++;
  });
  return {path,seen,arrivals,amount,unpriced,value36,locations,sources:[...sources]};
}
function check(before,after,path){
  const z=compare(before,after),a=before.buildingDiscovery,d=after.buildingDiscovery;
  assert(a?.witnessed&&d?.run===a.run,'需要同一批次的完整快照');
  const start=a.sideRewards?.receipts?.length||0;
  const proof=trace(d.sideRewards,d.host,start,path),gaps=[];
  if(!proof.arrivals)gaps.push('noLinkedRoute');
  if(proof.unpriced)gaps.push('missingPrice');
  if(z.after.discovery.session.needsReview||z.missingPending)gaps.push('review');
  return {...proof,inTransit:z.after.discovery.arrivals?.ground.inTransit||0,openStacks:z.after.discovery.arrivals?.ground.openStacks||0,gaps};
}
if(require.main===module)try{
  const args=process.argv.slice(2);assert.equal(args.length,3,'请输入路径、前快照、后快照');
  const result=check(...args.slice(1).map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^\uFEFF/,''))),args[0]);
  console.log(JSON.stringify(result,null,2));if(result.gaps.length)process.exitCode=2;
}catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'快照读取或字段检查失败');process.exitCode=1}
module.exports={check,trace};
