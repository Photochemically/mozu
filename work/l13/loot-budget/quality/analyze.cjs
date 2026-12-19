'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {archive}=require('../../audit-lib.cjs');
const {inspect,forgeDefault}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {tableLoader,openJar}=require('../../loot-valuation/sources.cjs');
const {rarityFacts}=require('../../apo-tower-review/audit-apo-tower.cjs');
const {inputs}=require('../stages.cjs');
const {encode,sizeOf}=require('../analyze.cjs');
const {measure,building}=require('../budget.cjs');
const {pricing}=require('../large/pricing.cjs');
const {prepare,treatment,distribute}=require('../large/allocate.cjs');
const {random,sampler}=require('../large/draw.cjs');
const {describe,annotate,quote,policy}=require('./model.cjs');
const gear=require('../../loot-gear-review/results.json');
const injection=require('../../loot-injection-review/loot-injection-review.json');
const palace=require('../palace.json');
const layouts=[...require('../../loot-valuation/building/layouts.json'),palace];
const trials=128, round=x=>{assert(Number.isFinite(x));return +x.toFixed(6);};

function verify() {
  const apo=openJar('Apotheosis-');
  assert.equal(apo.sha256,injection.sha256.apotheosis);
  assert.equal(openJar('Placebo-').sha256,injection.sha256.placebo);
  const rarity=rarityFacts(apo);
  assert.deepEqual(rarity,require('../../apo-tower-review/apo-tower-review.json').rarity);
  const forge=process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg');
  assert.equal(archive(forge).sha256,injection.sha256.forge);
  const classes=['item.enchantment.EnchantmentHelper','level.storage.loot.functions.EnchantWithLevelsFunction',
    'level.storage.loot.functions.EnchantRandomlyFunction'].map(x=>'net.minecraft.world.'+x);
  const api=inspect(forge,classes);
  assert(api.code(classes[1],'m_7372_').some(s=>s.includes('EnchantmentHelper.m_220292_')));
  for(const [i,m] of [[0,'m_220292_'],[2,'m_230979_']]) {
    const code=api.code(classes[i],m).join('\n');
    assert.match(code,/Items\.f_42517_[\s\S]+Items\.f_42690_[^\n]*\n[^\n]*ItemStack\."<init>":\(Lnet\/minecraft\/world\/level\/ItemLike;\)V[\s\S]+EnchantedBookItem\.m_41153_/);
  }
  return rarity.distributionLuck0;
}

function totals() {
  return {spent:0,qualityIncrement:0,overBudget:0,emptied:0,enchantUnits:0,enchantedBooks:0,
    treasureRequests:0,converted:0,epicOrBetter:0,mythic:0,withBoth:0};
}

// Two independent price comparisons on identical raw sites: ignoring quality at
// allocation and measuring afterwards, or charging it before any retention.
function record(row,sample,budget,adjusted) {
  const result=distribute(sample,budget);
  let paid=0,extra=0,books=0;
  for(const s of sample.items) {
    const n=result.kept[s.site][s.index];
    assert(n>=0 && n<=s.count);
    if(!n)continue;
    if(s.group!=='other')paid+=s.cost*n;
    const stack=sample.rows[s.site].stacks[s.index];
    const price=adjusted?stack.adjusted:stack.reference;
    if(!price)continue;
    const {request,quality}=price;
    if(adjusted && price.extra)assert(s.group!=='other' && s.cost===36*price.unit);
    extra+=n*price.extra;
    if(request) {
      row.enchantUnits+=n;
      if(s.id==='minecraft:book')books+=n;
      if(request.treasure)row.treasureRequests+=n;
    }
    if(quality) {
      row.converted+=n;
      if(quality==='epic' || quality==='mythic')row.epicOrBetter+=n;
      if(quality==='mythic')row.mythic+=n;
      if(request)row.withBoth+=n;
    }
  }
  assert.equal(paid/36,result.spent);
  if(adjusted)assert(books<=budget.bookLimit);
  row.enchantedBooks+=books;
  const total=result.spent+(adjusted?0:extra);
  assert(!adjusted || total<=budget.cap);
  row.spent+=total;
  row.qualityIncrement+=extra;
  row.overBudget+=Number(total>budget.cap);
  row.emptied+=result.filled.filter((ok,j)=>!ok && sample.rows[j].stacks.length).length;
  return result;
}

function replay(layout,prices,get,draw,count,observe=null) {
  const {structure,tables}=layout;
  const input=building(get,tables);
  assert(Object.keys(input.pending).every(k=>k==='silentgear:arrow'));
  const ids=Object.keys(tables).sort();
  const refs=ids.flatMap(table=>Array.from({length:tables[table]},(_,i)=>({table,key:table+'#'+i,run:draw(table)})));
  const key=JSON.stringify(ids.map(k=>[k,tables[k]]));
  const size=sizeOf(structure);
  const tiers=policy.maxEnchantRequest.map((_,i)=>{
    const budget=treatment(input,{kind:'exploration',fresh:true,size,tier:i+1});
    return {tier:i+1,budget,before:totals(),after:totals()};
  });
  let bookExcess=0;
  for(let trial=0;trial<count;trial++) {
    const seed=key+'@'+trial,rng=random(seed,'base'),state=random(seed,'quality');
    const entries=[];
    const sites=refs.map(({table,key,run})=>({table,key,stacks:run(rng).map(raw=>{
      const stack=annotate(raw,state);
      if(!stack.state)return stack;
      bookExcess+=raw.count-stack.count;
      stack.reference=quote(stack,5,prices,false);
      entries.push(stack);
      return stack;
    })}));
    const original=prepare(sites,prices,seed);
    for(const t of tiers) {
      record(t.before,original,t.budget,false);
      for(const s of entries)s.adjusted=quote(s,t.tier,prices);
      const adjusted=prepare(sites,prices,seed,s=>s.adjusted?.unit);
      assert.deepEqual(adjusted.draws,original.draws);
      const budget={...t.budget,bookLimit:policy.bookLimit[t.tier-1]};
      const retained=record(t.after,adjusted,budget,true);
      if(observe)observe({seed,sites,tier:t.tier,adjusted,budget,retained});
    }
  }
  const mean=r=>Object.fromEntries(Object.entries(r).map(([k,n])=>[k,n/count]));
  return {bookExcess:bookExcess/count,tiers:tiers.map(t=>({
    tier:t.tier,cap:t.budget.cap,before:mean(t.before),after:mean(t.after)}))};
}
function span(xs) {
  return [round(Math.min(...xs)),round(Math.max(...xs))];
}
function group(structure,prices,get,draw,count) {
  const rows=layouts.filter(l=>l.structure==='dungeons_arise:'+structure).map(l=>replay(l,prices,get,draw,count));
  const summarize=(i,k)=>Object.fromEntries(Object.keys(totals()).map(m=>[m,span(rows.map(r=>r.tiers[i][k][m]))]));
  return {structure,layouts:rows.length,meanExtraBooksRemoved:span(rows.map(r=>r.bookExcess)),
    tiers:rows[0].tiers.map((r,i)=>({tier:r.tier,cap:r.cap,before:summarize(i,'before'),after:summarize(i,'after')}))};
}
function calculate(count=trials) {
  assert(Number.isInteger(count)&&count>0&&count<=4096);
  const distribution=verify(),raw=tableLoader(),prices=pricing();
  const scenarios=inputs().map((map,i)=>{
    const get=measure(map,prices.economic),draw=sampler(map,describe(raw));
    return {includeOptional:!!i,buildings:gear.structures.map(s=>group(s.structure,prices,get,draw,count))};
  });
  const [base,optional]=scenarios;
  optional.buildings=optional.buildings.filter((b,i)=>JSON.stringify(b)!==JSON.stringify(base.buildings[i]));
  return {schema:1,mode:policy.mode,trials:count,distribution,policy,scenarios};
}
if(require.main===module) {
  const args=process.argv.slice(2),out=path.join(__dirname,'results.json');
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const data=calculate();
  if(args.length)fs.writeFileSync(out,encode(data));
  else assert.deepEqual(data,JSON.parse(fs.readFileSync(out)));
  for(const s of data.scenarios)for(const b of s.buildings)console.log(s.includeOptional,b.structure,b.layouts,
    b.meanExtraBooksRemoved,b.tiers.map(t=>t.after.converted));
}
module.exports={replay,calculate};
