'use strict';
// A proposal for whole-building expectations, not a hook or a per-world grant ledger.
const assert = require('node:assert/strict');
const {analyzeTable} = require('../loot-valuation/loot-table.cjs');
const policy = require('./policy.json');
const odds = ['growth','artifact','gear','apex'];
const classes = [...odds,'bulk'];
const fraction = x => Number.isFinite(x) && x >= 0 && x <= 1;
const positive = x => Number.isFinite(x) && x > 0;
const total = values => values.reduce((a,b)=>a+b,0);

function classifier(spec) {
  assert(spec.schema===1 && spec.mode==='offline-proposal');
  const ascending = (list,valid) => assert(Array.isArray(list) && list.length===5 &&
    list.every((x,i)=>valid(x) && (!i || x>=list[i-1])), 'Invalid tier schedule');
  ascending(spec.mainChestUpper,positive);
  const sizes = ['S','M','L','X'].map(k=>spec.sizeUnits[k]);
  assert(sizes.every((x,i)=>positive(x) && (!i || x>=sizes[i-1])));
  for (const k of odds) ascending(spec.anyHitCeiling[k],fraction);
  assert.deepEqual(spec.anyHitCeiling.growth.slice(0,2),[0,0]);
  const ids = new Map();
  for (const k of classes) for (const id of spec[k]) {
    assert(/^[a-z0-9_]+:[a-z0-9_/]+$/.test(id) && !ids.has(id),'Duplicate or invalid ID '+id);
    ids.set(id,k);
  }
  // Only reviewed direct conversions inherit a group. Charge the source once,
  // never both the received item and hypothetical processed products.
  for (const [source,result] of Object.entries(spec.convertibleSources)) {
    assert(/^[a-z0-9_]+:[a-z0-9_/]+$/.test(source) && !ids.has(source),'Duplicate or invalid ID '+source);
    assert(spec.growth.includes(result) || spec.bulk.includes(result),'Unreviewed conversion '+result);
    ids.set(source,ids.get(result));
  }
  for (const id of ['minecraft:map','minecraft:filled_map','minecraft:bread','minecraft:torch'])
    assert(!ids.has(id),'Protected utility '+id);
  return id => ids.get(id) ?? 'other';
}
const classify = classifier(policy);

// Read individual values once and project the actual selection tree once per root.
// Summing item hit rates would overcount within a pool or a nested table.
function measure(tables,price) {
  const cache = new Map();
  return id => {
    if (cache.has(id)) return cache.get(id);
    const raw = analyzeTable(tables,id), projected = analyzeTable(tables,id,{project:classify});
    for (const r of [raw,projected]) assert(r.complete,id+' '+r.warnings.join(', '));
    const points = Object.fromEntries([...classes,'other'].map(k=>[k,0]));
    const pending = {};
    for (const [item,row] of raw.items) {
      const value = price(item), key = classify(item);
      if (value==null) {
        pending[item]=row.expected;
      } else {
        assert(Number.isFinite(value) && value>=0,item);
        points[key]+=row.expected*value;
      }
    }
    const hit = Object.fromEntries(odds.map(k=>[k,projected.items.get(k)?.atLeastOnce ?? 0]));
    assert(Object.values(hit).every(fraction));
    const result = {points,pending,hit,items:raw.items};
    cache.set(id,result);
    return result;
  };
}

function building(get,counts) {
  assert(counts && Object.keys(counts).length);
  const rows = Object.entries(counts).map(([table,n])=>{
    assert(Number.isSafeInteger(n) && n>0 && n<=4096,table);
    return {n,...get(table)};
  });
  const points = Object.fromEntries([...classes,'other'].map(k=>[k,total(rows.map(r=>r.n*r.points[k]))]));
  const pending = {};
  for (const r of rows) for (const [id,n] of Object.entries(r.pending))
    pending[id]=(pending[id]??0)+n*r.n;
  return {rows,points,pending,managed:total(classes.map(k=>points[k])),references:total(rows.map(r=>r.n))};
}

// The hypothetical accept/reject decision is shared by one class in one container.
// It is independent across containers. No reroll or renormalization of original pools.
function anyHit(rows,group,keep=1) {
  assert(fraction(keep));
  const logMiss = total(rows.map(r=>{
    const p = r.hit[group];
    assert(fraction(p) && Number.isSafeInteger(r.n) && r.n>0);
    return r.n*Math.log1p(-keep*p);
  }));
  return logMiss===0 ? 0 : -Math.expm1(logMiss);
}
function maxKeep(rows,group,cap) {
  assert(fraction(cap));
  if (!cap) return 0;
  if (anyHit(rows,group)<=cap) return 1;
  let lo=0,hi=1;
  for (let i=0;i<52;i++) {
    const t=(lo+hi)/2;
    if (anyHit(rows,group,t)>cap) hi=t;
    else lo=t;
  }
  return lo;
}

// Callers must positively identify a new managed layout. Special access routes use
// the resolved instance tier. External, personal, gold and historical content is out.
function plan(input,scope,charges={}) {
  if (scope?.kind!=='exploration' || scope.fresh!==true) return null;
  const {tier,size}=scope;
  assert(Number.isInteger(tier) && tier>=1 && tier<=5,'Unknown resolved tier');
  assert(Object.hasOwn(policy.sizeUnits,size),'Unknown size');
  const cap=policy.mainChestUpper[tier-1]*policy.sizeUnits[size];
  // Additional sources consume the same envelope. Affix charge = incremental gain only.
  const otherCosts=Object.entries(charges).map(([key,n])=>{
    assert(['tech','gem','affixGain','extraGear','boss'].includes(key) && Number.isFinite(n) && n>=0,key);
    return n;
  });
  const charged=total(otherCosts);
  assert(Number.isFinite(charged));
  const available=Math.max(0,cap-charged);
  const keep={};
  for (const k of odds) keep[k]=maxKeep(input.rows,k,policy.anyHitCeiling[k][tier-1]);
  // No eligible tier can create a missing source. Prioritize rare items over repeated metal stacks.
  const rare=total(odds.map(k=>input.points[k]*keep[k]));
  if (rare>available) for (const k of odds) keep[k]*=available/rare;
  keep.bulk=input.points.bulk ? Math.min(1,Math.max(0,available-rare)/input.points.bulk) : 1;
  if (!available) for (const k of classes) keep[k]=0;
  const retained=total(classes.map(k=>keep[k]*input.points[k]));
  const after=Object.fromEntries(odds.map(k=>[k,anyHit(input.rows,k,keep[k])]));
  for (const k of odds) assert(after[k]<=policy.anyHitCeiling[k][tier-1]+1e-10);
  assert(retained<=available+1e-8);
  const missing=Object.keys(input.pending).filter(id=>classify(id)!=='other' && keep[classify(id)]>0);
  return {cap,charged,keep,after,retained,headroom:missing.length?null:Math.max(0,available-retained),
    missing,overrun:Math.max(0,charged-cap),other:input.points.other,pending:input.pending};
}
module.exports={policy,classes,odds,classifier,classify,measure,building,anyHit,maxKeep,plan};
