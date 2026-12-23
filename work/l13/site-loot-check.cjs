'use strict'
// Three single-instance snapshots. Do not read or write a world or resolve a missing observation as success.
const assert = require('node:assert/strict')
const points = [4,6,10,16,24,40]
const rarities = ['common','uncommon','rare','epic','mythic','ancient']
const integer = n => Number.isSafeInteger(n) && n >= 0
const sorted = rows => rows.slice().sort((a,b)=>a.x-b.x || a.y-b.y || a.z-b.z)
const lookout='born_in_chaos_v1:observation_tower_plains'
const fleet=new Map([[lookout,{'minecraft:chests/basic_chest':4,'minecraft:chests/chest_level_1':1}]])
const dark='born_in_chaos_v1:dark_tower_plain'
fleet.set(dark,{'minecraft:chests/basic_chest':2,'minecraft:chests/chest_level_1':3,
  'minecraft:chests/chest_level_2':2,'minecraft:chests/chest_level_3':2})
const salvage=new Map([[lookout,72],[dark,207]])
for(const [target,ship] of Object.entries(require('./bridge/src/main/resources/fleet-v4.json').maps)){
  const mix={}
  for(const [,,,,root] of ship.boxes)mix[root]=(mix[root]||0)+1
  fleet.set(target,mix)
  const prices={coal_block:36,hay_block:9,dispenser:18,bookshelf:18,player_head:9}
  salvage.set(target,ship.salvage.reduce((sum,r)=>sum+prices[r[3].split(':')[1]],0))
}

function check(reports) {
  assert.equal(reports.length,3,'依次提供初始、首开和重载快照')
  let identity, endowment, paid, epoch, time
  const pending = new Set()
  for (const [i,r] of reports.entries()) {
    assert.ok(r.reportSchema===2 && r.runtimeAcceptancePassed===false && r.source==='current_server_memory')
    assert.ok(r.portalCount===1 && r.portals.length===1 && r.scope && r.scope===r.portals[0].id)
    const p=r.portals[0], b=r.buildingLoot
    assert.ok(p.phase==='READY' && p.destination?.dimension==='dimdoors:dungeon_pockets')
    assert.ok(b?.status==='registered' && b.mode==='tiers','缺少分级登记，请核对数据包和新门')
    const tier=b.tier, t=b.target
    assert.ok(integer(tier)&&tier>=1&&tier<=5&&tier===p.effectiveTier&&p.structure===t&&p.selection.target===t)
    const camp=t==='born_in_chaos_v1:clown_caravan_plains', well=t==='born_in_chaos_v1:firewell'
    const tower=/^apotheosis:tower_(spruce|leaf|main|sand)$/.test(t)
    const mix=fleet.get(t)
    assert.ok(camp||tower||well||mix)
    const trapped=tower&&/(main|sand)$/.test(t)
    const v=t===dark?5:mix?4:trapped||well?2:1
    assert.equal(p.selection.id,'expedition_bridge:external_v'+v+'/'+t.split(':')[1])
    assert.equal(p.selection.provider,mix&&t!==lookout&&t!==dark?'WDA':tower?'APOTHEOSIS':'BIC')
    const key=[p.id,p.seedExact,p.destination,p.selection,tier,b.gemCap]
    if (i) assert.deepEqual(key,identity,'实例或宝石份额改变')
    identity=key
    assert.ok(r.ledgerLoadId && integer(r.gameTime) && (!i||time<=r.gameTime))
    time=r.gameTime
    if(i===1)assert.equal(r.ledgerLoadId,epoch,'首开前发生重载')
    if(i===2&&r.ledgerLoadId===epoch)pending.add('未观察到存档重载')
    epoch=r.ledgerLoadId
    const a=b.initial
    assert.equal(b.cap36,[30,55,90,150,240][tier-1]*(camp||mix?54:36))
    assert.ok(integer(b.gemCap)&&Array.from({length:16},(_,k)=>Math.floor(b.cap36*(10+k)/3600)).includes(b.gemCap))
    if(mix)assert.equal(b.salvageIncluded36,salvage.get(t))
    assert.equal(a.initialStock36,t===dark?[675,1107,2547,4059,4059][tier-1]:camp?(tier<3?504:1512):(t===lookout?528:0)+(salvage.get(t)||0))
    assert.equal(a.stockRemoved,camp&&tier<3?7:0)
    assert.equal(a.frameCosts.length,tower?4:0)
    const allowed=n=>n===0||points.slice(0,tier).includes(n)
    assert.ok(a.frameCosts.every(allowed))
    assert.equal(a.frameCosts.filter(Boolean).length,a.framesKept)
    assert.equal(a.frameCosts.length-a.framesKept,a.framesEmpty)
    assert.equal(a.frameCosts.reduce((s,n)=>s+n,0),a.framePoints)
    if(i)assert.deepEqual(a,endowment,'预装物资或展示物重复结算')
    endowment=a
    if(!i&&tower) {
      const obs=r.apoTower
      if(obs?.coverage!=='OBSERVED')pending.add('首次快照未完整加载展示框与机关')
      else {
        assert.equal(obs.portal,p.id)
        assert.equal(obs.frames.length,4)
        assert.equal(obs.chest.status,'TABLE_PENDING')
        assert.equal(obs.trapSites.length,trapped?4:0)
        for(const site of obs.trapSites)assert.equal(site.block,tier>2?'minecraft:tnt':
          t.endsWith('sand')?'minecraft:cut_sandstone':'minecraft:stone_bricks')
        for(const [j,f] of obs.frames.entries()) {
          assert.equal(f.slot,j+1)
          assert.equal(f.status,a.frameCosts[j]?'GEM':'EMPTY')
          if(a.frameCosts[j])assert.equal(f.rarity,'apotheosis:'+rarities[points.indexOf(a.frameCosts[j])])
        }
      }
    }
    if(mix)assert.deepEqual(b.signedTables,mix,'整栋原表组合不符')
    const outstanding={...mix}
    assert.equal(b.signedSites,mix?Object.values(mix).reduce((s,n)=>s+n,0):camp?2:1)
    assert.equal(b.truncated,false)
    assert.equal(b.usedSites,b.used.length)
    assert.ok(b.usedSites<=b.signedSites)
    if (!i) assert.equal(b.usedSites,0,'第一份快照须在开箱前导出')
    if(i&&b.usedSites<b.signedSites)pending.add('还有未结算原箱')
    const unique=new Set()
    let goods=a.initialStock36,gems=a.framePoints
    const bounds=p.destination.bounds
    for (const row of b.used) {
      if(mix){
        assert.ok(Object.hasOwn(outstanding,row.table)&&outstanding[row.table]>0,'超额或串表')
        outstanding[row.table]--
      }
      else assert.equal(row.table,camp?'minecraft:chests/shater':well?'minecraft:chests/firewell_d':'apotheosis:chests/tome_tower')
      const xyz=[row.x,row.y,row.z]
      assert.ok(xyz.every((n,k)=>Number.isSafeInteger(n)&&n>=bounds[k]&&n<=bounds[k+3]))
      unique.add(xyz.join(','))
      assert.ok(integer(row.goods36)&&allowed(row.gemPoints))
      if(!row.finalized)pending.add('仍有未确认的首开奖励')
      goods+=row.goods36
      gems+=row.gemPoints
    }
    assert.equal(unique.size,b.used.length)
    assert.equal(b.pendingSites,b.used.filter(x=>!x.finalized).length)
    assert.equal(b.goods36,goods)
    assert.equal(b.supply36,0)
    assert.equal(b.gemDebits,gems)
    assert.ok(gems<=b.gemCap && integer(b.remaining36))
    assert.equal(b.remaining36+goods+36*gems,b.cap36)
    if(i===1)paid=sorted(b.used)
    if(i===2)assert.deepEqual(sorted(b.used),paid,'重载后首开记录变化')
  }
  return {status:pending.size?'INCOMPLETE':'CONSISTENT',pending:[...pending],sites:paid.length,
    tier:identity[4],target:identity[3].target,runtimeAcceptancePassed:false}
}
module.exports={check}
if(require.main===module) {
  try {
    const result=check(process.argv.slice(2).map(file=>JSON.parse(require('node:fs').readFileSync(file,'utf8').replace(/^\uFEFF/,''))))
    console.log(JSON.stringify(result,null,2))
    if(result.pending.length)process.exitCode=2
  } catch(e){console.error(e.message);process.exitCode=1}
}
