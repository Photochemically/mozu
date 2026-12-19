'use strict';
// Deterministic stress test over the original items in one shared, already rolled building.
// A key identifies a container, never a player or an opening order.
const assert=require('node:assert/strict');
const {policy,odds,classify,anyHit,plan}=require('../budget.cjs');
const rules=require('./policy.json');
const {random}=require('./draw.cjs');
const scale=36; // handles quarters and ninths together
const priority=new Set(rules.priorityTables);
const secondary=new Set(rules.secondary);
const workshop=new Set(rules.workshop.map(x=>'minecraft:'+x));
assert.equal(rules.mode,'offline-proposal');
assert(rules.workshopShare>0 && rules.secondaryShare>0 && rules.workshopShare+rules.secondaryShare<1);
assert.equal(secondary.size,rules.secondary.length);
for(const id of secondary)assert(!workshop.has(id) && classify(id)==='other');
assert.equal(priority.size,rules.priorityTables.length);
assert.equal(workshop.size,rules.workshop.length);
for(const id of workshop)assert.equal(classify(id),'other');
for(const k of ['minecraft:map','minecraft:filled_map','minecraft:bread','minecraft:torch'])assert(!workshop.has(k));
for(const a of [rules.looseDiamondUnits,rules.diamondWithSalvage,...odds.map(k=>rules.pieces[k])]) {
  assert(a.length===5 && a.every((n,i)=>Number.isSafeInteger(n) && n>=0 && (!i || n>=a[i-1])));
}
assert(rules.looseDiamondUnits.every((n,i)=>n<=rules.diamondWithSalvage[i]));
function category(id,prices) {
  const original=classify(id);
  if(original!=='other')return original;
  if(prices.recovered.has(id))return 'bulk';
  if(secondary.has(id))return 'secondary';
  return workshop.has(id)?'workshop':'other';
}
function treatment(input,scope,charges={}) {
  const prior=plan(input,scope,charges);
  if(!prior)return null;
  const index=scope.tier-1;
  const gates={};
  // One independent gate for each group in the entire building. Do not apply prior.keep a second time.
  for(const k of odds) {
    const raw=anyHit(input.rows,k);
    gates[k]=raw ? Math.min(1,policy.anyHitCeiling[k][index]/raw) : 0;
  }
  return {index,gates,cap:prior.cap,charged:prior.charged,overrun:prior.overrun,
    units:Math.floor(Math.max(0,prior.cap-prior.charged)*scale)};
}
// Optional quality quotes replace the full unit cost. They may not discount
// the base, bypass the original group, or charge an item that was not retained.
function prepare(sites,prices,seed,quote=null) {
  assert(Array.isArray(sites) && sites.length<=4096 && typeof seed==='string');
  const keys=new Set(),rows=[],items=[];
  const gates=random(seed,'group'),rank=random(seed,'rank');
  const draws=Object.fromEntries(odds.map(k=>[k,gates()]));
  const ordered=sites.slice().sort((a,b)=>a.key<b.key?-1:a.key>b.key?1:0);
  for(const {key,table,stacks} of ordered) {
    assert(typeof key==='string' && key && !keys.has(key),'Duplicate or invalid site');
    keys.add(key);
    assert(typeof table==='string' && table && Array.isArray(stacks));
    const site=rows.length;
    const row={key,table,main:priority.has(table),order:rank(),stacks};
    rows.push(row);
    stacks.forEach(({id,count},index)=>{
      assert(typeof id==='string' && id && Number.isSafeInteger(count) && count>0 && count<=1000000);
      let group=category(id,prices);
      const base=prices.economic(id);
      const quoted=quote?.(stacks[index]);
      if(quoted!=null) {
        assert(Number.isFinite(quoted) && quoted>=base,'Invalid quality price '+id);
        if(group==='other' && quoted>base)group='bulk';
      }
      const cost=(quoted??base)*scale;
      if(group!=='other')assert(Number.isSafeInteger(cost) && cost>0,'Missing managed price '+id);
      const salvage=prices.recovered.get(id)?.materials['minecraft:diamond']??0;
      assert(!salvage || group==='apex' || group==='gear',id);
      items.push({id,index,count,group,cost,site,main:row.main,order:rank(),salvage,
        ...(id==='minecraft:book' && quoted>base ? {premiumBook:true} : {}),
        gems:id==='minecraft:diamond'?1:id==='minecraft:diamond_block'?9:0});
    });
  }
  // Random ties are reproducible. Opening the same sites in a different order changes nothing.
  const byRank=(a,b)=>Number(b.main)-Number(a.main)||a.order-b.order;
  const rare=Object.fromEntries(odds.map(k=>[k,items.filter(s=>s.group===k).sort(byRank)]));
  const queues={};
  for(const k of ['workshop','bulk','secondary']) {
    const bySite=new Map();
    for(const s of items)if(s.group===k) {
      if(!bySite.has(s.site))bySite.set(s.site,[]);
      bySite.get(s.site).push(s);
    }
    queues[k]=[...bySite.values()];
    for(const q of queues[k])q.sort((a,b)=>a.order-b.order);
  }
  const cheap=new Map();
  for(const s of items)if(['workshop','bulk'].includes(s.group) && !s.gems) {
    const incumbent=cheap.get(s.site);
    if(!incumbent || s.cost<incumbent.cost)cheap.set(s.site,s);
  }
  const cover=[...cheap.values()].sort((a,b)=>a.cost-b.cost || byRank(a,b));
  return {rows,items,rare,queues,draws,cover};
}

function distribute(sample,budget,coverFirst=true,utilityId=null) {
  if(!budget)return null;
  const {index,gates,units}=budget;
  let books=budget.bookLimit;
  assert(books===undefined || (Number.isSafeInteger(books) && books>=0),'Invalid book limit');
  const fits=s=>!s.premiumBook || books!==0;
  const {rows,items,rare,queues,draws}=sample;
  const kept=rows.map(r=>new Array(r.stacks.length).fill(0));
  const filled=rows.map(()=>false);
  for(const s of items)if(s.group==='other') {
    kept[s.site][s.index]=s.count;
    filled[s.site]=true;
  }
  let left=units,diamonds=rules.looseDiamondUnits[index],potential=rules.diamondWithSalvage[index];
  function grant(s,n) {
    if(s.premiumBook && books!==undefined) {
      assert(s.group==='workshop' && n<=books);
      books-=n;
    }
    kept[s.site][s.index]+=n;
    left-=n*s.cost;
    diamonds-=s.gems*n;
    potential-=(s.gems+s.salvage)*n;
    filled[s.site]=true;
  }
  const counts={};
  for(const k of ['growth','apex','artifact','gear']) {
    counts[k]=0;
    if(draws[k]>=gates[k])continue;
    for(const s of rare[k]) {
      const remaining=rules.pieces[k][index]-counts[k];
      if(!remaining)break;
      const n=Math.min(s.count,remaining,Math.floor(left/s.cost),
        s.salvage?Math.floor(potential/s.salvage):Infinity);
      if(n>0) {
        grant(s,n);
        counts[k]+=n;
      }
    }
  }
  // Optional offline comparison. A single existing utility item may take the
  // first bulk slot after rare gates. It stays in its original stack and pays full cost.
  if(utilityId!==null) {
    let first;
    for(const s of items)if(s.id===utilityId) {
      assert(s.group==='bulk' && !s.gems && !s.salvage,'Invalid utility item');
      if(!first || s.order<first.order)first=s;
    }
    if(first && first.cost<=left)grant(first,1);
  }
  const looseLeft=()=>Math.min(diamonds,potential);
  // Leave useful items in as many original containers as the remaining budget permits.
  // Within a round, cover empty locations before increasing an existing stack.
  function rounds(queues,limit,coreOnly=false,once=false) {
    const floor=left-limit;
    const active=queues.filter(q=>!coreOnly || q[0].main);
    while(active.length && left>floor) {
      const candidates=[];
      for(const q of active) {
        const s=q.find(t=>fits(t) && t.gems<=looseLeft() && t.cost<=left-floor && kept[t.site][t.index]<t.count);
        if(s)candidates.push(s);
      }
      if(!candidates.length)break;
      candidates.sort((a,b)=>Number(filled[a.site])-Number(filled[b.site]) ||
        rows[a.site].order-rows[b.site].order);
      let changed=false;
      for(const s of candidates)if(fits(s) && s.cost<=left-floor && s.gems<=looseLeft()) {
        grant(s,1);
        changed=true;
      }
      if(!changed)break;
      if(once)break;
    }
  }
  // Protect at most one first pass in the treasure rooms, within the same shared envelope.
  const portions=Math.floor(left*rules.workshopShare),secondaryLimit=Math.floor(left*rules.secondaryShare);
  let covered=0;
  if(coverFirst)for(const s of sample.cover) {
    if(s.cost>left)break;
    if(filled[s.site] || !fits(s))continue;
    grant(s,1);
    if(s.group==='workshop')covered+=s.cost;
  }
  rounds(queues.secondary,Math.min(left,secondaryLimit),false,true);
  const reserve=Math.min(left,Math.max(0,portions-covered));
  rounds(queues.bulk,left-reserve,true,true);
  rounds(queues.workshop,reserve);
  rounds(queues.bulk,left);
  rounds(queues.workshop,left);
  assert(left>=0 && diamonds>=0 && potential>=0);
  return {spent:(units-left)/scale,counts,diamonds:rules.looseDiamondUnits[index]-diamonds,
    diamondPotential:rules.diamondWithSalvage[index]-potential,filled,kept};
}

function retained(sample,result) {
  return sample.rows.map(({key,table,stacks},s)=>({key,table,stacks:stacks.map((v,i)=>{
    const count=result.kept[s][i];
    return count?{...v,count}:null;
  })}));
}
module.exports={category,treatment,prepare,distribute,retained};
