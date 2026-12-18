'use strict';
// Offline comparison for a finite, already rolled inventory. It never modifies a live
// container. IDs are stable local container keys, not player names or GUI slots.
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {classify}=require('./budget.cjs');

function spread(sites,points,price,seed) {
  assert(Array.isArray(sites) && sites.length<=4096 && typeof seed==='string');
  assert(Number.isFinite(points) && points>=0 && points<=1e6);
  // Current dictionary uses ninths for iron nuggets. Never round a price down.
  let left=Math.floor(points*9);
  const initial=left,ids=new Set();
  const rows=sites.map(({key,stacks})=>{
    assert(typeof key==='string' && key && !ids.has(key),'Invalid or duplicate container');
    ids.add(key);
    assert(Array.isArray(stacks) && stacks.length<=54);
    const order=createHash('sha256').update(JSON.stringify([seed,key])).digest('hex');
    const slots=stacks.map((stack,i)=>{
      const {id,count}=stack;
      assert(typeof id==='string' && id && Number.isInteger(count) && count>=1 && count<=64);
      if (classify(id)!=='bulk') return {stack,i,kept:count};
      const cost=price(id)*9;
      assert(Number.isSafeInteger(cost) && cost>0,'Missing or unsupported bulk price '+id);
      return {stack,i,kept:0,cost};
    });
    const queue=slots.filter(s=>s.cost).sort((a,b)=>a.cost-b.cost || a.i-b.i);
    return {key,order,slots,queue};
  });
  const active=rows.filter(r=>r.queue.length);
  const compare=(a,b)=>a.order<b.order?-1:a.order>b.order?1:0;
  // First maximize the number of original sites that retain a resource. Only then
  // allocate further units round-robin. No splitting blocks or moving loot to other sites.
  active.sort((a,b)=>a.queue[0].cost-b.queue[0].cost || compare(a,b));
  let touched=0;
  function grant(r) {
    const s=r.queue[0];
    if (!s || left<s.cost) return false;
    left-=s.cost;
    if (++s.kept===s.stack.count) r.queue.shift();
    return true;
  }
  for (const r of active) if (grant(r)) touched++;
  active.sort(compare);
  let changed;
  do {
    changed=false;
    for (const r of active) if (grant(r)) changed=true;
  } while (changed);
  return {spent:(initial-left)/9,eligible:active.length,touched,sites:rows.sort(compare).map(r=>({
    key:r.key,slots:r.slots.map(({stack,kept})=>kept?{...stack,count:kept}:null)
  }))};
}
module.exports={spread};
