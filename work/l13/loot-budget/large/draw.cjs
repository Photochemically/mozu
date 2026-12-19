'use strict';
// Independent offline draws at Luck 0. This samples the model, not the game's PRNG or slot splitter.
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {analyzeTable,resolveCountSpec,choices,chanceFor,itemInfo}=require('../../loot-valuation/loot-table.cjs');

function random(...key) {
  let state=createHash('sha256').update(JSON.stringify(key)).digest().readUInt32LE(0);
  return ()=>{
    state=(state+0x6D2B79F5)>>>0;
    let t=Math.imul(state^(state>>>15),1|state);
    t^=t+Math.imul(t^(t>>>7),61|t);
    return ((t^(t>>>14))>>>0)/4294967296;
  };
}
function pick(pmf,fallback) {
  const entries=[...pmf].filter(([,p])=>p>0);
  let sum=0;
  const bins=entries.map(([value,p])=>[value,sum+=p]);
  assert(sum<=1+1e-9);
  if(bins.length===1 && sum===1)return ()=>bins[0][0];
  return rng=>{
    const point=rng();
    for (const [value,end] of bins) if(point<end)return value;
    // No eligible entry on this roll must remain a miss.
    return fallback;
  };
}
// An optional observer attaches entry metadata without consuming the base draw stream.
function sampler(tables,describe=null) {
  const cache=new Map();
  function compile(id) {
    if(cache.has(id))return cache.get(id);
    const pools=[];
    for(const [index,pool] of tables.get(id).pools.entries()) {
      const chance=chanceFor(pool.conditions);
      if(!chance)continue;
      const draws=resolveCountSpec(pool.rolls);
      if(!draws.expected)continue;
      const rolls=pick(draws.pmf,0);
      const choicesForRoll=new Map();
      for(const [e,p] of choices(pool.entries)) {
        let draw=null;
        if(e.type==='minecraft:loot_table')draw=compile(e.name);
        else if(e.type==='minecraft:item') {
          const quantity=pick(itemInfo(e).count.pmf,0);
          const meta=describe?.(e,id,index,pool);
          draw=(rng,out)=>{
            const count=quantity(rng);
            if(count>0)out.push(meta==null?{id:e.name,count}:{id:e.name,count,meta});
          };
        }
        // Empty entries may be repeated. Accumulate their common no-op outcome.
        choicesForRoll.set(draw,(choicesForRoll.get(draw)??0)+p);
      }
      const choose=pick(choicesForRoll,null);
      pools.push((rng,out)=>{
        if(chance<1 && rng()>=chance)return;
        for(let n=rolls(rng);n>0;n--)choose(rng)?.(rng,out);
      });
    }
    const draw=(rng,out)=>{for(const pool of pools)pool(rng,out);};
    cache.set(id,draw);
    return draw;
  }
  const verified=new Map();
  return id=>{
    if(!verified.has(id)) {
      const exact=analyzeTable(tables,id);
      assert(exact.complete,id+' '+exact.warnings.join(', '));
      const draw=compile(id);
      verified.set(id,rng=>{const out=[];draw(rng,out);return out;});
    }
    return verified.get(id);
  };
}
module.exports={sampler,random};
