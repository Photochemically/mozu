'use strict';
// Require a single source line through every requested step in the interval.
// A full pickup of an unrelated stack cannot finish the route of a moved one.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {compare}=require('../exterior/verify.cjs'),{replay}=require('./receipts.cjs');
function trace(rewards,host,start,path){
  const events=rewards?.receipts||[];
  assert(Number.isSafeInteger(start)&&start>=0&&start<=events.length);
  assert(/^(?:(?:MERGE|TRAVEL|BELT|EJECT|RELOAD|DISPATCH|(?:(?:HOPPER|PULL),)?(?:RESLOT,)?RELAY|SWITCH|PROCESS|SAW|CRUSH|MILL|GRIND|FEED|DIVERT|YIELD|REJOIN|RESUME_MILL|RESUME_CRUSH|RESUME_SAW|RESUME_TUNNEL|BASIN|JOIN|MILL_JOIN|DRAW_IE|DRAW_CREATE|MIX|STACK_GRIND|RESUME_BASIN),){0,16}(?:PICKUP|COLLECT|PULL|SPOUT|CART|HOPPER|FUNNEL|ENGINEERING|BELT_FUNNEL|DELIVER|(?:(?:HOPPER|PULL),)?(?:RESLOT,)?DRAIN)$/.test(path),
    '终点须为 PICKUP、COLLECT、PULL、SPOUT、CART、HOPPER、FUNNEL、BELT_FUNNEL、DELIVER、DRAIN、HOPPER,DRAIN、PULL,DRAIN 或 ENGINEERING，途经步骤使用 MERGE、TRAVEL、RELOAD、RESLOT、DISPATCH、RELAY、HOPPER,RELAY、PULL,RELAY、BELT、SWITCH、PROCESS、SAW、CRUSH、MILL、GRIND、FEED、DIVERT、YIELD、REJOIN、RESUME_MILL、RESUME_CRUSH、RESUME_SAW、RESUME_TUNNEL、BASIN、JOIN、MILL_JOIN、DRAW_IE、DRAW_CREATE、MIX、STACK_GRIND、RESUME_BASIN 或 EJECT');
  const steps=path.split(','),offset=new Map(events.map((e,i)=>[e,i]));
  const progress=new Map(),seen={},locations={};
  const inbound=new Map();
  let arrivals=0,amount=0,unpriced=0,value36=0;
  const sources=new Set(),material=new Map(),destinations=new Map();
  replay(rewards,host,(e,lines,parts,parent,costs,product,inputs,originRows,proof)=>{
    if(parent)for(const k of lines)if(product||material.has(parent))material.set(k,product||material.get(parent));
    // Keep the actual final item separate from the priced source. Never use
    // another line's transformation in the same interval to name a delivery.
    if(e.action==='PROCESS')for(const k of lines)material.set(k,e.product);
    // Freeze item and path at the actual intake. Later processing of a
    // remainder must never turn into evidence for the already removed part.
    if(e.action==='HOPPER'||e.action==='PULL'){
      inbound.set(e,new Map(lines.map(k=>{
        let n=0;
        if(offset.get(e)>=start){
          n=progress.get(k)||0;
          if(steps[n]===e.action&&['DRAIN','RELAY','RESLOT'].includes(steps[n+1]))n++;
        }
        return [k,{progress:n,item:material.get(k)}];
      })));
    }
    if(offset.get(e)<start)return;
    seen[e.action]=(seen[e.action]||0)+1;
    let matched=false;
    for(const [i,k] of lines.entries()){
      // Only the output inherits its source's path. The held remainder
      // does not count as processed merely by sharing an origin.
      if(parent)progress.set(k,inputs?Math.min(...inputs.map(id=>progress.get(id)||0)):progress.get(parent)||0);
      const rows=proof&&inbound.get(proof[i]),prior=rows?.get(e.action==='RELAY'?parent:k);
      if(e.action==='RELAY'&&prior)progress.set(k,prior.progress);
      if(proof)assert(prior,'漏斗转运未保留入槽时的物资归属');
      const n=prior?prior.progress:progress.get(k)||0;
      if(steps[n]!==e.action)continue;
      if(e.action==='RESLOT'){prior.progress++;continue}
      if(!parts){progress.set(k,n+1);continue}
      if(n!==steps.length-1)continue;
      const part=parts[i],source=rewards.samples[part.sample-1];
      const item=source.items[part.slot];
      const mix=originRows?.[i],from=mix?'mixed':item.item,root=mix?'mixed':source.root;
      const to=(prior?prior.item:material.get(k))||from,recipient=e.actor?'player-'+e.actor:e.action;
      const id=[root,from,to,recipient,e.intake.host].join('|');
      if(!destinations.has(id))destinations.set(id,{root,from,to,recipient,
        host:e.intake.host,amount:0,source36:0,unknown:0});
      const dest=destinations.get(id);dest.amount+=part.amount;
      if(item.unit36)dest.source36+=costs[i];
      else dest.unknown+=part.amount;
      matched=true;amount+=part.amount;
      if(mix)for(const row of mix){
        sources.add(row.root);
        const result=(dest.byOrigin??={})[row.origin]??={root:row.root,item:row.item,value36:0};
        result.value36+=row.value36;
      }else sources.add(source.root);
      locations[e.intake.host]=(locations[e.intake.host]||0)+part.amount;
      if(item.unit36)value36+=costs[i];
      else unpriced+=part.amount;
    }
    if(matched)arrivals++;
  });
  return {path,seen,arrivals,amount,unpriced,value36,locations,sources:[...sources],deliveries:[...destinations.values()]};
}
function check(before,after,path){
  const z=compare(before,after),a=before.buildingDiscovery,d=after.buildingDiscovery;
  assert(a?.witnessed&&d?.run===a.run,'需要同一批次的完整快照');
  const start=a.sideRewards?.receipts?.length||0;
  const proof=trace(d.sideRewards,d.host,start,path),gaps=[];
  if(!proof.arrivals)gaps.push('noLinkedRoute');
  if(path.split(',').some(s=>s==='REJOIN'||s.startsWith('RESUME_'))&&!(d.batch?.resumes>a.batch?.resumes))gaps.push('noResumeBoundary');
  if(d.sideRewards?.receipts?.slice(start).some(e=>e.action==='QUEUE_GAP'))gaps.push('unconfirmedQueue');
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
