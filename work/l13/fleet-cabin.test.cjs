'use strict';
const assert=require('node:assert/strict'),test=require('node:test');
const {walk,starts,evaluate,file}=require('./fleet-cabin.cjs');
const {guide}=require('./fleet-check.cjs');
const snapshot=require(file);
test('recompute cabin access estimates from six shells, including spawner obstructions',()=>{
  assert.deepEqual(evaluate(snapshot.landings),snapshot);
  assert.equal(snapshot.runtimeVerified,false);
  for(const [id,s] of Object.entries(snapshot.sites))for(const r of Object.values(s.routes)){
    assert.equal(r.interactive.manual.length,{illager_corsair:0,illager_galley:4,undead_pirate_ship:6}[id]);
    assert.equal(r.interactive.near+r.interactive.manual.length,s.boxes);
  }
});
test('reorient the twelve landings and project only unambiguous manual checks into the relocated pocket',()=>{
  const cases=[];
  for(const [name,list] of Object.entries(snapshot.landings))for(const [r,[a,b,c]] of list.entries()){
    let [x,z]=[a,c];
    for(let i=0;i<r;i++)[x,z]=[-z,x];
    cases.push({structure:name,rotation:r,landing:{x,y:b,z}});
    const bounds={minX:-550,minY:43,minZ:200,maxX:-550+(r%2?30:62),maxY:90,maxZ:200+(r%2?62:30)};
    const point={x:-550+[a,30-c,62-a,c][r],y:43+b,z:200+[c,a,30-c,62-a][r]};
    const result=guide('dungeons_arise:'+name,bounds,point);
    assert.equal(result.rotation,r);
    assert.equal(result.manual.length+result.estimatedNear,snapshot.sites[name].boxes);
    if(name==='illager_galley'){
      const {x,y,z}=result.manual[0];
      assert.deepEqual([x,y,z],[-550+[20,16,42,14][r],46,200+[14,20,16,42][r]]);
    }
    assert.equal(guide('dungeons_arise:'+name,bounds,{...point,y:point.y+1}).status,'unmatched');
  }
  assert.deepEqual(starts(cases),snapshot.landings);
  assert.throws(()=>starts(cases.slice(1)));
  assert.throws(()=>starts(cases.slice(1).concat(cases[1])));
});
test('solid overhead blocks prevent one-block jumps and ladders require the interactive estimate',()=>{
  const grid=new Map([['0,0,0',{support:true}],['1,1,0',{support:true}],['0,3,0',{}]]);
  const entry=[0,1,0],boxes=[[2,2,0]];
  assert.equal(walk(grid,entry,boxes,true).near,0);
  grid.delete('0,3,0');
  assert.equal(walk(grid,entry,boxes).near,1);
  grid.set('0,1,0',{ladder:true});
  assert.throws(()=>walk(grid,entry,boxes));
  assert.equal(walk(grid,entry,boxes,true).near,1);
});
