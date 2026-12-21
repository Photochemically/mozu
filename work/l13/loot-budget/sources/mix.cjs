'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {runPolicy}=require('../exterior/run-policy.cjs');
const {resource,resolved}=require('../exterior/build.cjs');
const {sampler,random}=require('../large/draw.cjs');
const {analyze,choices}=require('../../external-loot-review/hooks.cjs');
const policy=require('../../bridge/src/main/resources/b4/city-rewards-v1.json');
const file=path.join(__dirname,'mixed.json'),trials=1024;
const layouts=[[0,1,2],Array.from({length:13},(_,i)=>i-2),Array.from({length:32},(_,i)=>Math.floor(i/2)-2)];
function mix(){
  const hook=analyze(),{variants}=resolved();assert.equal(variants.length,2);
  const ids=Object.keys(require(resource).unit36),index=new Map(ids.map((id,i)=>[id,i+1]));
  const lines=ids.map(id=>'+'+id);
  const cases=variants.flatMap((tables,scenario)=>{
    const model=sampler(tables,(_,id)=>id);
    return layouts.map(floors=>{
      const size=floors.length,weights=[];
      const sites=floors.map((floor,i)=>{
        const {rows,total}=choices(hook,floor,'');
        const expanded=rows.flatMap(row=>Array(row.factor).fill(row));
        assert.equal(expanded.length,total);
        const selected=expanded.filter(r=>policy.tables.includes(r.target.split('/').at(-1)));
        assert.equal(selected.length,3);weights.push(total);
        const pick=random('city-choice-1',size,i);
        return run=>{
          const row=expanded[Math.floor(pick()*total)];
          assert.equal(row.bonus,'expedition:city_bonus');
          const goods=model(row.wrapper)(random('city-draw-1',size,i,run)).map(o=>{
            const n=index.get(o.id);assert(n,o.id);
            if(selected.includes(row))assert([row.target,row.bonus].includes(o.meta));
            return (row.bonus===o.meta?-n:n)+' '+o.count;
          });
          return [row.wrapper,floor,...goods].join(' ');
        };
      });
      lines.push(trials+' '+size);
      for(let i=0;i<trials;i++)for(const site of sites)lines.push(site(i));
      return {scenario:scenario?'literature':'no_literature',size,floors,weights,expectedHits:+weights.reduce((v,n)=>v+3/n,0).toFixed(5)};
    });
  });
  const raw=runPolicy(path.join(__dirname,'MixedCity.java'),lines);
  assert.equal(raw.length,cases.length);
  const mean=n=>+(n/(36*trials)).toFixed(4);
  function account(r){
    const {oldCost,cost,final36,...counts}=r;
    final36.sort((a,b)=>a-b);assert.equal(final36.length,trials);
    return {before:mean(oldCost),after:mean(cost),p95:+(final36[Math.ceil(trials*.95)-1]/36).toFixed(4),...counts};
  }
  return {version:1,trials,draws:trials*layouts.flat().length*variants.length,rows:raw.map((line,i)=>{
    const {hits,buildings,forward,reverse,gap,unequal}=JSON.parse(line);
    return {...cases[i],hits,buildings,meanOrderGap:mean(gap),unequal,forward:account(forward),reverse:account(reverse)};
  })};
}
if(require.main===module){
  const data=mix();
  if(process.argv.includes('--write'))fs.writeFileSync(file,JSON.stringify(data,null,2)+'\n');
  else assert.deepEqual(data,require(file));
  for(const {size,hits,buildings,meanOrderGap,forward,reverse} of data.rows)
    console.log(size,hits,buildings,meanOrderGap,forward,reverse.after);
}
module.exports={mix,file};
