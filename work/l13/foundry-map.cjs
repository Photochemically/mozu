'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {createHash}=require('node:crypto');
const {archive,readNbt}=require('./audit-lib.cjs');
const output=path.join(__dirname,'bridge/src/main/resources/foundry-v6.json');
const prefix='data/dungeons_arise/';
function inspect(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  const pins={},parts={},raw=new Map(),pools=new Set(),used=new Set();
  for(const name of w.names.filter(n=>n.startsWith(prefix)).sort()){
    const key=name.slice(prefix.length);
    if(!(key.startsWith('structures/foundry/')&&key.endsWith('.nbt')
        ||key.startsWith('worldgen/template_pool/underworld/foundry/')&&key.endsWith('.json')
        ||key==='worldgen/structure/foundry.json'))continue;
    const bytes=w.read(name);
    pins['dungeons_arise:'+key]=createHash('sha256').update(bytes).digest('hex');
    if(!key.endsWith('.nbt')){
      if(key.includes('template_pool')){
        const pool=JSON.parse(bytes);
        // foundry_passages declares the corridor name internally. Registry keys follow the resource path.
        pools.add('dungeons_arise:'+key.slice('worldgen/template_pool/'.length,-5));
        for(const {element:e,weight} of pool.elements){
          assert.ok(Number.isSafeInteger(weight)&&weight>0);
          if(e.element_type==='minecraft:empty_pool_element')continue;
          assert.equal(e.element_type,'minecraft:single_pool_element');
          assert.equal(e.projection,'rigid');
          assert.equal(e.processors,'minecraft:empty');
          used.add(e.location);
        }
      }
      continue;
    }
    const id='dungeons_arise:'+key.slice(11,-4);
    const t=readNbt(bytes),sites=[];
    assert.equal(t.entities.length,0);
    for(const b of t.blocks){
      const n=t.palette[b.state].Name;
      if(n==='minecraft:spawner'){
        const mob=b.nbt.SpawnData.entity.id;
        assert.deepEqual(b.nbt.SpawnPotentials.map(p=>p.data.entity.id),[mob]);
        assert.deepEqual(Object.keys(b.nbt.SpawnData),['entity']);
        sites.push([...b.pos,'cage',mob]);
      }else if(n==='minecraft:chest'){
        assert.ok(b.nbt.LootTable.startsWith('dungeons_arise:chests/foundry/foundry_'));
        sites.push([...b.pos,'box',b.nbt.LootTable]);
      }else if(['ancient_debris','gold_block','gold_ore','dispenser','campfire'].includes(n.slice(10))){
        sites.push([...b.pos,'block',n]);
      }
    }
    parts[id]={size:t.size,sites};
    raw.set(id,t);
  }
  const alias='dungeons_arise:underworld/foundry/foundry_corridor_gears';
  const missing=new Set();
  for(const t of raw.values())for(const b of t.blocks){
    const pool=b.nbt?.pool;
    if(pool&&pool!=='minecraft:empty'&&!pools.has(pool))missing.add(pool);
  }
  assert.deepEqual([...missing],[alias]);
  assert.equal(used.size,45);
  for(const id of used)assert.ok(raw.has(id));
  assert.equal(Object.keys(pins).length,55);
  return {data:{pins,parts},raw};
}
if(require.main===module)fs.writeFileSync(output,JSON.stringify(inspect().data,null,2)+'\n');
module.exports={inspect,output};
