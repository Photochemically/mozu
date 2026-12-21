'use strict';
// Deterministic offline stress test. The prices are deliberately synthetic
// to catch integer rounding, not a proposed change to any gift's price.
// Every original source must balance separately, even after partial draws.
const {replay}=require('./receipts.cjs'),{trace}=require('./route.cjs'),a=require('node:assert/strict')
let seed=20261221; const rand=n=>((seed=(Math.imul(seed,1664525)+1013904223)>>>0)>>>8)%n;
const host='minecraft:overworld',gift='immersiveengineering:gameplay/hero_of_the_village/machinist';
const back={split:0,relayed:0,hopper:0,pull:0,viaBelt36:0};
let totals={seed,batches:0,inputs:0,ingredients:0,drawn:0,pulled:0,ordinary:0,known36:0};
for(let round=0;round<1024;round++){
 const f={samples:[],receipts:[]},emit=(ref,action,extra={})=>f.receipts.push({...ref,action,window:2,amount:0,...extra});
 let pieces=0,prev=0,ref,expected=0;
 let k=2+rand(8);totals.inputs+=k;
 for(let i=0;i<k;i++){
   const count=1+rand(5),unit36=1+rand(1000);
   expected+=count*unit36;
   const sample=f.samples.push({root:gift,stage:'GENERATED',items:[{item:'immersiveengineering:component_steel',count,unit36}]});
   ref={sample,slot:0};const from=emit(ref,'DROP');
   const id=emit(ref,i?'JOIN':'BASIN',{motion:{from,into:prev,count,base:pieces,host}});
   prev=i?id:from;ref.branch=id;pieces+=count;
 }
 const loads=[];totals.ingredients+=pieces;totals.known36+=expected;
 // Keep a positive remainder for Create and a preceding IE or hopper withdrawal.
 const via=1+rand(pieces-1),ordinary=rand(65-via);totals.ordinary+=ordinary;
 let pull=0,land=0;
 for(let i=0;i<via;i++){
   const before=pieces--;
   if(rand(2)){
     const id=emit(ref,'DRAW_IE',{motion:{from:prev,into:f.receipts.length+1,count:1,base:pieces,host}});
     loads.push(emit({...ref,branch:id},'HOPPER',{amount:1,intake:{host,before:1,left:0,increase:1}}));land++;
   }else{
     loads.push(emit(ref,'PULL',{amount:1,intake:{host,before,left:pieces,increase:1}}));pull++;
   }
 }
 totals.pulled+=pull;totals.drawn+=land;
 emit(ref,'DRAW_CREATE',{motion:{from:prev,into:f.receipts.length+1,count:pieces,base:0,host}});
 emit(ref,'PICKUP',{actor:1,amount:pieces,intake:{host,before:pieces,left:0,increase:pieces}});
 const first=f.receipts[loads[0]-1];
 emit({sample:first.sample,slot:0,branch:first.branch},'DRAIN',{ordinary,loads,intake:{host,before:ordinary+via,left:0,increase:ordinary+via}});
 const r=replay(f).result;
 a.equal(r.ground.device36+r.known36,expected);a.equal(r.outstanding,0);
 a.equal(r.ground.drained,via);a.equal(r.ground.ordinaryDrained,ordinary);
 for(const [i,s] of f.samples.entries()){
   const t=r.attribution[(i+1)+'/0'];a.equal(t.player36+t.device36,s.items[0].unit36*s.items[0].count);
 }
 // Sample the independent route verifier at fixed intervals.
 if(round%16===0){
   const landed=trace(f,host,0,'HOPPER,DRAIN'),pulled=trace(f,host,0,'PULL,DRAIN');
   a.equal(landed.amount,land);a.equal(pulled.amount,pull);
   a.equal(landed.value36+pulled.value36,r.ground.device36)
 }
 // Run a second branch over the same draws. Send the individual receipts
 // back in reverse order, after the remaining material was already claimed.
 // This catches rounding that depends on the current balance at relay time.
 if(ordinary+via>1){
   const cut=1+round%(ordinary+via-1);
   f.receipts.at(-1).targets=[cut,ordinary+via-cut];
   const g=replay(f).result.ground;
   a.equal(g.device36,r.ground.device36);
   const bins=g.splits[0].targets;
   a(bins[0].min+bins[1].min<=via&&bins[0].max+bins[1].max>=via);
   back.split++;
 }
 f.receipts.pop();
 for(const from of loads.slice().reverse()){
   const source=f.receipts[from-1],unit={sample:source.sample,slot:0,branch:source.branch};
   const intake={host,before:1,left:0,increase:1},into=f.receipts.length+1;
   emit(unit,'RELAY',{intake,motion:{from,into,count:1,base:0,host}});
   const child={...unit,branch:into};
   emit(child,'EJECT',{motion:{from:into,into:0,count:1,base:0,host}});
   emit(child,'PICKUP',{actor:2,amount:1,intake});
   back[source.action.toLowerCase()]++;back.relayed++;
 }
 const earned=replay(f),z=earned.result;
 a.equal(z.ground.device36,0);a.equal(z.known36,expected);a.equal(z.outstanding,0);
 a.equal(z.ground.relayed,via);a.equal(z.ground.inTransit+z.ground.openStacks,0);
 a.equal(earned.earned({through:f.receipts.length,actor:2,window:2}),r.ground.device36);
 for(const [i,s] of f.samples.entries()){
   const t=z.attribution[(i+1)+'/0'];a.equal(t.device36,0);a.equal(t.player36,s.items[0].unit36*s.items[0].count);
 }
 if(round%16===0){
   const path=trace(f,host,0,'RELAY,EJECT,PICKUP');
   a.equal(path.amount,via);a.equal(path.value36,r.ground.device36);
 }
 back.viaBelt36+=r.ground.device36;
 totals.batches++;
}
a.deepEqual(totals,{seed:20261221,batches:1024,inputs:5555,ingredients:16884,drawn:4216,
  pulled:4158,ordinary:28341,known36:8368094});
a.equal(back.hopper,totals.drawn);a.equal(back.pull,totals.pulled);
console.log(JSON.stringify({...totals,back}));
