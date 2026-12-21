'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {random,sampler}=require('../large/draw.cjs');
const {resolved,resource}=require('../exterior/build.cjs');
const {engineer,room}=require('./check.cjs');
const {runPolicy}=require('../exterior/run-policy.cjs');
const config=require('./audit.json').engineering,file=path.join(__dirname,'projection.json');
const trials=2048;
function crate(rng){
  const items=[];
  for(let i=0;i<config.rolls;i++){
    let n=rng()*config.total;
    const row=config.items.find(r=>(n-=r.weight)<0);assert(row);
    items.push({id:row.id,count:row.min+Math.floor(rng()*(row.max-row.min+1))});
  }
  return items;
}
function project(){
  const v='minecraft:chests/village/village_',ie=engineer.root;
  const sets=[[room],[room,room],[ie],[ie,ie],[v+'plains_house',ie,ie,v+'toolsmith',v+'fisher',v+'armorer',v+'plains_house']];
  const ids=Object.keys({...require(resource).unit36,...engineer.unit36});
  const model=sampler(resolved().tables),lines=ids.map(id=>'+'+id);
  for(const group of sets){
    lines.push([trials,...group].join(' '));
    const draws=group.map((root,i)=>{
      const rng=random('compat-1',root,i),draw=root===ie?crate:model(root);
      return ()=>draw(rng).map(({id,count})=>{
        const k=ids.indexOf(id);assert(k>=0,id);return k+' '+count;
      }).join(' ');
    });
    for(let i=0;i<trials;i++)for(const draw of draws)lines.push(draw());
  }
  const result=runPolicy(path.join(__dirname,'CompatibilityProjection.java'),lines);
  assert.equal(result.length,sets.length);
  const mean=v=>+(v/(36*trials)).toFixed(4);
  const rows=result.map((line,i)=>{
    const {limit36,totals:{raw,base,plus,late,outside,skipped,empty,blueprints,retained,peak,supplies},reverse}=JSON.parse(line);
    assert.equal(reverse.raw,raw);
    assert.equal(reverse.late+reverse.outside,late+outside);
    assert.equal(reverse.blueprints,blueprints);
    assert.deepEqual(Object.keys(reverse.supplies),Object.keys(supplies));
    const engineering=Object.entries(supplies).map(([id,[offered,kept,stressed]])=>{
      const [n,reverseKept,reverseStressed]=reverse.supplies[id];
      assert.equal(n,offered);
      return {id,offered,kept,stressed,reverseKept,reverseStressed};
    });
    assert.equal(late+outside,trials*sets[i].length*3*require(resource).unit36['minecraft:iron_ingot']);
    return {roots:sets[i],limit36,raw:mean(raw),base:mean(base),peak36:peak,skipped,empty,blueprints,retained,
      stress:{base:mean(plus),charged:mean(late),outside:mean(outside)},
      reverse:{base:mean(reverse.base),empty:reverse.empty,peak36:reverse.peak,skipped:reverse.skipped,
        stress:{base:mean(reverse.plus),charged:mean(reverse.late),outside:mean(reverse.outside)}},engineering};
  });
  return {schema:1,trials,draws:sets.flat().length*trials,rows};
}
if(require.main===module){
  const data=project();
  if(process.argv.includes('--write'))fs.writeFileSync(file,JSON.stringify(data,null,2)+'\n');
  else assert.deepEqual(data,require(file));
  for(const {roots,raw,base,empty,blueprints,retained,stress} of data.rows)
    console.log(roots.length,raw,base,empty,blueprints,retained,stress);
}
module.exports={project,file};
