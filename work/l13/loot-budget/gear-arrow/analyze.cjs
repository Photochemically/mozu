'use strict';
// Offline only. Keep the unresolved live stack, a crafted arrow and the replacement distinct.
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {runtime}=require('./runtime.cjs');
const {openJar}=require('../../loot-valuation/sources.cjs');
const {measure,building}=require('../budget.cjs');
const {encode}=require('../analyze.cjs');
const {pricing}=require('../large/pricing.cjs');
const {category}=require('../large/allocate.cjs');
const {gather}=require('../../loot-price-review/evidence.cjs');
const prior=require('../../loot-price-review/evidence.json');
const palace=require('../palace.json');
const asylum=require('../../loot-valuation/building/layouts.json').filter(l=>l.structure==='dungeons_arise:plague_asylum');
const sg='silentgear:arrow',normal='minecraft:arrow',flag='expanded:minecraft:arrows';
const round=n=>{assert(Number.isFinite(n));return +n.toFixed(8);};
const near=(a,b)=>assert(Math.abs(a-b)<1e-8,a+' differs from '+b);
const read=(jar,k)=>JSON.parse(jar.read('data/'+k+'.json'));

function sources() {
  const jar=openJar('silent-gear-'),wda=openJar('DungeonsArise-');
  assert.deepEqual(read(jar,'minecraft/tags/items/arrows'),{values:[sg]});
  const regular=read(jar,'silentgear/recipes/gear/arrow');
  const quick=read(jar,'silentgear/recipes/gear/arrow_quick');
  const head=read(jar,'silentgear/recipes/gear/arrow_head');
  assert.equal(head.type,'silentgear:compound_part');
  assert.equal(head.ingredients[1].part_type,'silentgear:main');
  assert.deepEqual(head.result,{item:'silentgear:arrow_heads'});
  for(const r of [regular,quick]) {
    assert.equal(r.type,'silentgear:gear_crafting');
    assert.deepEqual(r.result,{item:sg});
    assert.deepEqual(r.ingredients.slice(-2),['rod','fletching'].map(p=>
      ({type:'silentgear:part_type',part_type:'silentgear:'+p})));
  }
  assert.deepEqual(regular.ingredients[0],head.result);
  assert.equal(quick.ingredients[1].part_type,'silentgear:main');
  const gift=read(jar,'silentgear/loot_tables/random_gear/arrow');
  assert.deepEqual(gift.pools[0].entries.map(e=>[e.name,e.weight,e.functions]),
    [3,5,2].map((w,i)=>[sg,w,[{function:'silentgear:select_tier',tier:i+1}]]));
  assert.deepEqual(read(jar,'silentgear/recipes/salvaging/gear/arrow'),
    {type:'silentgear:salvaging/gear',ingredient:{item:sg}});
  const found=[];
  for(const name of wda.names.filter(n=>n.startsWith('data/dungeons_arise/loot_tables/') && n.endsWith('.json'))) {
    const json=wda.read(name).toString();
    assert(!json.includes('"silentgear:arrow"') && !json.includes('"silentgear:random_gear/arrow"'),name);
    if(!json.includes('"minecraft:arrows"'))continue;
    const t=JSON.parse(json);
    const entries=t.pools.flatMap(p=>p.entries.filter(e=>e.name==='minecraft:arrows').map(e=>({p,e})));
    assert.equal(entries.length,1,name);
    const [{p,e}]=entries;
    assert(e.expand===true && e.type==='minecraft:tag' && !e.conditions && !p.functions && !t.functions);
    assert.equal(e.functions.length,1);
    assert.equal(e.functions[0].function,'minecraft:set_count');
    const {min,max}=e.functions[0].count;
    assert(Number.isInteger(min) && min>0 && Number.isInteger(max) && max>min);
    found.push({table:name.replace('data/dungeons_arise/loot_tables/','dungeons_arise:').slice(0,-5),
      ignoredCount:[min,max],weight:e.weight??1});
  }
  assert.equal(found.length,7);
  return found.sort((a,b)=>a.table<b.table?-1:a.table>b.table?1:0);
}

// Only replace a proven expanded member. Never rewrite the common tag, another item with
// the same ID, a crafted stack, or the selective tier function. Keep both draw weights.
function preview(tables,roots) {
  const copy=new Map(tables);
  assert.equal(new Set(roots.map(r=>r.table)).size,roots.length,'Duplicate source');
  for(const {table,weight} of roots) {
    const t=structuredClone(tables.get(table));
    assert(t && !t.functions?.length && table.startsWith('dungeons_arise:chests/'),table);
    const matches=[];
    for(const p of t.pools)for(const e of p.entries)if(e.name===sg) {
      assert(!p.functions?.length && e.type==='minecraft:item' && (e.weight??1)===weight && !e.conditions?.length);
      assert.deepEqual(e.flags,[flag]);
      assert(Object.keys(e).every(k=>['name','type','weight','flags'].includes(k)),'New arrow metadata');
      matches.push(e);
    }
    assert.equal(matches.length,1,table);
    matches[0].name=normal;
    copy.set(table,t);
  }
  return copy;
}

function hit(rows,id) {
  let miss=1;
  for(const row of rows)miss*=(1-(row.items.get(id)?.atLeastOnce??0))**row.n;
  return 1-miss;
}
function compare(get,after,counts,unit) {
  const a=building(get,counts),b=building(after,counts);
  const arrowUnits=a.pending[sg];
  assert(arrowUnits>0);
  const otherPending={...a.pending};
  delete otherPending[sg];
  assert.deepEqual(b.pending,otherPending);
  near(a.managed,b.managed);
  near(b.points.other-a.points.other,unit*arrowUnits);
  for(let i=0;i<a.rows.length;i++) {
    const row=a.rows[i],next=b.rows[i];
    assert.deepEqual(row.hit,next.hit);
    assert(!next.items.has(sg));
    near(next.items.get(normal)?.expected??0,
      (row.items.get(normal)?.expected??0)+(row.items.get(sg)?.expected??0));
    for(const [id,v] of row.items)if(id!==sg && id!==normal)assert.deepEqual(next.items.get(id),v,id);
  }
  return {tagStacks:arrowUnits,tagHit:hit(a.rows,sg),normalHit:hit(a.rows,normal),
    normalHitAfter:hit(b.rows,normal),replacementPoints:arrowUnits*unit,knownBefore:a.managed+a.points.other,
    knownAfter:b.managed+b.points.other};
}
function range(rows) {
  return Object.fromEntries(Object.keys(rows[0]).map(k=>{
    const v=rows.map(r=>r[k]);
    return [k,[round(Math.min(...v)),round(Math.max(...v))]];
  }));
}

function calculate() {
  const proof=runtime(),roots=sources(),prices=pricing(),unit=prices.economic(normal);
  assert.equal(unit,0.5);
  assert.equal(prices.economic(sg),undefined);
  for(const id of [normal,sg])assert.equal(category(id,prices),'other');
  const {maps,paths}=gather();
  assert.deepEqual(paths,prior.arrows);
  const scenarios=maps.map((tables,i)=>{
    const {includeOptional,rows}=paths[i];
    assert.deepEqual(rows.map(r=>r.table),roots.map(r=>r.table));
    const get=measure(tables,prices.economic),after=measure(preview(tables,roots),prices.economic);
    const byTable=roots.map(({table},j)=>{
      const r=compare(get,after,{[table]:1},unit);
      near(r.tagStacks,rows[j].perMemberExpected);
      near(r.tagHit,rows[j].perMemberHit);
      const otherPending=Object.keys(after(table).pending).sort();
      return {table,otherPending,...Object.fromEntries(Object.entries(r).map(([k,v])=>[k,round(v)]))};
    });
    const buildings=[asylum,[palace]].map((layouts,j)=>{
      const stats=range(layouts.map(l=>{
        assert.deepEqual(building(after,l.tables).pending,{});
        return compare(get,after,l.tables,unit);
      }));
      assert.deepEqual(stats.tagStacks,prior.wholeBuildings[i].buildings[j].unpricedGearArrowUnits);
      return {structure:layouts[0].structure,layouts:layouts.length,...stats};
    });
    return {includeOptional,byTable,buildings};
  });
  return {schema:1,mode:'offline-proposal',proof,roots,raw:{id:sg,value:null},
    proposal:{id:normal,unitsPerHit:1,value:unit},scenarios};
}

if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const report=calculate(),out=path.join(__dirname,'results.json');
  if(args.length)fs.writeFileSync(out,encode(report));
  else assert.deepEqual(report,JSON.parse(fs.readFileSync(out)));
  for(const s of report.scenarios)for(const b of s.buildings)
    console.log(s.includeOptional,b.structure,b.tagHit,b.replacementPoints);
}
module.exports={calculate,sources,preview,compare};
