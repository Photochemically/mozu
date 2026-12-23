'use strict';
// Only metadata and new gangways are emitted. All original structures, loot and mobs come from WDA.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {createHash}=require('node:crypto'),{archive,readNbt}=require('./audit-lib.cjs');
const output=path.join(__dirname,'bridge/src/main/resources/sky-v9.json');
const plans={
  rider:{docks:[[29,18,44,-1,4,16]],cabins:[[34,15,24],[32,10,32]],size:[64,48,64]},
  conqueror:{docks:[[28,18,35,-1,3,14]],cabins:[[30,18,18],[30,27,32]],size:[64,48,64]},
  challenger:{docks:[[27,14,41,-1,3,14],[33,21,58,1,3,14]],cabins:[[33,6,80],[33,35,69]],size:[61,48,131]}
};
const dirs=[[1,0],[-1,0],[0,1],[0,-1]];
const plus=(a,b)=>a.map((v,i)=>v+b[i]),minus=(a,b)=>a.map((v,i)=>v-b[i]);
const delta={east:[1,0,0],west:[-1,0,0],north:[0,0,-1],south:[0,0,1],up:[0,1,0],down:[0,-1,0]};
const xyz=k=>k.split(',').map(Number);
const solid=s=>s&&/(_log|_wood|planks|terracotta|_wool|dark_prismarine|bone_block|end_stone_bricks|cut_sandstone|_concrete|shroomlight|_glass|smooth_stone|polished_andesite|clay|nether_bricks)$/.test(s);
function survey(w,name,plan){
  const slug='heavenly_'+name,ns='dungeons_arise:',prefix='data/dungeons_arise/';
  const pins={},parts=new Map(),variants={},pools={},used=new Set(),joints=new Map(),tables=new Set();
  let start;
  for(const file of w.names.filter(n=>n.startsWith(prefix)&&n.includes(slug)&&!n.endsWith('/')).sort()){
    const key=file.slice(prefix.length);
    if(!/^(structures|worldgen\/(template_pool|structure)|loot_tables)\//.test(key))continue;
    const bytes=w.read(file);
    pins[ns+key]=createHash('sha256').update(bytes).digest('hex');
    if(key.startsWith('worldgen/structure/')){
      const t=JSON.parse(bytes);
      assert.equal(t.type,'minecraft:jigsaw');assert.equal(t.start_height.absolute,200);
      assert.equal(t.size,7);assert.equal(t.max_distance_from_center,114);
      assert.equal(t.project_start_to_heightmap,undefined);assert.equal(t.use_expansion_hack,false);
      start=t.start_pool;
    }else if(key.startsWith('loot_tables/'))tables.add(ns+key.slice(12,-5));
    else if(key.startsWith('worldgen/template_pool/')){
      const id=ns+key.slice('worldgen/template_pool/'.length,-5);
      pools[id]=JSON.parse(bytes).elements.map(({weight,element:e})=>{
        const legacy=/^dungeons_arise:heavenly_challenger\/heavenly_challenger_(skeleton_theater_2|skeleton_theater_3_main|hoglin_rider_0)$/.test(e.location);
        assert.equal(e.element_type,legacy?'minecraft:legacy_single_pool_element':'minecraft:single_pool_element');
        assert.equal(e.processors,'minecraft:empty');assert.equal(e.projection,'rigid');
        assert.ok(weight>0);used.add(e.location);return e.location;
      });
    }else{
      const id=ns+key.slice(11,-4),t=readNbt(bytes);
      if(t.size[0]===1){
        const joint=t.blocks.find(b=>b.nbt?.pool),cage=t.blocks.find(b=>b.nbt?.SpawnData);
        assert.equal(t.palette[joint.state].Properties.orientation.split('_')[0],'down');
        const info={socket:joint.nbt.name,height:t.size[1]};
        if(cage){
          assert.deepEqual(t.size,[1,2,1]);assert.deepEqual(joint.pos,[0,1,0]);assert.deepEqual(cage.pos,[0,0,0]);
          const mob=cage.nbt.SpawnData.entity;
          assert.equal(cage.nbt.SpawnData.custom_spawn_rules,undefined);
          assert.equal(cage.nbt.SpawnPotentials.length,1);
          const signature=e=>[e.id,...(e.Passengers||[]).map(p=>p.id)];
          assert.deepEqual(signature(cage.nbt.SpawnPotentials[0].data.entity),signature(mob));
          assert.ok(signature(mob).length<=2&&!mob.Passengers?.[0]?.Passengers);
          if(mob.id==='minecraft:hoglin')assert.equal(mob.IsImmuneToZombification,1);
          info.mob=mob.id;info.rider=mob.Passengers?.[0]?.id||'';
        }else{
          assert.deepEqual(t.size,[1,3,1]);assert.deepEqual(joint.pos,[0,0,0]);
          assert.equal(t.entities.length,1);assert.equal(t.entities[0].nbt.id,'minecraft:wither_skeleton');
          assert.deepEqual(t.entities[0].pos,[0.5,1,0.5]);
          info.mob='actor';info.rider='';
        }
        variants[id]=info;continue;
      }
      parts.set(id,t);
      assert.equal(t.entities.length,0);
      for(const b of t.blocks)if(b.nbt?.pool&&!b.nbt.pool.endsWith('_spawners')){
        const [face,top]=t.palette[b.state].Properties.orientation.split('_');
        if(face==='up'||face==='down')assert.equal(b.nbt.joint,'aligned');
        assert(!joints.has(b.nbt.name));joints.set(b.nbt.name,{id,b,top,axis:delta[face]});
      }
    }
  }
  assert.deepEqual(used,new Set([...parts.keys(),...Object.keys(variants)]));
  const roots=pools[start],origins={},grid=new Map();
  // Every start must reach the same rigid hull in time to place even the last interior socket.
  for(const first of roots){
    const found=new Map([[first,{pos:[0,0,0],depth:0}]]);
    for(const [id,{pos,depth}] of found)for(const j of joints.values())if(j.id===id){
      const other=joints.get(j.b.nbt.target);
      assert.equal(other.b.nbt.target,j.b.nbt.name);assert.equal(other.top,j.top);
      assert(pools[j.b.nbt.pool].includes(other.id));assert.deepEqual(plus(j.axis,other.axis),[0,0,0]);
      const child=minus(plus(plus(pos,j.b.pos),j.axis),other.b.pos);
      if(found.has(other.id))assert.deepEqual(found.get(other.id).pos,child);
      else found.set(other.id,{pos:child,depth:depth+1});
    }
    assert.equal(found.size,parts.size);
    const base=[0,1,2].map(i=>Math.min(...[...found.values()].map(v=>v.pos[i])));
    for(const [id,{pos,depth}] of found){
      assert(depth<7);const frame=[...minus(pos,base),...parts.get(id).size];
      if(origins[id])assert.deepEqual(frame,origins[id]);else origins[id]=frame;
    }
  }
  const sockets=[],boxes=[],stock={},claimed=new Set();
  const charged=new Set(['gold_block','coal_block','redstone_block','redstone_wire','sticky_piston','repeater',
    'player_head','magma_block','bookshelf','bone_block','ladder']);
  for(const [id,t] of parts){
    const base=origins[id].slice(0,3);
    for(const b of t.blocks){
      const pos=plus(base,b.pos),key=pos.join(),v=t.palette[b.state],s=v.Name.slice(10);
      assert(pos.every((x,i)=>x>=0&&x<plan.size[i]));assert(!claimed.has(key));claimed.add(key);
      if(s==='air')continue;
      grid.set(key,{s,pr:v.Properties||{}});
      assert(!b.nbt?.Items?.length);
      if(s==='jigsaw'&&b.nbt.pool.endsWith('_spawners')){
        assert(v.Properties.orientation.startsWith('up_'));
        const options=pools[b.nbt.pool].map(n=>variants[n]).filter(e=>e.socket===b.nbt.target);
        assert(options.length);const actor=options[0].mob==='actor';
        assert(options.every(e=>(e.mob==='actor')===actor));
        sockets.push([...pos,b.nbt.target,actor]);
      }
      if(b.nbt?.LootTable){
        assert(tables.has(b.nbt.LootTable));assert(['chest','barrel'].includes(s));
        boxes.push([...pos,b.nbt.LootTable,s,v.Properties.type||'']);
      }
      if(charged.has(s))(stock[s]??=[]).push(pos);
    }
  }
  assert.deepEqual(new Set(boxes.map(row=>row[3])),tables);
  const protect=[];
  for(const [x,y,z,,actor] of sockets){
    for(let h=1;h<=(actor?3:1);h++){
      const p=[x,y+h,z],occupied=grid.get(p.join());
      if(occupied){assert(!actor&&occupied.s==='chest');protect.push(p);}
      else grid.set(p.join(),{s:actor?'actor':'socket'});
    }
  }
  const cells=[],doors=[],set=new Set();
  function put(p,role){
    assert(!set.has(p.join()),'overlapping route '+p);set.add(p.join());
    assert(p.every((x,i)=>x>=0&&x<plan.size[i]));
    const was=grid.get(p.join());
    if(role==='support')assert(solid(was?.s),'unstable '+p);
    else assert(!was,'obstructed '+role+' '+p+' '+was?.s);
    cells.push([...p,role]);
    if(!['air','support'].includes(role))grid.set(p.join(),{s:role.startsWith('ladder')?'ladder':'built'});
  }
  for(const [x,y,z,d,rise,length] of plan.docks){
    const walk=new Map(),rail=new Map();
    function tile(u,v,h,step){
      const key=[u,v].join();walk.set(key,{u,v,h,step});
      for(const [a,b] of dirs){
        const at=[u+a,v+b].join(),span=rail.get(at)||[h,h+1];
        rail.set(at,[Math.min(h,span[0]),Math.max(h+(step?2:1),span[1])]);
      }
    }
    for(let u=1;u<length-2;u++)tile(u,0,Math.min(rise,u-1),u<=rise);
    for(let u=length-2;u<=length+2;u++)for(let v=-2;v<=2;v++)tile(u,v,rise,false);
    for(const [key,{u,v,h,step}] of walk){
      rail.delete(key);
      if(!step)put([x+d*u,y+h-1,z+v],'floor');
      put([x+d*u,y+h,z+v],step?(d===1?'up_east':'up_west'):'air');
      for(let i=1;i<=2;i++)put([x+d*u,y+h+i,z+v],'air');
    }
    rail.delete('0,0');
    for(const [key,[lo,hi]] of rail){
      const [u,v]=xyz(key);
      for(let h=lo;h<=hi;h++)put([x+d*u,y+h,z+v],h===lo&&u%6===0?'light':'wall');
    }
    for(let u=-1;u<=0;u++)for(let v=-1;v<=1;v++)for(let h=-1;h<=2;h++)
      put([x+u*d,y+h,z+v],h===-1?'support':'air');
    doors.push([x+length*d,y+rise,z]);
  }
  if(name==='challenger'){
    for(const d of [-1,1]){
      const x=30+8*d;
      put([x,23,71],'floor');
      for(let y=24;y<=36;y++){
        put([x+d,y,71],y%6?'back':'light');
        for(const z of [70,72])put([x,y,z],'wall');
        if(y>=26&&y<34)put([x-d,y,71],'wall');
      }
      for(let y=24;y<=36;y++)put([x,y,71],d===1?'ladder_west':'ladder_east');
    }
  }
  for(const [x,y,z] of plan.cabins){
    doors.push([x,y,z]);
    for(let i=-1;i<=1;i++)for(let j=-1;j<=1;j++)for(let h=-1;h<=2;h++)
      put([x+i,y+h,z+j],h===-1?'support':'air');
  }
  const data={pins,start,roots,origins,variants,sockets,boxes,protect,stock,doors,cells,size:plan.size,docks:plan.docks};
  return {data,grid};
}
function inspect(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  return Object.fromEntries(Object.entries(plans).map(([name,plan])=>[name,survey(w,name,plan)]));
}
if(require.main===module){
  const result=inspect(),out={};
  for(const [name,{data:a}] of Object.entries(result)){
    console.log(name,a.roots.length,a.sockets.length,a.protect.length,a.cells.length,Object.keys(a.pins).length);
    out[name]=a;
  }
  fs.writeFileSync(output,JSON.stringify(out,null,2).replace(/\[\s+(\d+,\s+){2}[^\[\]]+?\]/g,s=>s.replace(/\s+/g,''))+'\n');
}
module.exports={inspect,output,dirs,solid};
