'use strict';
// Pair a terminal build report with the initial audit. Optional follow-ups must be from the same save.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse,denseProfile,verifyBudget,coverage,watches,transitions}=require('./field-check.cjs');
const manifest=require('./bridge/src/main/resources/kayra-v10.json');
const dimension='dimdoors:dungeon_pockets';
const xyz=p=>[p.x,p.y,p.z],key=p=>xyz(p).join();
function number(n,min=0,max=Number.MAX_SAFE_INTEGER){
  assert.ok(Number.isSafeInteger(n)&&n>=min&&n<=max,'invalid integer '+n);
  return n;
}
function guards(g,t,data,bounds,min,at,pending,profile){
  if(t===1){assert.equal(g,undefined);return;}
  assert.equal(g.siteSource,'kayra_v10');
  const summary={name:'keep_kayra',pending:[]};
  if(profile){
    verifyBudget(profile,g,t,summary);
    coverage(g,summary);
    for(const issue of summary.pending)pending.add(issue);
    if(t===5&&g.bossStatus!=='placed')pending.add('首领未确认落位');
  }
  const target=summary.target??[0,18,36,47,60][t-1];
  number(g.plannedMembers,0,target);
  number(g.placedMembers,0,g.plannedMembers);
  number(g.plannedPoints,0,g.budget);
  assert.equal(g.retainedHostiles,0);
  assert.equal(g.fieldWings.length,12);
  const occupied=new Set();
  for(const [i,w] of g.fieldWings.entries()){
    number(w.available,w.placed.length,24);
    for(const pos of w.placed){
      const [x,y,z]=pos;
      // FieldPositions can flood onto the surrounding island, never past the pocket.
      assert.equal(pos.length,3);
      pos.forEach((v,k)=>number(v,bounds[k],bounds[k+3]));
      assert.equal(y,min[1]+data.groups[i][0][1]);
      assert.ok(data.groups[i].slice(0,profile?6:4).map(at).some(p=>(x-p.x)**2+(z-p.z)**2<=225));
      for(const access of data.shafts.map(at))
        assert.ok(Math.max(Math.abs(x-access.x),Math.abs(z-access.z))>2||y<access.y-2||y>access.y+42);
      assert.ok(!occupied.has(pos.join()));occupied.add(pos.join());
    }
  }
  assert.equal(occupied.size,g.placedMembers);
  assert.equal(Object.values(g.placedRoles).reduce((sum,n)=>sum+number(n),0),g.placedMembers);
  if(g.placedMembers<target||g.fieldWings.some(w=>!w.placed.length))pending.add('驻军或楼层覆盖不足');
  if((g.placedRoles.boss??0)!==(t===5?1:0)||(g.placedRoles.elite??0)!==[0,0,0,4,6][t-1])pending.add('首领或精英数量待核');
  if(profile)return {allocation:summary.allocation,deployment:summary.deployment};
}
function check(build,...audits){
  assert.ok([1,3].includes(audits.length));
  const f=build.kayra,prog=build.progress;
  const data=manifest,target='dungeons_arise:keep_kayra';
  const tables=new Set(data.boxes.map(b=>b[3])),mix={};
  for(const [, , ,table] of data.boxes)mix[table]=(mix[table]??0)+1;
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'
    &&build.portalPhaseAtFinish==='READY'&&build.structure===target);
  assert.equal(build.plannedPieceCount,169);
  assert.equal(f.boxes,data.boxes.length);
  assert.equal(f.cages,data.sockets.length);
  assert.equal(f.checkedCells,data.cells.length);
  assert.equal(f.paletteBlocks,1236233);
  assert.equal(f.paintings,20);assert.equal(f.guardSectors,12);
  number(f.height,512);number(prog.terrainBlocksWritten,1);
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
  assert.deepEqual(max.map((n,i)=>n-min[i]+1),[163,250,163]);
  const chunks=i=>Math.floor(max[i]/16)-Math.floor(min[i]/16)+1;
  assert.equal(f.slices,chunks(0)*chunks(2));
  assert.equal(prog.structureChunksTotal,f.slices);
  function at([x,y,z]){
    let w=163,d=163;
    for(let i=0;i<turns;i++){[x,z]=[d-1-z,x];[w,d]=[d,w];}
    return {dimension,x:min[0]+x,y:min[1]+y,z:min[2]+z};
  }
  const exits=f.plannedExits;
  assert.deepEqual(exits,data.doors.map(at));
  const sites=new Map(data.boxes.map(p=>[key(at(p)),p[3]]));
  assert.equal(sites.size,data.boxes.length);
  const pending=new Set();
  let identity,time,load,opened,formation;
  const observations=[];
  for(const [i,a] of audits.entries()){
    assert.ok(a.reportSchema===2&&a.runtimeAcceptancePassed===false&&a.source==='current_server_memory'
      &&a.portalCount===1&&a.portals.length===1&&a.scope&&a.scope===build.portal);
    const p=a.portals[0],b=a.buildingLoot,t=number(p.effectiveTier,1,5);
    if(build.encounterBudget?.fieldWings){
      const report={};
      watches(a.pocketPopulation,build.encounterBudget,report);
      if(report.signals)observations.push({index:i,...report});
    }
    assert.ok(p.id===a.scope&&p.phase==='READY'&&p.structure===target&&p.destination.dimension===dimension
      &&typeof p.seedExact==='string'&&p.seedExact===build.seed&&p.selection.target===target
      &&p.selection.id==='expedition_bridge:external_v10/keep_kayra'&&p.selection.provider==='WDA');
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
    const h=b.kayra;
    const same=[p.destination,t,b.gemCap,h,b.initial];
    if(i)assert.deepEqual(same,identity);else identity=same;
    assert.equal(f.frogs,t===1?24:0);
    assert.equal(h.bookshelf,[0,2,4,8,12][t-1]);assert.equal(h.gold_block,Math.max(0,t-3));
    assert.equal(h.gold_block,h.raw_iron_block);assert.equal(h.magma_block,4*(t-1));
    assert.equal(h.coal_block,[0,0,1,1,2][t-1]);
    assert.equal(h.potions,[17,26,43,60,77][t-1]);assert.equal(f.potions,h.potions);
    assert.equal(h.allowance36,[54,38,20,10,0][t-1]*36);
    assert.equal(f.stock36,36*[92,118,178,262,364][t-1]);
    assert.equal(b.initial.initialStock36,f.stock36);
    assert.equal(h.diamonds,[0,0,3,9,15][t-1]);
    assert.equal(h.fragments,t===5?8:0);
    assert.deepEqual(h.tables,mix);
    const profile=denseProfile('keep_kayra',t,build.encounterBudget,p.selection);
    if(!i)formation=guards(build.encounterBudget,t,data,bounds,min,at,pending,profile);
    const counts={...h.tables};
    const shares=new Map();
    for(const [table,n] of Object.entries(counts)){
      const treasure=table.endsWith('_treasure');
      shares.set(table,{diamonds:Math.max(0,t-(treasure?2:3)),metalSlots:treasure&&t===5?1:0});
    }
    assert.equal(b.signedSites,sites.size);
    const base=[90,165,270,450,720][t-1]*36;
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
      fragments+=number(row.fragmentQuota,0,t===5?4:0);
      if(row.fragmentQuota)assert.ok(--share.metalSlots>=0,'too many metal allocations in '+row.table);
      if(row.fragmentQuota){assert.equal(row.fragmentQuota,4);assert.ok(++full<=2);}
      diamonds+=number(row.diamondQuota,0,1);
      if(row.diamondQuota)assert.ok(--share.diamonds>=0,'too many diamond allocations in '+row.table);
      assert.equal(typeof row.finalized,'boolean');
      counts[row.table]--;
      assert.ok(share.diamonds<=counts[row.table],'missing reserved share in '+row.table);
      used.add(key(row));goods+=number(row.goods36);gems+=number(row.gemPoints);
    }
    assert.ok(fragments<=h.fragments&&diamonds<=h.diamonds);
    const possible=[...shares].filter(([table,s])=>s.metalSlots&&counts[table]).length;
    assert.ok(full+possible>=h.fragments/4,'no remaining treasure wing can fund the reserve');
    if(used.size===sites.size){assert.equal(full,t===5?2:0);assert.equal(fragments,h.fragments);assert.equal(diamonds,h.diamonds);}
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
    garrisonEdition:build.encounterBudget?.garrisonEdition,...formation,...(observations.length?{observations}:{}),
    comparison:audits.length===1?'INITIAL_ONLY':'INITIAL_OPENED_RELOADED',
    budget36,points:Object.fromEntries(Object.entries(budget36).map(([k,v])=>[k,v/36])),
    opened:opened?.length??0,boxes:sites.size,rotation:f.rotation,guards:build.encounterBudget?.placedMembers??0,
    inspectInGame:require('./audit/kayra-routes.json').unconfirmed.map(at),
    traversalVerified:false,fallSafetyVerified:false,runtimeAcceptancePassed:false};
}
function compareWake(build,before,after){
  const first=check(build,before),last=check(build,after);
  assert.equal(first.tier,last.tier);
  assert.deepEqual(before.portals[0].destination,after.portals[0].destination);
  const delta=transitions(before,after);
  assert.ok(first.observations&&last.observations&&delta.compared>0,'需要同一批加载的凯拉驻军');
  return {tier:first.tier,comparison:'GARRISON_ONLY',...delta,
    before:first.observations[0],after:last.observations[0],
    pending:[...new Set([...first.pending,...last.pending])],runtimeAcceptancePassed:false};
}
module.exports={check,compareWake};
if(require.main===module){
  const args=process.argv.slice(2),watch=args[0]==='--watch';
  if(watch){args.shift();assert.equal(args.length,3,'--watch 需要首建和前后两次快照');}
  console.log(JSON.stringify((watch?compareWake:check)(...args.map(file=>parse(fs.readFileSync(file,'utf8')))),null,2));
}
