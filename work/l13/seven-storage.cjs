'use strict';
// Optional, read-only check of closed worlds. Only return counts, never item tags or identities.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {isDeepStrictEqual:equal}=require('node:util');
const {chunk}=require('./loot-valuation/building/capture.cjs');
const coordinate=s=>[s.X,s.Y,s.Z];
const inside=(bounds,xyz)=>xyz.length===3&&xyz.every((v,i)=>Number.isSafeInteger(v)&&v>=bounds[i]&&v<=bounds[i+3]);
const key=s=>[s.x,s.y,s.z].join();

function inventory(items){
  assert.ok(Array.isArray(items)&&items.length<=27,'invalid stored inventory');
  const slots=new Set();
  for(const stack of items){
    assert.ok(Number.isInteger(stack.Slot)&&stack.Slot>=0&&stack.Slot<27&&!slots.has(stack.Slot)
      &&typeof stack.id==='string'&&stack.id&&Number.isInteger(stack.Count)&&stack.Count>0,'invalid stored stack');
    slots.add(stack.Slot);
  }
}
function containers(bounds,sites,read){
  const groups=new Map(),seen=new Set();
  for(const s of sites){
    const xyz=coordinate(s),pos=xyz.join(),region=[s.X>>4,s.Z>>4].join();
    assert.ok(inside(bounds,xyz)&&!seen.has(pos),'duplicate or foreign registered site');
    seen.add(pos);
    if(!groups.has(region))groups.set(region,[]);
    groups.get(region).push(s);
  }
  const totals={chunks:groups.size,opened:0,deferred:0,withStone:0,unresolved:0};
  for(const group of groups.values()){
    const {X,Z}=group[0],blocks=new Map();
    for(const block of read(X>>4,Z>>4)){
      assert.ok(!blocks.has(key(block)),'duplicate stored block entity');
      blocks.set(key(block),block);
    }
    for(const s of group){
      const block=blocks.get(coordinate(s).join());
      // Removal or replacement is not evidence that the owner received the loot.
      if(!block||!['minecraft:chest','minecraft:trapped_chest','minecraft:barrel'].includes(block.id)){
        totals.unresolved++;continue;
      }
      if(s.Used){
        assert.ok(!Object.hasOwn(block,'LootTable')&&!Object.hasOwn(block,'LootTableSeed'),'settled table reappeared');
        inventory(block.Items);
        totals.opened++;
        if(block.Items.some(i=>i.id==='minecraft:stone'))totals.withStone++;
      }else{
        assert.ok(block.LootTable===s.Table&&(block.LootTableSeed??'0')===s.Seed&&!block.Items?.length,
          'unopened table, seed or contents changed');
        totals.deferred++;
      }
    }
  }
  return totals;
}

// Match MiningCart.id (Java nameUUIDFromBytes), plus Forge ownership and the immutable berth.
function cartId(id){
  const bytes=require('node:crypto').createHash('md5').update('expedition_bridge:mine/'+id).digest();
  bytes[6]=(bytes[6]&15)|48;bytes[8]=(bytes[8]&63)|128;
  return [0,4,8,12].map(i=>bytes.readInt32BE(i));
}
function berth(value){
  assert.ok(typeof value==='string'&&/^-?\d+$/.test(value),'missing cart berth');
  const n=BigInt(value);
  return [Number(BigInt.asIntN(26,n>>38n)),Number(BigInt.asIntN(12,n)),Number(BigInt.asIntN(26,n>>12n))];
}
function cart(bounds,id,words,samples,read){
  const [minX,,minZ,maxX,,maxZ]=bounds;
  const wanted=cartId(id);
  assert.ok(bounds.every(Number.isSafeInteger)&&maxX>=minX&&maxZ>=minZ&&maxX-minX<512&&maxZ-minZ<512,
    'unexpected cart search bounds');
  let result;
  for(let x=minX>>4;x<=maxX>>4;x++)for(let z=minZ>>4;z<=maxZ>>4;z++){
    for(const entity of read(x,z)){
      const tag=entity.ForgeData?.['expedition_bridge:mine_cart_v1'];
      if(!equal(entity.UUID,wanted)&&!equal(tag?.Portal,words))continue;
      assert.ok(!result&&entity.id==='minecraft:chest_minecart'&&equal(entity.UUID,wanted)&&equal(tag?.Portal,words)
        &&!Object.hasOwn(entity,'LootTable'),'duplicate or changed supply cart');
      const home=berth(tag.Berth),pos=entity.Pos.map(Math.floor);
      assert.ok(inside(bounds,home)&&inside(bounds,pos)&&pos[0]>>4===x&&pos[2]>>4===z,'cart outside reservation');
      inventory(entity.Items);
      const observed=samples.filter(s=>s?.state==='loaded');
      for(const s of observed){
        const actual=[s.x,s.y,s.z];
        assert.ok(inside(bounds,actual)&&s.atBerth===equal(home,actual)&&(!s.berth||equal(s.berth,home)),
          'cart berth disagrees');
      }
      const last=observed.at(-1);
      result={empty:entity.Items.length===0,atBerth:equal(home,pos),observedAtOrigin:observed.some(s=>s.atBerth&&s.originalContents),
        matchesLast:Boolean(last&&equal(pos,[last.x,last.y,last.z])&&last.empty===(entity.Items.length===0))};
    }
  }
  return result??null;
}
function storage(dir,p,account,id,reports){
  assert.equal(p.Destination.Dimension,'dimdoors:dungeon_pockets');
  const root=path.join(dir,'dimensions/dimdoors/dungeon_pockets');
  const bounds=p.Destination.Bounds;
  const result=containers(bounds,account.Sites,(x,z)=>chunk(path.join(root,'region'),x,z));
  if(p.Structure==='dungeons_arise:mining_system'){
    result.cart=cart(bounds,id,p.Id,reports.map(r=>r.buildingLoot?.mineCart),(x,z)=>{
      try{return chunk(path.join(root,'entities'),x,z,true);}
      catch(error){if(error.code==='ENOENT')return [];throw error;}
    });
  }
  return result;
}
module.exports={storage,containers,cart,cartId};
