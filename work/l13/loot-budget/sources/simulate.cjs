'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {runPolicy}=require('../exterior/run-policy.cjs');
const {resource,resolved}=require('../exterior/build.cjs');
const {sampler,random}=require('../large/draw.cjs');
const config=require('../../bridge/src/main/resources/b4/city-rewards-v1.json');
const file=path.join(__dirname,'simulation.json'),trials=2048;
function calculate(){
  const {tables}=resolved(),ids=Object.keys(require(resource).unit36);
  const lines=ids.map(id=>'+'+id);
  for(const name of config.tables){
    const root='expedition:city_wrappers/minecraft/chests/'+name,child='minecraft:chests/'+name;
    const wrapper=tables.get(root).pools;
    assert.deepEqual(wrapper.map(pool=>pool.entries.map(e=>e.name)),[[child],['expedition:city_bonus']]);
    const draw=sampler(tables,(_,id)=>id)(root),rng=random('sources-v1',root,0);
    lines.push(root+' '+trials);
    for(let i=0;i<trials;i++)lines.push(draw(rng).map(row=>{
      assert([child,'expedition:city_bonus'].includes(row.meta),row.meta);
      const idx=ids.indexOf(row.id)+1;assert(idx);
      return (row.meta===child?idx:-idx)+' '+row.count;
    }).join(' '));
  }
  const rows=runPolicy(path.join(__dirname,'CityProjection.java'),lines).map(line=>{
    const {root,family,size,room,out}=JSON.parse(line),m=k=>+(out[k]/(36*trials)).toFixed(4);
    return {root,family,size,opening36:room,raw:m('raw'),before:m('old'),after:m('proposed'),
      ...Object.fromEntries(Object.entries(out).filter(([k])=>!['raw','old','proposed'].includes(k)))};
  });
  return {version:1,trials,uniqueDraws:config.tables.length*trials,decisions:rows.length*trials,rows};
}
if(require.main===module){
  const s=calculate();
  if(process.argv[2]==='--write')fs.writeFileSync(file,JSON.stringify(s,null,2)+'\n');
  else assert.deepEqual(s,require(file));
  for(const r of s.rows)console.log(r.root.split('/').at(-1),r.family,r.size,r.before,r.after,r.empty,
      r.extras-r.oldExtras,r.extras-r.retained,r.oldHits,r.newHits,r.oldDust,r.newDust);
}
module.exports={calculate,file};
