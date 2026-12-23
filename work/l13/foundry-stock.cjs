'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {archive,readNbt}=require('./audit-lib.cjs');
const output=path.join(__dirname,'bridge/src/main/resources/b4/foundry-stock-v1.json');
function survey(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  const pieces={},boxes={},refs=new Set();
  for(const file of w.names.filter(x=>x.startsWith('data/dungeons_arise/structures/foundry/')&&x.endsWith('.nbt')).sort()){
    const t=readNbt(w.read(file)),counts=[0,0,0];
    for(const q of t.blocks){
      const id=t.palette[q.state].Name, i=['minecraft:ancient_debris','minecraft:gold_block','minecraft:gold_ore'].indexOf(id);
      if(i>=0)counts[i]++;
      if(q.nbt?.LootTable){
        const key=q.nbt.LootTable;
        assert.equal(id,'minecraft:chest');
        assert.ok(key.startsWith('dungeons_arise:chests/foundry/foundry_'));
        assert.ok(w.names.includes('data/dungeons_arise/loot_tables/'+key.split(':')[1]+'.json'));
        boxes[key]=(boxes[key]||0)+1;
      }
    }
    pieces['dungeons_arise:'+file.split('/structures/')[1].slice(0,-4)]=counts;
  }
  for(const file of w.names.filter(x=>x.includes('/template_pool/underworld/foundry/')&&x.endsWith('.json'))){
    for(const {element:e} of JSON.parse(w.read(file)).elements){
      if(e.element_type==='minecraft:empty_pool_element')continue;
      assert.equal(e.element_type,'minecraft:single_pool_element');
      assert.equal(e.processors,'minecraft:empty');
      assert.ok(Object.hasOwn(pieces,e.location),e.location);
      refs.add(e.location);
    }
  }
  return {pieces,boxes,unreferenced:Object.keys(pieces).filter(id=>!refs.has(id))};
}
function prices(){
  const rows=new Map();
  require('./structure-review/reserve-loot.cjs').generate((target,root,items)=>{
    if(target!=='dungeons_arise:foundry')return;
    for(const [id,cost] of items){
      assert.ok(cost>0&&cost<=720*36,id);
      rows.set(id,Math.ceil(cost));
    }
  });
  return Object.fromEntries([...rows].sort(([a],[b])=>a<b?-1:a>b?1:0));
}
module.exports={output,survey,prices};
if(require.main===module){
  const {pieces,...info}=survey();
  assert.deepEqual(pieces,JSON.parse(fs.readFileSync(output,'utf8')));
  console.log(JSON.stringify({templates:Object.keys(pieces).length,...info},null,2));
}
