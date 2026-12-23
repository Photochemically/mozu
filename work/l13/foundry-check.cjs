'use strict';
// Pair a terminal build report with the initial audit. Optional follow-ups must be from the same save.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const root='dungeons_arise:chests/foundry/foundry_';
const tables=new Set(['normal','treasure','chains','passage_normal','passage_exterior','lava_pit'].map(x=>root+x));
const target='dungeons_arise:foundry',dimension='dimdoors:dungeon_pockets';
const xyz=p=>[p.x,p.y,p.z],key=p=>xyz(p).join();
function number(n,min=0,max=Number.MAX_SAFE_INTEGER){
  assert.ok(Number.isSafeInteger(n)&&n>=min&&n<=max,'invalid integer '+n);
  return n;
}
function check(build,...audits){
  assert.ok([1,3].includes(audits.length));
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'
    &&build.portalPhaseAtFinish==='READY'&&build.structure===target);
  const f=build.foundry,prog=build.progress;
  number(build.plannedPieceCount,3,16384);
  number(prog.terrainBlocksWritten,1);
  number(prog.structureChunksTotal,1);
  assert.equal(prog.structureChunksTotal,prog.structureChunksPlaced);
  assert.equal(prog.structureChunksTotal,prog.structureChunksIndexed);
  assert.equal(prog.deferredFluidTicksRemaining,0);
  number(f.upperSteps,12,80);number(f.lowerSteps,12,80);
  const rotation=['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'].indexOf(f.rotation);
  assert.ok(rotation>=0);
  const box=build.buildingBounds;
  const min=[box.minX,box.minY,box.minZ],max=[box.maxX,box.maxY,box.maxZ];
  function inside(p){
    assert.equal(p.dimension,dimension);
    xyz(p).forEach((v,i)=>number(v,min[i],max[i]));
  }
  const exits=f.plannedExits;
  assert.equal(exits.length,3);
  exits.forEach(inside);
  const foot=f.shaftFoot;
  inside({...foot,dimension});
  let [x,z]=[3,0];
  for(let i=0;i<rotation;i++)[x,z]=[-z,x];
  assert.deepEqual(xyz(foot),[exits[0].x+x,exits[0].y-29,exits[0].z+z]);
  for(const [i,p] of exits.entries())for(const q of exits.slice(i+1))
    assert.ok(xyz(p).reduce((s,v,j)=>s+Math.abs(v-xyz(q)[j]),0)>=8);
  const pending=new Set();
  let identity,time,load,opened;
  for(const [i,a] of audits.entries()){
    assert.ok(a.reportSchema===2&&a.runtimeAcceptancePassed===false&&a.source==='current_server_memory'
      &&a.portalCount===1&&a.portals.length===1&&a.scope&&a.scope===build.portal);
    const p=a.portals[0],b=a.buildingLoot,t=number(p.effectiveTier,1,5);
    assert.ok(p.id===a.scope&&p.phase==='READY'&&p.structure===target&&p.destination.dimension===dimension
      &&typeof p.seedExact==='string'&&p.seedExact===build.seed&&p.selection.target===target
      &&p.selection.id==='expedition_bridge:external_v6/foundry'&&p.selection.provider==='WDA');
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
    const h=b.foundry;
    const same=[p.destination,t,b.gemCap,h,b.initial];
    if(i)assert.deepEqual(same,identity);else identity=same;
    for(const [k,v] of Object.entries(h))if(!['chestFragments','chestDiamonds'].includes(k))assert.deepEqual(v,f[k]);
    number(h.debris,0,[0,0,1,2,4][t-1]);number(h.goldBlocks,0,Math.max(0,t-2));number(h.goldOre,0,2*(t-1));
    number(h.spawners,0,build.plannedPieceCount);
    assert.equal(h.stock36,(10*h.debris+54*h.goldBlocks+6*h.goldOre)*36);
    number(h.original36,h.stock36);
    assert.equal(b.initial.initialStock36,h.stock36);
    number(h.chestFragments,0,t<3?0:4-h.debris);number(h.chestDiamonds,0,t<3?0:9);
    const counts={...h.tables};
    for(const [id,count] of Object.entries(counts)){assert.ok(tables.has(id));number(count,1);}
    assert.equal(b.signedSites,Object.values(counts).reduce((x,y)=>x+y,0));
    if(!b.signedSites)pending.add('本次原拼图无箱，需要另一个种子验证首开');
    assert.equal(b.cap36,[90,165,270,450,720][t-1]*36);
    assert.ok(Array.from({length:16},(_,k)=>Math.floor(b.cap36*(10+k)/3600)).includes(b.gemCap));
    let goods=h.stock36,gems=0,metal=0,diamond=0;
    const used=new Set();
    assert.equal(b.usedSites,b.used.length);
    if(!i)assert.equal(b.usedSites,0);
    if(i&&!b.usedSites)pending.add('未观察到首开');
    for(const row of b.used){
      inside({...row,dimension});
      assert.ok(tables.has(row.table)&&counts[row.table]>0&&!used.has(key(row)));
      counts[row.table]--;
      used.add(key(row));goods+=number(row.goods36);gems+=number(row.gemPoints);
      metal+=number(row.fragmentQuota,0,4);diamond+=number(row.diamondQuota,0,6);
    }
    assert.ok(metal<=h.chestFragments&&diamond<=h.chestDiamonds);
    assert.equal(b.pendingSites,b.used.filter(r=>!r.finalized).length);
    if(b.pendingSites)pending.add('有未确认的首开记录');
    assert.equal(goods,b.goods36);assert.equal(b.supply36,0);
    assert.equal(gems,b.gemDebits);assert.ok(gems<=b.gemCap);
    assert.equal(b.cap36,number(b.remaining36)+goods+36*gems);
    const rows=b.used.slice().sort((a,b)=>key(a).localeCompare(key(b)));
    if(i===1)opened=rows;
    if(i===2)assert.deepEqual(rows,opened,'重载后结算变动');
  }
  return {status:pending.size?'INCOMPLETE':'CONSISTENT',pending:[...pending],tier:identity[1],shaftFoot:foot,exits,
    opened:opened?.length??0,boxes:audits[0].buildingLoot.signedSites,steps:[f.upperSteps,f.lowerSteps],
    traversalVerified:false,fluidStabilityVerified:false,runtimeAcceptancePassed:false};
}
module.exports={check};
if(require.main===module)console.log(JSON.stringify(check(...process.argv.slice(2).map(file=>parse(fs.readFileSync(file,'utf8')))),null,2));
