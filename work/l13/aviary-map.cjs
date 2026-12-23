'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {createHash}=require('node:crypto');
const {archive,readNbt}=require('./audit-lib.cjs');
const output=path.join(__dirname,'bridge/src/main/resources/aviary-v8.json');
const prefix='data/dungeons_arise/',root='dungeons_arise:chests/aviary/aviary_';
const delta={east:[1,0,0],west:[-1,0,0],north:[0,0,-1],south:[0,0,1],up:[0,1,0],down:[0,-1,0]};
const plus=(a,b)=>a.map((n,i)=>n+b[i]);
const minus=(a,b)=>a.map((n,i)=>n-b[i]);
const id='dungeons_arise:aviary/aviary_';
function inspect(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  const pins={},parts=new Map(),used=new Set(),joints=new Map(),cages={},special=[],boxes=[],sockets=[],sources=[],paintings=[],shelves=[];
  for(const name of w.names.filter(n=>n.includes('aviary')&&!n.endsWith('/')).sort()){
    const key=name.slice(prefix.length),bytes=w.read(name);
    if(!name.startsWith(prefix)||!(/^(structures|worldgen|loot_tables)\//.test(key)))continue;
    pins['dungeons_arise:'+key]=createHash('sha256').update(bytes).digest('hex');
    if(key.includes('template_pool/')){
      const pool=JSON.parse(bytes);
      for(const e of pool.elements){
        assert.equal(e.weight,1);assert.equal(e.element.element_type,'minecraft:single_pool_element');
        assert.equal(e.element.projection,'rigid');assert.equal(e.element.processors,'minecraft:empty');
        used.add(e.element.location);
      }
      if(key.endsWith('_start.json'))assert.deepEqual(pool.elements.map(e=>e.element.location),[id+'part_13']);
    }
    if(!name.endsWith('.nbt'))continue;
    const part='dungeons_arise:'+key.slice(11,-4),t=readNbt(bytes);
    if(t.size[0]===1){
      assert.deepEqual(t.size,[1,2,1]);
      const cage=t.blocks.find(b=>b.nbt?.SpawnData),socket=t.blocks.find(b=>b.nbt?.name);
      assert.deepEqual(cage.pos,[0,0,0]);assert.deepEqual(socket.pos,[0,1,0]);
      assert.equal(t.palette[socket.state].Properties.orientation,'down_north');
      const entity=cage.nbt.SpawnData.entity;
      assert.equal(socket.nbt.name,'dungeons_arise:aviary_'+entity.id.slice(10));
      assert.equal(cage.nbt.SpawnPotentials.length,1);
      assert.equal(cage.nbt.SpawnPotentials[0].data.entity.id,entity.id);
      cages[part]=entity.id;
    }else{
      assert.deepEqual(t.size,[48,32,48]);parts.set(part,t);
      for(const b of t.blocks)if(b.nbt?.pool?.endsWith('aviary_main')){
        assert(!joints.has(b.nbt.name));
        joints.set(b.nbt.name,{part,b,axis:delta[t.palette[b.state].Properties.orientation.split('_')[0]]});
      }
    }
  }
  assert.deepEqual(used,new Set([...parts.keys(),...Object.keys(cages)]));
  assert.equal(Object.keys(pins).length,39);
  // Traverse actual opposites instead of assuming file numbering follows the X axis.
  const origins=new Map([[id+'part_13',[48,32,48]]]);
  for(const [part,pos] of origins)for(const j of joints.values())if(j.part===part){
    const next=joints.get(j.b.nbt.target);
    assert.equal(next.b.nbt.target,j.b.nbt.name);
    assert.deepEqual(plus(next.axis,j.axis),[0,0,0]);
    const child=minus(plus(plus(pos,j.b.pos),j.axis),next.b.pos);
    if(origins.has(next.part))assert.deepEqual(child,origins.get(next.part));else origins.set(next.part,child);
  }
  assert.equal(origins.size,27);assert.equal(new Set([...origins.values()].map(String)).size,27);
  const grid=new Map(),entities={},raw=[];
  for(const [part,pos] of origins){
    const t=parts.get(part);
    assert(pos.every((v,i)=>[0,1,2].includes(v/t.size[i])));
    for(const e of t.entities){
      const k=e.nbt.id.slice(10);
      entities[k]=(entities[k]||0)+1;
      if(k==='painting')paintings.push([...plus(pos,e.blockPos),...plus(pos,e.pos)]);
      if(k==='end_crystal'){
        assert.equal(e.nbt.ShowBottom,0);
        sources.push(plus(pos,e.blockPos));
      }
      if(k==='armor_stand')assert(![...e.nbt.ArmorItems,...e.nbt.HandItems].some(i=>i.id));
    }
    for(const b of t.blocks){
      const k=t.palette[b.state].Name.slice(10),p=plus(pos,b.pos);
      if(k==='air')continue;
      if(k==='jigsaw'){
        if(b.nbt.pool.endsWith('aviary_spawners')){
          assert(t.palette[b.state].Properties.orientation.startsWith('up_'));
          sockets.push([...p,'minecraft:'+b.nbt.target.slice(22)]);
        }
        if(b.nbt.final_state==='minecraft:air')continue;
      }
      grid.set(String(p),k);
      if(k==='bookshelf')shelves.push(p);
      if(k==='chest'||k==='barrel'){
        assert(b.nbt.LootTable.startsWith(root));
        if(k==='chest')assert.equal(t.palette[b.state].Properties.type,'single');
        boxes.push([...p,b.nbt.LootTable]);
      }
      if(['dragon_head','brewing_stand','enchanting_table','dropper'].includes(k)){
        const row=[...p,k];
        if(k==='dropper'){
          const items=b.nbt.Items;
          assert(items.every(s=>s.id==='minecraft:lingering_potion'&&s.Count===1&&s.tag.Potion===items[0].tag.Potion));
          row.push(items.length,items[0].tag.Potion);
        }
        special.push(row);
      }
      if(b.nbt?.Items?.length)raw.push(k);
    }
  }
  assert.deepEqual(raw,['dropper','dropper']);
  assert.equal(sockets.length,36);assert.equal(boxes.length,37);
  assert.equal(shelves.length,1572);
  assert.deepEqual(entities,{painting:16,end_crystal:15,turtle:1,armor_stand:8});
  const crystals=[...new Map(sources.map(p=>[String(p),p])).values()];
  assert.equal(crystals.length,13);
  for(const [x,y,z] of crystals)assert.equal(grid.get([x,y-1,z].join()),'obsidian');
  const data={pins,origins:Object.fromEntries(origins),cages,boxes,sockets,special,crystals,paintings,
    shelves:Array.from({length:8},(_,i)=>shelves[Math.floor((i+0.5)*shelves.length/8)])};
  return {data,grid};
}
if(require.main===module)fs.writeFileSync(output,JSON.stringify(inspect().data,null,2).replace(/\[\s+(\d+,\s+){2}[^\[\]]+?\]/g,s=>s.replace(/\s+/g,''))+'\n');
module.exports={inspect,output};
