'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {createHash}=require('node:crypto');
const {archive,readNbt}=require('./audit-lib.cjs');
const output=path.join(__dirname,'bridge/src/main/resources/mining-v7.json');
const prefix='data/dungeons_arise/',root='dungeons_arise:chests/mining_system/mining_system_';
// Dry, off-track gate and loading spot. The latter has an intervening walkway to the track.
const pads={
  descent_0:[[14,16,17],[6,16,21]],
  straight_0:[[7,9,18],[20,9,22]],
  triple_0:[[17,9,18],[17,9,9]],
  turn_0:[[8,9,17],[13,9,21]]
};
function inspect(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  const pins={},parts={},raw=new Map(),used=new Set();
  for(const name of w.names.filter(n=>n.startsWith(prefix)&&!n.endsWith('/')).sort()){
    const key=name.slice(prefix.length);
    if(!['structures/mining_system/','worldgen/template_pool/underworld/mining_system/'].some(p=>key.startsWith(p))
      &&key!=='worldgen/structure/mining_system.json')continue;
    const bytes=w.read(name);
    pins['dungeons_arise:'+key]=createHash('sha256').update(bytes).digest('hex');
    if(!key.endsWith('.nbt')){
      if(key.includes('template_pool')){
        const pool=JSON.parse(bytes);
        assert.deepEqual(pool.elements.map(e=>e.weight),[3,2,1,1]);
        for(const {element:e} of pool.elements){
          assert.equal(e.element_type,'minecraft:single_pool_element');
          assert.equal(e.projection,'rigid');assert.equal(e.processors,'minecraft:empty');
          used.add(e.location);
        }
      }
      continue;
    }
    const id='dungeons_arise:'+key.slice(11,-4),t=readNbt(bytes),sites=[];
    const platform=pads[id.split('/').pop().slice('mining_system_'.length)];
    assert.deepEqual(t.size,platform?[31,32,31]:[1,2,1]);
    assert.equal(t.entities.length,0);
    const bubbles=new Set(t.blocks.filter(b=>t.palette[b.state].Name==='minecraft:bubble_column')
      .map(({pos:[x,y,z]})=>[x,y-1,z].join()));
    for(const b of t.blocks){
      const n=t.palette[b.state],k=n.Name.slice(10);
      if(k==='spawner'){
        assert.equal(b.nbt.SpawnData.entity.id,'minecraft:skeleton');
        assert.deepEqual(b.nbt.SpawnPotentials.map(p=>p.data.entity.id),['minecraft:skeleton']);
        sites.push([...b.pos,'cage']);
      }else if(['barrel','chest'].includes(k)){
        assert.equal(b.nbt.LootTable,root+(k==='barrel'?'barrels':'treasure'));
        sites.push([...b.pos,k]);
      }else if(k==='magma_block'){
        sites.push([...b.pos,bubbles.has(b.pos.join())?'bubble_base':'magma_block']);
      }else if(k.endsWith('rail')){
        assert.equal(n.Properties.waterlogged,'false');
        sites.push([...b.pos,k,n.Properties.shape]);
      }else if(['iron_ore','coal_ore','redstone_torch','redstone_wall_torch','note_block','lever'].includes(k)){
        sites.push([...b.pos,k]);
      }
    }
    parts[id]={size:t.size,platform,sites};raw.set(id,t);
  }
  assert.equal(used.size,8);assert.equal(raw.size,8);
  for(const id of used)assert.ok(raw.has(id));
  assert.equal(Object.keys(pins).length,11);
  return {data:JSON.parse(JSON.stringify({pins,parts})),raw};
}
if(require.main===module)fs.writeFileSync(output,JSON.stringify(inspect().data,null,2).replace(/\[\s+(-?\d+,\s+){2}"[a-z_]+"(?:,\s+"[a-z_]+")?\s+\]/g,s=>s.replace(/\s+/g,''))+'\n');
module.exports={inspect,output};
