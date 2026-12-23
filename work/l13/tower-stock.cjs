'use strict';
// Read only original NBT. Only slot digests and aggregate valuations are distributed.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {archive,readNbt}=require('./audit-lib.cjs');
const catalog=require('./bridge/src/main/resources/b4/settlement-v1.json');
const output=path.join(__dirname,'bridge/src/main/resources/b4/tower-barrels-v1.tsv');
const locks={
  lookout_tower:'69bd5f46eaa56de8fcad01102a19c9907f355ff2926fe467684f07d855c1da43',
  dark_tower:'720c53dd543a9ba50b278afd0b830a50a1eae4a0cf9a94938b71a6f4be56fcc2'
};
const sha=data=>createHash('sha256').update(data).digest('hex');
const supplements=new Map([
  ['minecraft:pumpkin_seeds',3],['minecraft:wheat_seeds',3],['minecraft:melon_seeds',3],
  ['minecraft:apple',18],['minecraft:potato',18],['minecraft:carrot',18],
  ['born_in_chaos_v1:pieceofdarkmetal',144],['born_in_chaos_v1:shattered_skull',144]
]);
function signature(items){
  const sorted=items.slice().sort((a,b)=>a.Slot-b.Slot);
  assert.equal(sorted.length,new Set(sorted.map(x=>x.Slot)).size);
  let qty=0,units=0;
  for(const i of sorted){
    assert.ok(Number.isInteger(i.Slot)&&i.Slot>=0&&i.Slot<27&&i.Count>0&&i.Count<=64&&!i.tag&&!i.ForgeCaps);
    const cost=catalog.items[i.id]?.cost??supplements.get(i.id);
    assert.ok(cost>0,i.id);
    qty+=i.Count;
    units+=i.Count*cost;
  }
  return [items.length,qty,units,sha(sorted.map(x=>x.Slot+':'+x.id+'*'+x.Count).join(','))];
}
function compile(){
  const dir=process.env.MOZU_MODS;
  const files=fs.readdirSync(dir).filter(f=>f.startsWith('born_in_chaos_')&&f.endsWith('.jar'));
  assert.equal(files.length,1);
  const mod=archive(path.join(dir,files[0]));
  const lines=[],summary={};
  for(const [name,hash] of Object.entries(locks)){
    const raw=mod.read('data/born_in_chaos_v1/structures/'+name+'.nbt');
    assert.equal(sha(raw),hash);
    const total=summary[name]={barrels:0,slots:0,items:0,estimate36:0};
    for(const {pos,nbt} of readNbt(raw).blocks){
      if(nbt?.id!=='minecraft:barrel'||!nbt.Items?.length)continue;
      assert.ok(!nbt.LootTable);
      const row=signature(nbt.Items);
      lines.push([name,...pos,...row].join('\t'));
      total.barrels++;total.slots+=row[0];total.items+=row[1];total.estimate36+=row[2];
    }
  }
  return {text:lines.sort().join('\n')+'\n',summary};
}
module.exports={compile,signature,output};
if(require.main===module){
  const data=compile();
  if(process.argv[2]==='--write')fs.writeFileSync(output,data.text);
  console.log(data.summary);
}
