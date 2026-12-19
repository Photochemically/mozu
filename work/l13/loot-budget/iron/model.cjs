'use strict';
const assert=require('node:assert/strict');
const {random}=require('../large/draw.cjs');
const {category}=require('../large/allocate.cjs');
const bucket='minecraft:bucket',ingot='minecraft:iron_ingot';
const direct=new Map([[ingot,9],['minecraft:iron_nugget',1],['minecraft:iron_block',81]]);

// All quantities are integer nuggets. Alternative processes consume the same item.
function materials(prices,source) {
  const yields=new Map();
  for(const id of new Set([...direct.keys(),...source.smeltable,...prices.recovered.keys(),bucket])) {
    const loose=direct.get(id)??0;
    const gear=prices.recovered.get(id)?.materials[ingot]??0;
    const smelt=Number(source.smeltable.has(id));
    const arc=id===bucket?27:0;
    if(!loose && !gear && !smelt && !arc)continue;
    assert(Number.isSafeInteger(gear) && gear>=0);
    assert(!(loose && (gear || smelt || arc)) && !(arc && (gear || smelt)));
    yields.set(id,{loose,smelt,half:Math.max(smelt,9*Math.floor(gear/2)),full:Math.max(smelt,gear*9),arc});
  }
  return yields;
}

// Compare, never combine, (1) existing limits, (2) counting the empty bucket
// at its possible material value, (3) also precharging the coke conversion margin.
function policies(prices,source,yields) {
  const recovered=new Map(prices.recovered);
  assert(!recovered.has(bucket) && category(bucket,prices)==='other');
  recovered.set(bucket,{materials:{[ingot]:3},full:3*source.iron});
  function scenario(margin) {
    const costs=new Map();
    for(const [id,y] of yields) {
      const base=prices.economic(id);
      if(base==null)continue; // Never turn an unknown managed item into a zero-price grant.
      const materialValue=recovered.get(id)?.full??source.iron*(y.loose+y.full)/9;
      const converted=materialValue+margin*(y.loose+y.full+y.arc)/9;
      // All ingredients have denominators dividing 36.
      const units=Math.round(36*converted);
      assert(Math.abs(units-36*converted)<1e-8);
      costs.set(id,Math.max(base,units/36));
    }
    return {...prices,recovered,economic:id=>costs.get(id)??prices.economic(id)};
  }
  const premium=source.steelValue-source.iron-source.fuels.coke.cost;
  assert(premium>0);
  return {prior:prices,bucketReserve:scenario(0),precharge:scenario(premium)};
}

// Use one independent order per building. All prefixes are subsets of the SAME roll.
// A field observation narrows the selected counts, never the budget or unseen rolls.
function route(rows,seed,opened) {
  const rng=random(seed,'visit');
  const order=rows.map((r,i)=>({i,table:r.table,rank:rng()})).sort((a,b)=>a.rank-b.rank);
  if(opened) {
    const remaining=new Map(Object.entries(opened));
    return order.filter(({table})=>{
      const n=remaining.get(table)??0;
      if(!n)return false;
      remaining.set(table,n-1);
      return true;
    }).map(r=>r.i);
  }
  return order.map(r=>r.i);
}

function tally(sample,result,yields) {
  const sites=sample.rows.map(()=>({loose:0,smelt:0,half:0,full:0,arc:0}));
  let spent=0;
  for(const s of sample.items) {
    const n=result?result.kept[s.site][s.index]:s.count;
    assert(Number.isSafeInteger(n) && n>=0 && n<=s.count);
    if(s.group==='other')assert.equal(n,s.count);
    else spent+=n*s.cost;
    const y=yields.get(s.id);
    if(!n || !y)continue;
    const row=sites[s.site];
    row.loose+=n*y.loose;
    row.smelt+=n*y.smelt;
    row.half+=n*y.half;
    row.full+=n*y.full;
    row.arc+=n*y.arc;
  }
  if(result)assert.equal(spent/36,result.spent);
  return sites;
}

function settle(sites,order,source) {
  let loose=0,smelt=0,half=0,full=0,arc=0;
  const seen=new Set();
  for(const i of order) {
    assert(Number.isSafeInteger(i) && i>=0 && i<sites.length,'Unknown site');
    if(seen.has(i))continue; // Each container is shared, including after a revisit.
    seen.add(i);
    const row=sites[i];
    loose+=row.loose; smelt+=row.smelt; half+=row.half; full+=row.full; arc+=row.arc;
  }
  const total=loose+full+arc;
  const steel=Math.floor(total/9);
  // Margins compare steel to the SAME amount of recovered iron, not to the item plus iron.
  const margin=fuel=>steel*(source.steelValue-source.iron-fuel.cost);
  return {loose:loose/9,smeltOnly:Math.floor((loose+smelt)/9),
    halfGear:Math.floor((loose+half)/9),fullGear:Math.floor((loose+full)/9),
    bucketIron:arc/9,steel,leftover:total%9,cokeGain:margin(source.fuels.coke),
    charcoalGain:margin(source.fuels.charcoal)};
}
module.exports={materials,policies,route,tally,settle};
