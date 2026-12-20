'use strict';
const assert = require('node:assert/strict');
const policy = require('./policy.json');
const core = require('../../bridge/src/main/resources/b4/settlement-v1.json');
const tiers = require('../../bridge/src/main/resources/b4/tiers-v1.json');
const structure = require('../materials/settle-pack/data/expedition_bridge/expedition_tech/material_settle.json');
const {order,unique} = require('./sources.cjs');
const mc = s=>'minecraft:'+s;
const sum=(rows,f)=>rows.reduce((n,r)=>n+f(r),0);
const values=(rows,f)=>[...new Set(rows.map(f))].sort(order);
const units = points => {
  const amount=points*policy.scale;
  assert(Number.isSafeInteger(amount) && amount>0,'missing or invalid quote');
  return amount;
};
const effectKey=(id,potion,custom)=>JSON.stringify([id,potion,custom]);
const effectRules = new Map(policy.potionCases.map(r=>[effectKey(r.id,r.potion,r.custom),r]));
assert.equal(effectRules.size,policy.potionCases.length);
assert.equal(policy.scale,36);
assert.equal(core.scale,policy.scale);
assert.equal(tiers.scale,policy.scale);
assert.equal(structure.max_percent,policy.displayShare);
function keysOnly(o,keys) {
  assert.deepEqual(Object.keys(o).filter(k=>!keys.includes(k)),[],'unreviewed stack tag');
}
function profile(stack,effects) {
  const id=stack.id.slice(10), t=stack.tag??{};
  assert.equal(stack.id,mc(id));
  if(id==='potion'||id==='splash_potion') {
    keysOnly(t,['Potion','CustomPotionEffects','CustomPotionColor','display']);
    if(t.display)keysOnly(t.display,['Name','Lore']);
    const custom=(t.CustomPotionEffects??[]).map(e=>{
      keysOnly(e,['Id','Duration','Amplifier','ShowParticles','Ambient','ShowIcon']);
      assert(Object.hasOwn(effects.custom,e.Id),'unknown custom effect');
      return [e.Id,e.Amplifier??0,e.Duration];
    });
    const potion=t.Potion===undefined?null:t.Potion.slice(10);
    if(potion!==null)assert(t.Potion===mc(potion)&&Object.hasOwn(effects.base,potion),'unknown potion');
    const rule=effectRules.get(effectKey(id,potion,custom));
    assert(rule,'review new potion signature');
    const extra=custom.map(([n,amp,ticks])=>({effect:effects.custom[n],ticks,level:amp+1}));
    return {variant:[potion||'no_base',...extra.map(e=>e.effect+'_'+e.level+'_'+e.ticks)].join('+'),
      effects:[...(potion?[effects.base[potion]]:[]),...extra],points:rule.points};
  }
  if(id==='tipped_arrow') {
    keysOnly(t,['Potion']);
    const potion=t.Potion?.slice(10);
    assert(t.Potion===mc(potion) && Object.hasOwn(effects.base,potion),'unexpected potion tag');
    return {variant:potion};
  }
  if(id==='goat_horn') {
    keysOnly(t,['instrument']);
    assert.equal(t.instrument,mc('yearn_goat_horn'));
    return {variant:t.instrument.slice(10)};
  }
  if(id.startsWith('chainmail_')||id==='turtle_helmet'||id==='flint_and_steel') {
    keysOnly(t,['Damage']);
    assert.equal(t.Damage,id==='flint_and_steel'?1:0,'review wear');
    return {damage:t.Damage};
  }
  keysOnly(t,[]);
  return {};
}
function quote(row,prices,proof) {
  const {stack,source}=row, id=stack.id, short=id.slice(10);
  assert(['inventory','display'].includes(source));
  assert(Number.isInteger(stack.Count)&&stack.Count>=1 && stack.Count<=(source==='display'?1:64));
  const info=profile(stack,proof.effects);
  const old=prices.economic(id), manual=policy.proposedItems[short];
  const existing=core.items[id]??tiers.items[id];
  assert(!(manual && (old!=null||existing)), 'overlapping price '+id);
  if(old!=null && existing)assert.equal(units(old),existing.cost,'mismatch '+id);
  const price=manual?.[0]??old;
  assert(price>0,'unpriced '+id);
  const raw36=units(price), review36=units(info.points??price);
  if(Object.hasOwn(proof.recipes.alternatives,short))assert.equal(price,proof.recipes.alternatives[short]);
  if(short.startsWith('chainmail_'))assert(raw36>=proof.recipes.ironNugget36);
  // A potion quote supersedes the generic bottle. Neither a second reward nor an extra debit.
  const {points,...details}=info;
  const track=source==='inventory' ? (id===mc('diamond')?'observe-diamond':'observe-mechanism')
    : review36>=units(policy.reviewFloor)?'review-display':'preserve-display';
  return {id,...details,source,track,reference:manual?manual[1]:'prior',raw36,review36};
}
function summarize(rows) {
  return {slots:rows.length,units:sum(rows,r=>r.stack.Count),
    raw36:sum(rows,r=>r.quote.raw36*r.stack.Count),
    review36:sum(rows,r=>r.quote.review36*r.stack.Count)};
}
function compare(rows,band) {
  const cap=tiers.capacities[band];
  assert(cap?.length===5);
  const ceiling36=cap.map(n=>Math.floor(n*policy.displayShare/100));
  const reviewed=rows.filter(r=>r.quote.track==='review-display');
  const display=rows.filter(r=>r.source==='display');
  const cases={reviewOnly:summarize(reviewed).review36,allDisplays:summarize(display).review36,
    includeInventory:summarize(rows).review36};
  return Object.fromEntries(Object.entries(cases).map(([label,n])=>[label,ceiling36.map(c=>Math.max(0,n-c))]));
}
// Count at most once per source file. These are stress cases, not spawn probabilities.
function pressure(pieces,band) {
  const eligible=pieces.filter(p=>Object.hasOwn(p.excess36,band));
  const counts={};
  for(const label of ['reviewOnly','allDisplays','includeInventory']) {
    counts[label]=tiers.capacities[band].map((_,i)=>eligible.filter(p=>p.excess36[band][label][i]>0).length);
  }
  return {eligible:eligible.length,...counts};
}
function evaluate(scan,prices,proof) {
  unique(scan.entries);
  const data=scan.entries.map(r=>({...r,quote:quote(r,prices,proof)}));
  assert.deepEqual(values(data.filter(r=>r.quote.reference!=='prior'),r=>r.stack.id.slice(10)),
    Object.keys(policy.proposedItems).sort(order));
  const groups=new Map();
  for(const row of data) {
    const key=JSON.stringify(row.quote);
    if(!groups.has(key))groups.set(key,[]);
    groups.get(key).push(row);
  }
  const catalog = [...groups.keys()].sort(order).map((k,i)=>{
    const group=groups.get(k);
    for(const r of group)r.code=i;
    return {code:i,...group[0].quote,slots:group.length,units:sum(group,r=>r.stack.Count)};
  });
  const cases=catalog.filter(c=>c.effects);
  assert.equal(cases.length,policy.potionCases.length);
  // Each source file is counted once. No multiplication by linked pools or possible placements.
  const pieces=[];
  for(const template of values(data,r=>r.folder+'/'+r.template)) {
    const rows=data.filter(r=>r.folder+'/'+r.template===template),{linked}=rows[0];
    assert(rows.every(r=>JSON.stringify(r.linked)===JSON.stringify(linked)));
    const bands=values(linked,k=>{
      assert(tiers.targets[k],'review target outside extended trial '+k);
      return tiers.targets[k].size;
    });
    const known=bands.includes(null)?Object.keys(tiers.capacities):bands;
    const slots=rows.map(r=>({code:r.code,count:r.stack.Count,carrier:r.carrier,pos:r.pos,
      index:r.index,slot:r.slot,invisible:r.invisible}));
    const item={template,linked,...summarize(rows),
      reviewDisplay36:summarize(rows.filter(r=>r.quote.track==='review-display')).review36,
      allDisplay36:summarize(rows.filter(r=>r.source==='display')).review36,
      inventory36:summarize(rows.filter(r=>r.source==='inventory')).review36,slots};
    pieces.push({...item,excess36:Object.fromEntries(known.map(b=>[b,compare(rows,b)]))});
  }
  return {schema:1,scale:policy.scale,share:policy.displayShare,reviewFloor:policy.reviewFloor,wda:scan.wda,coverage:scan.coverage,
    excludedPricedSlots:scan.excludedPricedSlots,omitted:scan.omitted,recipes:proof.recipes,
    totalBySource:Object.fromEntries(['display','inventory'].map(s=>{
      const rows=data.filter(r=>r.source===s);
      return [s,{...summarize(rows),ids:values(rows,r=>r.stack.id).length,
        withPrior:values(rows.filter(r=>r.quote.reference==='prior'),r=>r.stack.id).length}];
    })),
    totalByAction:Object.fromEntries(values(data,r=>r.quote.track).map(k=>[k,summarize(data.filter(r=>r.quote.track===k))])),
    ceiling36:Object.fromEntries(Object.entries(tiers.capacities).map(([band,ns])=>[band,ns.map(n=>Math.floor(n*policy.displayShare/100))])),
    pressure:Object.fromEntries(Object.keys(tiers.capacities).map(band=>[band,pressure(pieces,band)])),
    catalog,pieces,liveDebit36:0};
}
module.exports={profile,quote,summarize,compare,evaluate,units,pressure};
