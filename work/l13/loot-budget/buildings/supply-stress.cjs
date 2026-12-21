'use strict';
const assert=require('node:assert/strict');
const {replay}=require('./receipts.cjs');

// Vary the receipts in memory, not the input files. Complementary rounding
// computes the pipe's share independently of the replay's manual allocation.
function dose(name,prior,fill,byHand=false){
  const lava=name==='lava',used=lava?100:250,previous=prior?.event||0;
  const before=(prior?.left||0)+fill,handBefore=byHand?1000:prior?.hand||0;
  const pipeUsed=Math.ceil(used*(before-handBefore)/before),handUsed=used-pipeUsed;
  assert(before>=used&&before<=1000&&handBefore<=before);
  return {fluid:'minecraft:'+name,before,previous,pipedIn:byHand?0:fill,handBefore,handUsed,pipeUsed,
    left:before-used,cost36000:lava?3600:0,...(byHand?{returned:'minecraft:bucket'}:{}),...(prior?{restored:true}:{})};
}
function fluids(snapshot){
  const {host,sideRewards:original}=snapshot.buildingDiscovery;
  const f=structuredClone(original),events=f.receipts;
  const a=events.at(-6),b=events.at(-2);assert(a.supply&&b.supply);
  const ref=replay(original,host).result;
  let trials=0,noTopUp=0,fractional=0;
  for(const [liquid,used] of [['lava',100],['water',250]]){
    const price=liquid==='lava'?3600:0;
    for(const hand of [false,true]){
      const start=hand?1000:used*2;
      const first=dose(liquid,null,start,hand);
      // Include the no-refill boundary and every integral refill to full.
      for(let fill=0;fill<=1000-first.left;fill++){
        const carry={event:a.motion.into,left:first.left,hand:first.handBefore-first.handUsed};
        const second=dose(liquid,carry,fill);
        const other=liquid==='lava'?'water':'lava';
        const x=dose(other,null,other==='lava'?100:250),y=dose(other,null,other==='lava'?100:250);
        // The other lane empties and is independently refilled from scratch.
        a.supply.doses=[first,x];b.supply.doses=[y,second];
        const z=replay(f,host).result,g=z.ground;
        assert.equal(z.known36,ref.known36);
        assert.equal(g.fluid.player36000,ref.ground.fluid.player36000);
        assert.equal(g.fluid.spent36000,7200);
        assert.equal(g.fluid.buckets,Number(hand&&price>0));
        assert.equal(g.returnedBuckets,Number(hand&&!price));
        assert.equal(g.supply.pipeIn+1000*Number(hand),second.left+700);
        assert.equal(g.supply.handUsed+g.supply.pipeUsed,700);
        assert.equal(g.supply.handUsed+second.handBefore-second.handUsed,1000*Number(hand));
        assert.equal(g.supply.restored,1);
        if(second.handBefore*used%second.before)fractional++;
        if(!fill)noTopUp++;
        trials++;
      }
    }
  }
  return {trials,fractional,noTopUp};
}
function deliveries(snapshot){
  const {host,sideRewards:original}=snapshot.buildingDiscovery;
  const f=structuredClone(original),events=f.receipts;
  const slot=events.at(-2),drain=events.at(-1);
  const ref=replay(original,host).result;
  const prior=ref.ground.ordinaryDrained-slot.ordinary;
  let trials=0,rejected=0;
  for(let total=2;total<=64;total++){
    slot.ordinary=drain.ordinary=total-1;drain.intake.before=drain.intake.increase=total;
    for(let left=1;left<total;left++){
      slot.left=left;
      const sent=total-left,n=Math.min(8,sent);
      slot.delivered=Array(n).fill(1);slot.delivered[0]+=sent-n;
      const counts=slot.delivered.slice();counts[trials%n]+=left;
      if(n===1)delete drain.targets;else drain.targets=counts;
      const z=replay(f,host).result;
      assert.equal(z.ground.ordinaryDrained,prior+total-1);
      assert.equal(z.ground.device36,ref.ground.device36);
      assert.equal(z.known36,ref.known36);
      assert.equal(z.ground.partialSlots,ref.ground.partialSlots);
      trials++;
      if(left===1&&sent>n){
        // Keep the total but move a previously delivered unit to another box.
        drain.targets=slot.delivered.slice();drain.targets[0]--;drain.targets[1]+=2;
        assert.throws(()=>replay(f,host));rejected++;
      }
    }
  }
  return {trials,rejected};
}
// Keep the physical receipts and prices fixed while varying which last hop
// delivered water and which delivered the lava top-up. Derive shares from
// the complementary Create fraction, independently of ground.cjs.
function suppliers(snapshot){
  const {host,sideRewards}=snapshot.buildingDiscovery;
  const f=structuredClone(sideRewards),ref=replay(sideRewards,host).result;
  const doses=f.receipts.filter(e=>e.supply?.recipe==='expedition_test:b4/trace_blend').slice(-2);
  const liquid=(n,k)=>doses[n].supply.doses.find(d=>d.fluid==='minecraft:'+k);
  const a=liquid(0,'water'),b=liquid(1,'water'),c=liquid(1,'lava');
  assert.deepEqual([a.before,b.before,c.pipedIn,c.pipeUsed],[600,350,100,10]);
  function apply(row,before,add,total){
    const used=row.pipeUsed-Math.ceil(row.pipeUsed*(total-before)/total);
    if(before)Object.assign(row,{ieBefore:before,ieIn:add,ieUsed:used});
    else {delete row.ieBefore;delete row.ieIn;delete row.ieUsed;}
    return before-used;
  }
  let trials=0,refused=0;
  for(let water=0;water<=600;water++)for(let lava=0;lava<=100;lava++){
    if(![0,1,300,599,600].includes(water)&&![0,1,50,99,100].includes(lava))continue;
    const carry=apply(a,water,water,600);
    const left=apply(b,carry,0,350)+apply(c,lava,lava,100);
    const {ground,known36}=replay(f,host).result;
    assert.equal(ground.supply.ieIn,water+lava);
    assert.equal(ground.supply.ieUsed+left,ground.supply.ieIn);
    assert.equal(ground.supply.pipeUsed,510);assert.equal(ground.supply.handUsed,190);
    assert.equal(known36,ref.known36);assert.deepEqual(ground.fluid,ref.ground.fluid);
    trials++;
    if(lava===50&&carry>0){
      apply(b,carry-1,0,350);
      assert.throws(()=>replay(f,host));refused++;
    }
  }
  return {trials,refused};
}
module.exports={fluids,deliveries,suppliers};
