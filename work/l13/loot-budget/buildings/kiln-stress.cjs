'use strict';
const assert=require('node:assert/strict');
const {replay}=require('./receipts.cjs');

// Vary the actual unit counts, not the value of the outputs. Replay from
// the two presses in the Java export. No output price or recipe is assumed.
function sweep(side,host){
  const f=structuredClone(side),events=f.receipts;
  const [pull,hand]=events.splice(-2);
  assert.equal(pull.action,'PULL');assert.equal(hand.action,'COLLECT');
  const last=events.at(-1),branch=events.length;
  assert(last.lava&&last.products[0].prior);
  const original=f.samples[last.sample-1].items[last.slot].unit36;
  const item=(branch,action,amount,extra)=>({sample:last.sample,slot:last.slot,branch,action,amount,window:last.window,...extra});
  const move=(from,into,count)=>({motion:{from,into,count,base:0,host}});
  const intake=n=>({intake:{host,before:n,left:0,increase:n}});
  events.push(item(branch,'EJECT',0,move(branch,0,2)),item(branch,'SAW',0,move(branch,0,2)));
  const id=events.length+1,initial=replay(f,host).result;
  const base=initial.ground.fluid;
  let trials=0;
  for(let total=2;total<=32;total++)for(let main=1;main<total;main++){
    const other=total-main;
    events.length=id-1;
    events.push(item(branch,'YIELD',0,{...move(branch,id,2),products:[
      {item:'minecraft:stone',count:main},{item:'minecraft:gravel',count:other}]}));
    // Deliver the last output first. Its remainder must stay with that
    // output, including fractional 1/36000-point costs.
    events.push(item(id+4096,'EJECT',0,move(id+4096,0,other)),
                item(id+4096,'HOPPER',other,intake(other)),
                item(id,'EJECT',0,move(id,0,main)),item(id,'PICKUP',main,{actor:hand.actor,...intake(main)}));
    const z=replay(f,host).result,g=z.ground,paid=Math.floor(7200*main/total);
    assert.equal(g.fluid.player36000-base.player36000,paid);
    assert.equal(g.fluid.device36000-base.device36000,7200-paid);
    assert.equal(g.fluid.pending36000,base.pending36000-7200);
    assert.equal(z.known36-initial.known36,Math.floor(original*main/total));
    assert.equal(z.known36-initial.known36+g.device36-initial.ground.device36,original);
    assert.equal(g.productShares.slice(-2).reduce((v,x)=>v+x.net36000,0),original*1000-7200);
    trials++;
  }
  return {trials,source36:original,cost36000:7200};
}
module.exports={sweep};
