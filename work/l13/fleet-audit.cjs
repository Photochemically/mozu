'use strict';
// Ship-side evidence only. Do not distribute raw templates, spawn payloads or inventories.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {createHash}=require('node:crypto');
const {archive,readNbt}=require('./audit-lib.cjs');
const output=path.join(__dirname,'bridge/src/main/resources/fleet-v4.json');
const ships=['illager_corsair','illager_galley','undead_pirate_ship'];
function survey(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  const pins={},maps={};
  function read(key){
    const data=w.read('data/dungeons_arise/'+key);
    pins['dungeons_arise:'+key]=createHash('sha256').update(data).digest('hex');
    return key.endsWith('.nbt')?readNbt(data):JSON.parse(data);
  }
  for(const name of ships){
    const root='dungeons_arise:'+name;
    const def=read('worldgen/structure/'+name+'.json');
    assert.equal(def.type,'minecraft:jigsaw');
    assert.equal(def.start_height.absolute,0);
    assert.equal(def.project_start_to_heightmap,'WORLD_SURFACE_WG');
    const prefix='dungeons_arise:aquatic/'+name+'/'+name+'_';
    assert.equal(def.start_pool,prefix+'main');
    const pool=kind=>read('worldgen/template_pool/'+(prefix+kind).split(':')[1]+'.json').elements.map(({element:e,weight})=>{
      assert.equal(weight,1);assert.equal(e.projection,'rigid');assert.equal(e.processors,'minecraft:empty');
      assert.equal(e.element_type,'minecraft:single_pool_element');
      assert.ok(e.location.startsWith(root+'/'+name+'_'));
      return {id:e.location,t:read('structures/'+e.location.split(':')[1]+'.nbt')};
    });
    const children={},joints=[],boxes=[],salvage=[];
    for(const {id,t} of pool('spawners')){
      const link=t.blocks.filter(o=>o.nbt?.pool);assert.equal(link.length,1);
      const b=link[0],socket=b.nbt.name,sp=t.blocks.find(o=>o.nbt?.SpawnData);
      assert.equal(t.palette[b.state].Properties.orientation,'down_north');
      assert.deepEqual(b.pos,[0,sp?1:0,0]);assert.deepEqual(t.size,[1,sp?2:3,1]);
      assert.equal(t.entities.length,sp?0:1);
      if(sp){
        assert.deepEqual(sp.pos,[0,0,0]);assert.ok(!sp.nbt.SpawnData.custom_spawn_rules);
        assert.equal(sp.nbt.SpawnPotentials.length,1);
        assert.equal(sp.nbt.SpawnPotentials[0].data.entity.id,sp.nbt.SpawnData.entity.id);
      }else {
        assert.deepEqual(t.entities[0].blockPos,[0,1,0]);
        assert.deepEqual(t.entities[0].pos,[0.5,1,0.5]);
        assert.equal(b.nbt.final_state,'minecraft:structure_void');
      }
      const body=sp?sp.nbt.SpawnData.entity:t.entities[0].nbt;
      children[id]={socket,cage:!!sp,type:body.id,passengers:(body.Passengers||[]).map(e=>e.id)};
    }
    const parts=pool('main');assert.equal(parts.length,2);
    for(const i of [0,1]){
      const {t}=parts.find(o=>o.id===root+'/'+name+'_part_'+i);
      assert.deepEqual(t.size,[32-i,48,31]);assert.equal(t.entities.length,0);
      let joint=0;
      for(const {pos:[x,y,z],nbt:n,state} of t.blocks){
        const id=t.palette[state].Name;
        if(['minecraft:coal_block','minecraft:hay_block','minecraft:dispenser','minecraft:bookshelf','minecraft:player_head'].includes(id))
          salvage.push([32*i+x,y,z,id]);
        if(!n)continue;
        assert.ok(!n.Items?.length);
        if(n.LootTable){
          const block=t.palette[state].Name;
          assert.ok(['minecraft:barrel','minecraft:chest'].includes(block));
          read('loot_tables/'+n.LootTable.split(':')[1]+'.json');
          boxes.push([32*i+x,y,z,block,n.LootTable]);
        }
        if(!n.pool)continue;
        const facing=t.palette[state].Properties.orientation;
        assert.equal(n.final_state,'minecraft:structure_void');
        if(n.pool===prefix+'main'){
          assert.equal(n.target,root+'_side_'+(1-i));assert.equal(n.name,root+'_side_'+i);
          assert.deepEqual([x,y,z,facing],[i?0:31,0,0,i?'west_up':'east_up']);joint++;continue;
        }
        assert.equal(n.pool,prefix+'spawners');assert.match(facing,/^up_/);
        const options=Object.values(children).filter(c=>c.socket===n.target);assert.ok(options.length);
        assert.ok(options.every(c=>c.cage===options[0].cage));
        if(['dungeons_arise:captain','dungeons_arise:evoker'].includes(n.target)){
          const column=new Map(t.blocks.filter(b=>b.pos[0]===x&&b.pos[2]===z).map(b=>[b.pos[1],t.palette[b.state]]));
          const captain=n.target.endsWith(':captain');
          assert.equal(column.get(y-1).Name,captain?'minecraft:chest':'minecraft:jungle_planks');
          assert.equal(column.has(y+1),false);
          assert.equal(column.has(y+2),false);
          assert.equal(column.get(y+3).Properties.type,'top');
        }
        joints.push([32*i+x,y+(options[0].cage?0:1),z,n.target]);
      }
      assert.equal(joint,1);
    }
    maps[root]={children,joints,boxes,salvage};
  }
  return {pins,maps};
}
const format=data=>JSON.stringify(data,null,2).replace(/\[\s+(\d+),\s+(\d+),\s+(\d+),\s+("[^"]+")(?:,\s+("[^"]+"))?\s+\]/g,
    (_,x,y,z,s,t)=>'['+[x,y,z,s,t].filter(Boolean).join(', ')+']')+'\n';
if(require.main===module){
  const result=survey();
  if(process.argv[2]==='--write')fs.writeFileSync(output,format(result));else assert.deepEqual(result,JSON.parse(fs.readFileSync(output)));
  console.log(Object.keys(result.pins).length,Object.values(result.maps).map(m=>[m.joints.length,m.boxes.length]));
}
module.exports={survey,output};
