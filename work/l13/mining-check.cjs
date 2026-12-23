'use strict';
// Pair a terminal build report with the initial audit. Optional follow-ups must be from the same save.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const root='dungeons_arise:chests/mining_system/mining_system_';
const tables=new Set([root+'barrels',root+'treasure']);
const target='dungeons_arise:mining_system',dimension='dimdoors:dungeon_pockets';
const xyz=p=>[p.x,p.y,p.z],key=p=>xyz(p).join();
function number(n,min=0,max=Number.MAX_SAFE_INTEGER){
  assert.ok(Number.isSafeInteger(n)&&n>=min&&n<=max,'invalid integer '+n);
  return n;
}
function check(build,...audits){
  assert.ok([1,3].includes(audits.length));
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'
    &&build.portalPhaseAtFinish==='READY'&&build.structure===target);
  const f=build.mining,prog=build.progress;
  number(build.plannedPieceCount,3,16384);
  number(prog.terrainBlocksWritten,1);
  number(prog.structureChunksTotal,1);
  assert.equal(prog.structureChunksTotal,prog.structureChunksPlaced);
  assert.equal(prog.structureChunksTotal,prog.structureChunksIndexed);
  assert.equal(prog.deferredFluidTicksRemaining,0);
  const {straight:s,triple:j,turn:r,descent:d,cages:c}=f.segments;
  for(const n of [s,j,r,d])number(n,0,64);
  number(r,0,1);number(s+j+r+d,3,64);number(c,0,2*s+j+r+d);
  assert.equal(build.plannedPieceCount,s+j+r+d+c);
  assert.equal(f.ironOre,21*s+16*j+15*r);assert.equal(f.coalOre,6*j+25*d);
  assert.equal(f.rails,8*s+18*j+11*r);assert.equal(f.poweredRails,27*s+42*j+20*r+31*d);
  assert.equal(f.verifiedRails,f.rails+f.poweredRails);
  assert.equal(f.bubbleBases,2*r);assert.equal(f.mineMagma,171*r+151*d);
  assert.equal(f.carts,1);
  assert.equal(f.steps.length,3);assert.equal(f.steps[0],0);
  for(const n of [...f.steps.slice(1),f.toCart])number(n,4,f.verifiedRails+3);
  const box=build.buildingBounds;
  const min=[box.minX,box.minY,box.minZ],max=[box.maxX,box.maxY,box.maxZ];
  function inside(p){
    assert.equal(p.dimension,dimension);
    xyz(p).forEach((v,i)=>number(v,min[i],max[i]));
  }
  const exits=f.plannedExits;
  assert.equal(exits.length,3);
  exits.forEach(inside);
  inside(f.cartSite);
  number(f.lowY,min[1],max[1]);number(f.highY,f.lowY,max[1]);
  number(f.highY-f.lowY,d?7:0,7*d);assert.equal((f.highY-f.lowY)%7,0);
  for(const p of [...exits,f.cartSite]){
    number(p.y,f.lowY,f.highY);assert.equal((p.y-f.lowY)%7,0);
    if(p!==f.cartSite)assert.ok(xyz(p).reduce((sum,v,k)=>sum+Math.abs(v-xyz(f.cartSite)[k]),0)>=6);
  }
  for(const [i,p] of exits.entries())for(const q of exits.slice(i+1))
    assert.ok(xyz(p).reduce((s,v,j)=>s+Math.abs(v-xyz(q)[j]),0)>=8);
  const pending=new Set();
  if(!d)pending.add('平层拼图，尚无下坡样本');
  let identity,time,load,opened;
  for(const [i,a] of audits.entries()){
    assert.ok(a.reportSchema===2&&a.runtimeAcceptancePassed===false&&a.source==='current_server_memory'
      &&a.portalCount===1&&a.portals.length===1&&a.scope&&a.scope===build.portal);
    const p=a.portals[0],b=a.buildingLoot,t=number(p.effectiveTier,1,5);
    assert.ok(p.id===a.scope&&p.phase==='READY'&&p.structure===target&&p.destination.dimension===dimension
      &&typeof p.seedExact==='string'&&p.seedExact===build.seed&&p.selection.target===target
      &&p.selection.id==='expedition_bridge:external_v7/mining_system'&&p.selection.provider==='WDA');
    assert.deepEqual(p.destination.arrival,exits[0]);
    p.exits.forEach(inside);
    assert.deepEqual(p.exits.map(key).sort(),exits.map(key).sort());
    const bounds=p.destination.bounds;
    assert.equal(bounds.length,6);
    for(let k=0;k<3;k++){
      number(min[k],bounds[k]+[16,12,16][k]);
      number(max[k],min[k],bounds[k+3]-[16,8,16][k]);
    }
    assert.ok(a.ledgerLoadId);number(a.gameTime,time??0);time=a.gameTime;
    if(i===1)assert.equal(a.ledgerLoadId,load);
    if(i===2&&a.ledgerLoadId===load)pending.add('未观察到存档重载');
    load=a.ledgerLoadId;
    assert.ok(b.status==='registered'&&b.mode==='tiers'&&b.tier===t&&b.target===target&&!b.truncated);
    const h=b.mining;
    assert.deepEqual(h.segments,f.segments);
    assert.equal(h.rails,f.rails);assert.equal(h.poweredRails,f.poweredRails);
    assert.equal(h.carts,1);
    const same=[p.destination,t,b.gemCap,h,b.initial];
    if(i)assert.deepEqual(same,identity);else identity=same;
    assert.equal(h.tier,t);
    for(const [k,v] of Object.entries(h))assert.deepEqual(v,f[k]);
    const kept={iron:Math.min(h.ironOre,[0,2,4,8,12][t-1]),coal:Math.min(h.coalOre,2*t),
      rails:2+2*t,powered:t-1,torches:4+2*t,bread:2+t};
    assert.deepEqual(h.kept,kept);
    assert.equal(h.stock36,(23+9*kept.iron+2*kept.coal+kept.rails+6*kept.powered+kept.torches/2+kept.bread+2*r)*36);
    assert.equal(b.initial.initialStock36,h.stock36);
    assert.equal(h.tables[root+'barrels']??0,5*s+4*j+2*r);
    assert.equal(h.tables[root+'treasure']??0,d);
    const cart=b.mineCart;
    if(cart?.state==='not_loaded_or_removed'||!cart)pending.add('未观察到矿车，请在装车点附近导出');
    else {
      assert.equal(cart.state,'loaded');
      assert.equal(cart.originalContents,!i,'矿车内容与全取后重载的对照不一致');
      assert.equal(cart.empty,!!i,'请先核对原货，再取净矿车，不要另存物品');
      const expected=xyz(f.cartSite);
      xyz(cart).forEach((v,k)=>number(v,bounds[k],bounds[k+3]));
      assert.equal(cart.atBerth,key(cart)===key(f.cartSite),'矿车泊位不匹配');
      if(cart.berth!==undefined)assert.deepEqual(cart.berth,expected,'原泊位签名不匹配');
      if(!cart.atBerth){
        if(!i)pending.add('首次观察时矿车已离开装车点');
        else if(cart.berth===undefined)pending.add('矿车已移动，未核实原泊位');
      }
    }
    const counts={...h.tables};
    for(const [id,count] of Object.entries(counts)){assert.ok(tables.has(id));number(count,1);}
    assert.equal(b.signedSites,Object.values(counts).reduce((x,y)=>x+y,0));
    number(b.signedSites,3);
    assert.equal(b.cap36,[90,165,270,450,720][t-1]*36);
    assert.ok(Array.from({length:16},(_,k)=>Math.floor(b.cap36*(10+k)/3600)).includes(b.gemCap));
    let goods=h.stock36,gems=0;
    const used=new Set();
    assert.equal(b.usedSites,b.used.length);
    if(!i)assert.equal(b.usedSites,0);
    if(i&&!b.usedSites)pending.add('未观察到首开');
    for(const row of b.used){
      inside({...row,dimension});
      assert.ok(tables.has(row.table)&&counts[row.table]>0&&!used.has(key(row)));
      counts[row.table]--;
      used.add(key(row));goods+=number(row.goods36);gems+=number(row.gemPoints);
    }
    assert.equal(b.pendingSites,b.used.filter(r=>!r.finalized).length);
    if(b.pendingSites)pending.add('有未确认的首开记录');
    assert.equal(goods,b.goods36);assert.equal(b.supply36,0);
    assert.equal(gems,b.gemDebits);assert.ok(gems<=b.gemCap);
    assert.equal(b.cap36,number(b.remaining36)+goods+36*gems);
    const rows=b.used.slice().sort((a,b)=>key(a).localeCompare(key(b)));
    if(i===1)opened=rows;
    if(i===2)assert.deepEqual(rows,opened,'重载后结算变动');
  }
  const last=audits.at(-1).buildingLoot;
  // goods36 already includes the physical stock. Keep units exact, including fractional item prices.
  const budget36={total:last.cap36,prepaid:f.stock36,openedGoods:last.goods36-f.stock36,
    gems:36*last.gemDebits,remaining:last.remaining36};
  return {status:pending.size?'INCOMPLETE':'CONSISTENT',pending:[...pending],tier:identity[1],cart:f.cartSite,exits,
    comparison:audits.length===1?'INITIAL_ONLY':'INITIAL_TAKEN_RELOADED',
    budget36,points:Object.fromEntries(Object.entries(budget36).map(([k,v])=>[k,v/36])),
    kept:f.kept,
    opened:opened?.length??0,boxes:audits[0].buildingLoot.signedSites,steps:f.steps,trackRise:f.highY-f.lowY,rails:f.verifiedRails,
    traversalVerified:false,fluidStabilityVerified:false,runtimeAcceptancePassed:false};
}
module.exports={check};
if(require.main===module)console.log(JSON.stringify(check(...process.argv.slice(2).map(file=>parse(fs.readFileSync(file,'utf8')))),null,2));
