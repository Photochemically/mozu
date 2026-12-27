'use strict';
// Pair a terminal build report with the initial audit. Optional follow-ups must be from the same save.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const root='dungeons_arise:chests/aviary/aviary_';
const tables=new Set([root+'barrels',root+'normal',root+'treasure']);
const target='dungeons_arise:aviary',dimension='dimdoors:dungeon_pockets';
const xyz=p=>[p.x,p.y,p.z],key=p=>xyz(p).join();
function number(n,min=0,max=Number.MAX_SAFE_INTEGER){
  assert.ok(Number.isSafeInteger(n)&&n>=min&&n<=max,'invalid integer '+n);
  return n;
}
function check(build,...audits){
  assert.ok([1,3].includes(audits.length));
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'
    &&build.portalPhaseAtFinish==='READY'&&build.structure===target);
  const f=build.aviary,prog=build.progress;
  assert.equal(build.plannedPieceCount,63);
  const work=f.paletteWork;
  if(work!==undefined){
    number(work.templates,0,27);
    for(const n of [work.visits,work.fullPasses,work.before,work.after])number(n);
    assert.ok(work.templates<=work.visits&&work.after<=work.before&&work.after<=687636
      &&work.before<=work.visits*48*32*48&&work.before>=3*work.visits,'invalid aviary palette counters');
    if(work.fullPasses===0){
      assert.equal(work.templates,27,'missing aviary templates');
      assert.equal(work.after,687636,'incomplete aviary palette');
    }
  }
  assert.equal(prog.terrainBlocksWritten,0);
  number(prog.structureChunksTotal,1);
  assert.equal(prog.structureChunksTotal,prog.structureChunksPlaced);
  assert.equal(prog.structureChunksTotal,prog.structureChunksIndexed);
  assert.equal(prog.deferredFluidTicksRemaining,0);
  const box=build.buildingBounds;
  const min=[box.minX,box.minY,box.minZ],max=[box.maxX,box.maxY,box.maxZ];
  function inside(p){
    assert.equal(p.dimension,dimension);
    xyz(p).forEach((v,i)=>number(v,min[i],max[i]));
  }
  assert.deepEqual(max.map((n,i)=>n-min[i]+1),[144,96,144]);
  for(const [k,n] of Object.entries({rise:84,contacts:20,landings:7,crystals:13,cages:36,paintings:16,
    armorStands:8,originalShelves:1572,originalObsidian:955,obsidian:13}))assert.equal(f[k],n,k);
  number(f.checkedCells,500,144*96*144);number(f.riders,0,19);
  const turns=number(['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'].indexOf(f.rotation),0,3);
  function at([x,y,z]){
    for(let i=0;i<turns;i++)[x,z]=[143-z,x];
    return {dimension,x:min[0]+x,y:min[1]+y,z:min[2]+z};
  }
  const exits=f.plannedExits;
  assert.deepEqual(exits,[[71,9,75],[69,36,74],[74,56,74],[70,93,73]].map(at));
  const manifest=require('./bridge/src/main/resources/aviary-v8.json');
  const sites=new Map(manifest.boxes.map(p=>[key(at(p)),p[3]]));
  assert.equal(sites.size,37);
  const pending=new Set();
  let identity,time,load,opened;
  for(const [i,a] of audits.entries()){
    assert.ok(a.reportSchema===2&&a.runtimeAcceptancePassed===false&&a.source==='current_server_memory'
      &&a.portalCount===1&&a.portals.length===1&&a.scope&&a.scope===build.portal);
    const p=a.portals[0],b=a.buildingLoot,t=number(p.effectiveTier,1,5);
    assert.ok(p.id===a.scope&&p.phase==='READY'&&p.structure===target&&p.destination.dimension===dimension
      &&typeof p.seedExact==='string'&&p.seedExact===build.seed&&p.selection.target===target
      &&p.selection.id==='expedition_bridge:external_v8/aviary'&&p.selection.provider==='WDA');
    assert.deepEqual(p.destination.arrival,exits[0]);
    p.exits.forEach(inside);
    assert.deepEqual(p.exits.map(key).sort(),exits.map(key).sort());
    const bounds=p.destination.bounds;
    assert.equal(bounds.length,6);
    for(let k=0;k<3;k++){
      number(min[k],bounds[k]);
      number(max[k],min[k],bounds[k+3]);
    }
    assert.ok(a.ledgerLoadId);number(a.gameTime,time??0);time=a.gameTime;
    if(i===1)assert.equal(a.ledgerLoadId,load);
    if(i===2&&a.ledgerLoadId===load)pending.add('未观察到存档重载');
    load=a.ledgerLoadId;
    assert.ok(b.status==='registered'&&b.mode==='tiers'&&b.tier===t&&b.target===target&&!b.truncated);
    const h=b.aviary;
    const same=[p.destination,t,b.gemCap,h,b.initial];
    if(i)assert.deepEqual(same,identity);else identity=same;
    assert.equal(f.turtles,t===1?1:0);
    assert.equal(f.shelves,2*(t-1));assert.equal(h.shelves,f.shelves);
    assert.equal(f.stock36,(58+3*f.shelves)*36);
    assert.equal(b.initial.initialStock36,f.stock36);
    assert.equal(h.diamonds,[0,0,3,6,9][t-1]);
    assert.equal(h.fragments,[0,0,1,2,5][t-1]);
    assert.deepEqual(h.tables,{[root+'barrels']:20,[root+'normal']:12,[root+'treasure']:5});
    const counts={...h.tables};
    const diamondSlots={[root+'barrels']:t===5?1:0,[root+'normal']:Math.max(0,t-2),
      [root+'treasure']:[0,0,2,4,5][t-1]};
    const fragmentSlots=[[],[],[1],[1,1],[4,1]][t-1].slice();
    assert.equal(b.signedSites,37);
    assert.equal(b.cap36,[90,165,270,450,720][t-1]*36);
    assert.ok(Array.from({length:16},(_,k)=>Math.floor(b.cap36*(10+k)/3600)).includes(b.gemCap));
    let goods=f.stock36,gems=0,fragments=0,diamonds=0;
    const used=new Set();
    assert.equal(b.usedSites,b.used.length);
    if(!i)assert.equal(b.usedSites,0);
    if(i&&!b.usedSites)pending.add('未观察到首开');
    for(const row of b.used){
      inside({...row,dimension});
      assert.ok(tables.has(row.table)&&counts[row.table]>0&&!used.has(key(row)));
      assert.equal(sites.get(key(row)),row.table);
      fragments+=number(row.fragmentQuota,0,row.table===root+'treasure'?(t===5?4:1):0);
      diamonds+=number(row.diamondQuota,0,row.table===root+'barrels'&&t<5?0:1);
      if(row.fragmentQuota){
        const slot=fragmentSlots.indexOf(row.fragmentQuota);
        assert.notEqual(slot,-1,'unexpected fragment allocation');
        fragmentSlots.splice(slot,1);
      }
      diamondSlots[row.table]-=row.diamondQuota;
      assert.ok(diamondSlots[row.table]>=0&&diamondSlots[row.table]<counts[row.table]);
      counts[row.table]--;
      assert.ok(fragmentSlots.length<=counts[root+'treasure']);
      used.add(key(row));goods+=number(row.goods36);gems+=number(row.gemPoints);
    }
    assert.ok(fragments<=h.fragments&&diamonds<=h.diamonds);
    if(used.size===37){assert.equal(fragments,h.fragments);assert.equal(diamonds,h.diamonds);}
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
  return {status:pending.size?'INCOMPLETE':'CONSISTENT',pending:[...pending],tier:identity[1],exits,
    paletteWork:work??null,
    comparison:audits.length===1?'INITIAL_ONLY':'INITIAL_OPENED_RELOADED',
    budget36,points:Object.fromEntries(Object.entries(budget36).map(([k,v])=>[k,v/36])),
    opened:opened?.length??0,boxes:37,rotation:f.rotation,rise:f.rise,contacts:f.contacts,
    traversalVerified:false,fallSafetyVerified:false,runtimeAcceptancePassed:false};
}
module.exports={check};
if(require.main===module)console.log(JSON.stringify(check(...process.argv.slice(2).map(file=>parse(fs.readFileSync(file,'utf8')))),null,2));
