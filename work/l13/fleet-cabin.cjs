'use strict';
// Walk the unrotated native hull from the actual offline planner landings. No game or save is opened.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {archive,readNbt}=require('./audit-lib.cjs');
const {survey}=require('./fleet-audit.cjs');
const file=path.join(__dirname,'structure-review/fleet-cabin.json');
const report=path.join(__dirname,'bridge/build/reports/ship-boarding-audit.json');
function starts(cases){
  const result={};
  assert.equal(cases.length,12);
  for(const {structure,rotation,landing} of cases){
    let {x,y,z}=landing;
    assert.ok(Number.isInteger(rotation)&&rotation>=0&&rotation<=3);
    for(let i=0;i<rotation;i++)[x,z]=[z,-x];
    const list=result[structure]??=[];
    assert.equal(list[rotation],undefined);
    list[rotation]=[x,y,z];
  }
  return result;
}
function hull(w,name,map){
  const grid=new Map();
  for(let part=0;part<=1;part++){
    const t=readNbt(w.read('data/dungeons_arise/structures/'+name+'/'+name+'_part_'+part+'.nbt'));
    for(const {state,pos:[x,y,z],nbt} of t.blocks){
      const {Name,Properties:p={}}=t.palette[state],id=Name.slice(10);
      if(id==='structure_void'||id==='jigsaw')continue;
      const air=['air','cave_air','void_air'].includes(id);
      const support=!nbt&&p.waterlogged!=='true'&&(/^([a-z_]+_(planks|log|wood|hyphae|stem|concrete|terracotta|wool)|coal_block|quartz_block|stone|cobblestone|stone_bricks|iron_block|terracotta|bone_block)$/.test(id)
          ||id.endsWith('_slab')&&['top','double'].includes(p.type));
      const openable=/(?:_door|_trapdoor|_fence_gate|_button|_pressure_plate|_wall_sign|_torch)$/.test(id)||id==='tripwire_hook';
      const floor=/(?:_slab|_stairs)$/.test(id)||['bookshelf','crafting_table','barrel','dispenser','melon'].includes(id);
      grid.set([x+32*part,y,z].join(),{air,support,openable,floor,ladder:id==='ladder'});
    }
  }
  for(const [x,y,z,socket] of map.joints)
    if(Object.values(map.children).some(c=>c.socket===socket&&c.cage))grid.set([x,y,z].join(),{});
  return grid;
}
function walk(grid,landing,boxes,explore=false){
  const at=(x,y,z)=>grid.get([x,y,z].join())??{air:y>0};
  const free=(x,y,z)=>{const b=at(x,y,z);return b.air||explore&&(b.openable||b.ladder);};
  const stand=(x,y,z)=>{
    if(x<0||x>=63||z<0||z>=31||y<1||y>=47||!free(x,y,z)||!free(x,y+1,z))return false;
    const b=at(x,y-1,z);
    return b.support||explore&&(b.floor||b.ladder||at(x,y,z).ladder);
  };
  assert.ok(stand(...landing),'Invalid landing '+landing);
  const queue=[landing],seen=new Set([landing.join()]);
  for(const [x,y,z] of queue)for(const [dx,dz] of [[1,0],[-1,0],[0,1],[0,-1],[0,0]])for(const dy of [0,1,-1]){
    if(dx===0&&dz===0&&!(explore&&at(x,Math.min(y,y+dy),z).ladder))continue;
    const p=[x+dx,y+dy,z+dz];
    if(seen.has(p.join())||!stand(...p))continue;
    if(dy>0&&!free(x,y+2,z)||dy<0&&!free(x+dx,y+1,z+dz))continue;
    seen.add(p.join());queue.push(p);
  }
  const near=boxes.filter(([a,b,c])=>queue.some(([x,y,z])=>Math.abs(x-a)+Math.abs(z-c)===1&&Math.abs(y-b)<=1));
  return {cells:queue.length,near:near.length,manual:boxes.filter(b=>!near.includes(b)).map(b=>b.slice(0,3).join())};
}
function evaluate(landings){
  const {maps}=survey();
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  const sites={};
  for(const [id,map] of Object.entries(maps)){
    const name=id.split(':')[1],grid=hull(w,name,map),points=landings[name];
    assert.equal(points.length,4);
    const routes={};
    for(const p of points){
      const {cells,near}=walk(grid,p,map.boxes);
      const interactive=walk(grid,p,map.boxes,true);
      assert.ok(interactive.near>=near);
      routes[p.join()]??={strictCells:cells,strictNear:near,interactive};
    }
    sites[name]={boxes:map.boxes.length,routes};
  }
  return {runtimeVerified:false,scope:'Adjacent positions only. Strict supports and air; interactive estimate allows ladders, opened gates, doors and hatches, and approximates stairs and slabs. No swimming, digging, block updates or opening simulation.',landings,sites};
}
if(require.main===module){
  const result=evaluate(starts(JSON.parse(fs.readFileSync(report)).cases));
  if(process.argv[2]==='--write')fs.writeFileSync(file,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(file)));
  for(const [name,site] of Object.entries(result.sites))
    console.log(name,site.boxes,Object.values(site.routes).map(r=>[r.strictNear,r.interactive.near]));
}
module.exports={walk,evaluate,starts,file};
