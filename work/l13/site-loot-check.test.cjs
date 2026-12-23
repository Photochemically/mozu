'use strict'
const test=require('node:test')
const assert=require('node:assert/strict')
const {check}=require('./site-loot-check.cjs')
const {archive,readNbt}=require('./audit-lib.cjs')
const bic=archive(process.env.MOZU_BIC_JAR || 'C:/mods/born-in-chaos-1.7.5.jar')

test('商队预装物资的单价基数与锁定原件一致',()=>{
  const n=readNbt(bic.read('data/born_in_chaos_v1/structures/clown_caravan.nbt'))
  const full=n.blocks.map(b=>b.nbt).filter(b=>b?.Items?.length)
  assert.equal(full.filter(b=>b.id==='minecraft:barrel').length,17)
  assert.equal(full.filter(b=>b.id==='minecraft:brewing_stand').length,2)
  const all=full.flatMap(b=>b.Items)
  const special={},count=id=>all.filter(s=>s.id===id).reduce((v,s)=>v+s.Count,0)
  for(const s of all)if(s.id.startsWith('born_in_chaos_v1:'))special[s.id.split(':')[1]]=count(s.id)
  assert.deepEqual(special,{fused_bone:4,shattered_skull:1,intoxicating_decoction:1,stimulating_decoction:1})
  assert.equal(all.reduce((v,s)=>v+s.Count,0),155)
  assert.equal(all.filter(s=>s.tag?.Potion==='minecraft:awkward').length,4)
  assert.equal(n.entities.filter(e=>e.nbt.Item?.id==='minecraft:iron_axe').length,1)
  assert.equal(n.blocks.filter(b=>b.nbt?.LootTable==='minecraft:chests/shater').length,2)
})

test('火井的三处实体站位、持久化与暗箱引用对应原件',()=>{
  const n=readNbt(bic.read('data/born_in_chaos_v1/structures/firewell.nbt'))
  assert.deepEqual(n.entities.map(e=>e.pos.map(Math.floor)).sort(),[[4,2,5],[5,2,5],[7,3,5]])
  assert.ok(n.entities.every(e=>e.nbt.id==='born_in_chaos_v1:firelight_not_despawn' && e.nbt.PersistenceRequired===1))
  assert.equal(n.blocks.filter(b=>b.nbt?.LootTable==='minecraft:chests/firewell_d').length,1)
})

function snapshots(which='tower_main') {
  const tower=which.startsWith('tower_'),camp=which==='clown_caravan_plains'
  const target=(tower?'apotheosis:':'born_in_chaos_v1:')+which
  const cap36=camp?2970:1980, stock=camp?504:0, gem=tower?6:0
  const table=camp?'minecraft:chests/shater':tower?'apotheosis:chests/tome_tower':'minecraft:chests/firewell_d'
  return [0,1,2].map(i=>{
    const initial={initialStock36:stock,stockRemoved:camp?7:0,framePoints:gem,framesKept:tower?1:0,
      framesEmpty:tower?3:0,frameCosts:tower?[6,0,0,0]:[]}
    const used=i?Array.from({length:camp?2:1},(_,x)=>({x,y:2,z:6,goods36:72,gemPoints:0,table,finalized:true})):[]
    const goods36=stock+used.length*72
    return {reportSchema:2,runtimeAcceptancePassed:false,source:'current_server_memory',gameTime:10*i,
      scope:'test',ledgerLoadId:i===2?'next':'prev',portalCount:1,portals:[{id:'test',structure:target,
      phase:'READY',effectiveTier:2,selection:{target,id:'expedition_bridge:external_v'+(camp?1:2)+'/'+which,
      provider:tower?'APOTHEOSIS':'BIC'},destination:{dimension:'dimdoors:dungeon_pockets',bounds:[0,0,0,20,20,20]}}],
      buildingLoot:{mode:'tiers',status:'registered',target,tier:2,initial,goods36,gemDebits:gem,cap36,
        supply36:0,remaining36:cap36-goods36-gem*36,gemCap:Math.floor(cap36*15/3600),signedSites:camp?2:1,
        pendingSites:0,usedSites:used.length,used,truncated:false},
      apoTower:{portal:'test',coverage:'OBSERVED',frames:[1,2,3,4].map(slot=>({slot,
        status:slot===1?'GEM':'EMPTY',rarity:'apotheosis:uncommon'})),
        chest:{status:'TABLE_PENDING'},trapSites:Array(4).fill({block:'minecraft:stone_bricks'})}}
  })
}

test('五栋建筑核对签名分布、实开、预装扣费和冒用其他箱表',()=>{
  const ships=require('./bridge/src/main/resources/fleet-v4.json').maps
  const lookout='born_in_chaos_v1:observation_tower_plains'
  const dark='born_in_chaos_v1:dark_tower_plain'
  for(const t of [lookout,dark,...Object.keys(ships)]){
    const tables=ships[t]?ships[t].boxes.map(r=>r[4]):t===dark?
      [2,3,2,2].flatMap((n,i)=>Array(n).fill('minecraft:chests/'+(i?'chest_level_'+i:'basic_chest'))):
      [...Array(4).fill('minecraft:chests/basic_chest'),'minecraft:chests/chest_level_1']
    const mix={}
    for(const table of tables)mix[table]=(mix[table]||0)+1
    const data=snapshots('firewell')
    for(const [i,r] of data.entries()){
      const p=r.portals[0],b=r.buildingLoot
      p.structure=b.target=p.selection.target=t
      p.selection.id='expedition_bridge:external_v'+(t===dark?5:4)+'/'+t.split(':')[1]
      p.selection.provider=t===lookout||t===dark?'BIC':'WDA'
      b.signedTables={...mix}
      b.cap36=2970;b.gemCap=Math.floor(2970*15/3600)
      b.salvageIncluded36=t===dark?207:t===lookout?72:t.endsWith('corsair')?477:t.endsWith('galley')?0:531
      b.signedSites=tables.length;b.initial.initialStock36=(t===dark?900:t===lookout?528:0)+b.salvageIncluded36
      b.used=i?tables.map((table,n)=>({x:n%10,y:2,z:Math.floor(n/10),goods36:36,gemPoints:0,table,finalized:true})):[]
      b.usedSites=b.used.length
      b.goods36=b.initial.initialStock36+b.usedSites*36
      b.remaining36=b.cap36-b.goods36
    }
    assert.equal(check(data).sites,tables.length)
    assert.equal(check(data).status,'CONSISTENT')
    data[0].buildingLoot.signedTables[tables[0]]++
    assert.throws(()=>check(data),/组合不符/)
    data[0].buildingLoot.signedTables={...mix}
    data[1].buildingLoot.used[0].table=tables.find(k=>k!==tables[0])
    assert.throws(()=>check(data),/串表/)
  }
})

test('区分三种来源和重载缺证',()=>{
  for(const which of ['clown_caravan_plains','tower_main','firewell']){
    const data=snapshots(which)
    assert.equal(check(data).status,'CONSISTENT')
    data[2].ledgerLoadId='prev'
    assert.equal(check(data).status,'INCOMPLETE')
  }
})
test('逐框错位、机关未降级、重复结算与跨实例串账均拒绝',()=>{
  for(const change of [
    x=>x[0].apoTower.frames[3].status='GEM', x=>x[0].apoTower.trapSites[0].block='minecraft:tnt',
    x=>x[1].buildingLoot.gemDebits++,x=>x[2].buildingLoot.used[0].z++,
    x=>x[2].scope='other',x=>x[1].buildingLoot.remaining36=-1,x=>x[0].buildingLoot.initial.frameCosts[0]=16]){
    const data=snapshots()
    change(data)
    assert.throws(()=>check(data))
  }
  const camp=snapshots('clown_caravan_plains')
  camp[2].buildingLoot.used[1].x=0
  assert.throws(()=>check(camp))
})
