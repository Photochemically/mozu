'use strict';
// Pair a terminal build report with the initial audit. Optional follow-ups must be from the same save.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const manifest=require('./bridge/src/main/resources/sky-v9.json');
const dimension='dimdoors:dungeon_pockets';
const xyz=p=>[p.x,p.y,p.z],key=p=>xyz(p).join();
function number(n,min=0,max=Number.MAX_SAFE_INTEGER){
  assert.ok(Number.isSafeInteger(n)&&n>=min&&n<=max,'invalid integer '+n);
  return n;
}
function check(build,...audits){
  assert.ok([1,3].includes(audits.length));
  const f=build.airship,prog=build.progress,ship=f.ship;
  assert.ok(Object.hasOwn(manifest,ship));
  const data=manifest[ship],target='dungeons_arise:heavenly_'+ship;
  const root='dungeons_arise:chests/heavenly_'+ship+'/heavenly_'+ship+'_';
  const tables=new Set(data.boxes.map(b=>b[3])),mix={};
  for(const [, , ,table] of data.boxes)mix[table]=(mix[table]??0)+1;
  const rider=ship==='rider',boss=ship==='challenger';
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'
    &&build.portalPhaseAtFinish==='READY'&&build.structure===target);
  assert.equal(build.plannedPieceCount,Object.keys(data.origins).length+data.sockets.length);
  assert.ok(data.roots.includes(f.root));
  assert.equal(f.boxes,data.boxes.length);
  assert.equal(f.cages,data.sockets.filter(s=>!s[4]).length);
  assert.equal(f.checkedCells,data.cells.length);
  number(f.overlapSkips,0,data.protect.length);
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
  const turns=number(['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'].indexOf(f.rotation),0,3);
  assert.deepEqual(max.map((n,i)=>n-min[i]+1),turns%2?[...data.size].reverse():data.size);
  function at([x,y,z]){
    let [w,,d]=data.size;
    for(let i=0;i<turns;i++){[x,z]=[d-1-z,x];[w,d]=[d,w];}
    return {dimension,x:min[0]+x,y:min[1]+y,z:min[2]+z};
  }
  const exits=f.plannedExits;
  assert.deepEqual(exits,data.doors.map(at));
  const sites=new Map(data.boxes.map(p=>[key(at(p)),p[3]]));
  assert.equal(sites.size,data.boxes.length);
  const pending=new Set();
  let identity,time,load,opened;
  for(const [i,a] of audits.entries()){
    assert.ok(a.reportSchema===2&&a.runtimeAcceptancePassed===false&&a.source==='current_server_memory'
      &&a.portalCount===1&&a.portals.length===1&&a.scope&&a.scope===build.portal);
    const p=a.portals[0],b=a.buildingLoot,t=number(p.effectiveTier,1,5);
    assert.ok(p.id===a.scope&&p.phase==='READY'&&p.structure===target&&p.destination.dimension===dimension
      &&typeof p.seedExact==='string'&&p.seedExact===build.seed&&p.selection.target===target
      &&p.selection.id==='expedition_bridge:external_v9/heavenly_'+ship&&p.selection.provider==='WDA');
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
    const h=b.airship;
    assert.equal(h.ship,ship);
    const same=[p.destination,t,b.gemCap,h,b.initial];
    if(i)assert.deepEqual(same,identity);else identity=same;
    assert.equal(f.actors,boss?[0,1,3,5,7][t-1]:0);
    assert.equal(h.gold_block,rider?Math.max(0,t-3):0);
    assert.equal(h.coal_block,rider?Math.max(0,t-2):0);
    assert.equal(h.bone_block,ship==='conqueror'?[0,2,4,8,12][t-1]:0);
    assert.equal(h.allowance36,rider?[150,120,80,36,0][t-1]*36:0);
    assert.equal(f.stock36,36*(rider?182+27*h.gold_block+18*h.coal_block:boss?67:3*h.bone_block));
    assert.equal(b.initial.initialStock36,f.stock36);
    assert.equal(h.diamonds,(rider?[0,0,1,2,2]:boss?[0,0,3,7,10]:[0,0,2,4,5])[t-1]);
    assert.equal(h.fragments,(rider?[0,0,0,0,0]:boss?[0,0,1,3,7]:[0,0,1,2,2])[t-1]);
    assert.deepEqual(h.tables,mix);
    const counts={...h.tables};
    const shares=new Map();
    for(const [table,n] of Object.entries(counts)){
      const treasure=table===root+'treasure',stage=table===root+'theater';
      const stones=t<3?0:treasure?(boss?2*t-4:t-2):stage?t-3:table===root+'normal'&&!rider?t-2:0;
      const metal=t<3||rider?0:treasure?t-2:stage&&t>=4?1:0;
      shares.set(table,{diamonds:Math.min(n,stones),metalSlots:Math.min(n,metal)});
    }
    assert.equal(b.signedSites,sites.size);
    const base=(boss?[90,165,270,450,720]:[60,110,180,300,480])[t-1]*36;
    assert.equal(b.cap36,base+h.allowance36);
    assert.ok(Array.from({length:16},(_,k)=>Math.floor(base*(10+k)/3600)).includes(b.gemCap));
    let full=0,goods=f.stock36,gems=0,fragments=0,diamonds=0;
    const used=new Set();
    assert.equal(b.usedSites,b.used.length);
    if(!i)assert.equal(b.usedSites,0);
    if(i&&!b.usedSites)pending.add('未观察到首开');
    for(const row of b.used){
      inside({...row,dimension});
      assert.ok(tables.has(row.table)&&counts[row.table]>0&&!used.has(key(row)));
      assert.equal(sites.get(key(row)),row.table);
      const share=shares.get(row.table);
      fragments+=number(row.fragmentQuota,0,boss&&t===5?4:1);
      if(row.fragmentQuota)assert.ok(--share.metalSlots>=0,'too many metal allocations in '+row.table);
      if(row.fragmentQuota>1){assert.equal(row.fragmentQuota,4);assert.ok(++full===1);}
      diamonds+=number(row.diamondQuota,0,1);
      if(row.diamondQuota)assert.ok(--share.diamonds>=0,'too many diamond allocations in '+row.table);
      assert.equal(typeof row.finalized,'boolean');
      counts[row.table]--;
      assert.ok(Math.max(share.metalSlots,share.diamonds)<=counts[row.table],'missing reserved share in '+row.table);
      used.add(key(row));goods+=number(row.goods36);gems+=number(row.gemPoints);
    }
    assert.ok(fragments<=h.fragments&&diamonds<=h.diamonds);
    if(used.size===sites.size){assert.equal(full,boss&&t===5?1:0);assert.equal(fragments,h.fragments);assert.equal(diamonds,h.diamonds);}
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
    comparison:audits.length===1?'INITIAL_ONLY':'INITIAL_OPENED_RELOADED',
    budget36,points:Object.fromEntries(Object.entries(budget36).map(([k,v])=>[k,v/36])),
    opened:opened?.length??0,ship,boxes:sites.size,rotation:f.rotation,overlapSkips:f.overlapSkips,
    traversalVerified:false,fallSafetyVerified:false,runtimeAcceptancePassed:false};
}
module.exports={check};
if(require.main===module)console.log(JSON.stringify(check(...process.argv.slice(2).map(file=>parse(fs.readFileSync(file,'utf8')))),null,2));
