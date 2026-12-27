'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect,output}=require('./aviary-map.cjs'),{check}=require('./aviary-check.cjs');
const manifest=require(output),res=path.dirname(output);
test('locked original graph, socket variants and physical stock match the runtime manifest',()=>{
  const {data,grid}=inspect();
  assert.deepEqual(data,manifest);
  for(const [k,n] of Object.entries({origins:27,pins:39,cages:5,boxes:37,sockets:36,crystals:13,special:5,paintings:16}))
    assert.equal(Object.keys(data[k]).length,n,k);
  let rock=0;
  for(const id of grid.values())if(id==='obsidian')rock++;
  assert.equal(rock,955);
  for(const p of data.shelves)assert.equal(grid.get(p.join()),'bookshelf');
  assert.equal(new Set(data.boxes.map(p=>p.slice(0,3).join())).size,37);
});
test('scenic obsidian keeps the original model without making an item or a harvesting route',()=>{
  const read=p=>JSON.parse(fs.readFileSync(path.join(res,p),'utf8'));
  const k='aviary_obsidian';
  assert.equal(read('assets/expedition_bridge/blockstates/'+k+'.json').variants[''].model,'minecraft:block/obsidian');
  for(const lang of ['zh_cn','en_us'])assert.ok(read('assets/expedition_bridge/lang/'+lang+'.json')['block.expedition_bridge.'+k]);
  assert.ok(read('data/create/tags/blocks/non_movable.json').values.includes('expedition_bridge:'+k));
  for(const folder of ['data/expedition_bridge/loot_tables/blocks','assets/expedition_bridge/models/item'])
    assert.equal(fs.existsSync(path.join(res,folder,k+'.json')),false);
});
function sample(t=5,r=0){
  const dimension='dimdoors:dungeon_pockets',target='dungeons_arise:aviary',id='bird',
        root='dungeons_arise:chests/aviary/aviary_',seed='9134567890123456789';
  const place=([x,y,z])=>{
    if(r===1)return {dimension,x:43-z,y:y+10,z:x+40};
    if(r===2)return {dimension,x:43-x,y:y+10,z:183-z};
    if(r===3)return {dimension,x:z-100,y:y+10,z:183-x};
    return {dimension,x:x-100,y:y+10,z:z+40};
  };
  const exits=[[71,9,75],[69,36,74],[74,56,74],[70,93,73]].map(place);
  const stock=(58+6*(t-1))*36,cap=[90,165,270,450,720][t-1]*36;
  const build={reportSchema:1,state:'READY',portalPhaseAtFinish:'READY',structure:target,portal:id,seed,
    runtimeAcceptancePassed:false,plannedPieceCount:63,
    progress:{terrainBlocksWritten:0,structureChunksTotal:81,structureChunksPlaced:81,structureChunksIndexed:81,deferredFluidTicksRemaining:0},
    buildingBounds:{minX:-100,minY:10,minZ:40,maxX:43,maxY:105,maxZ:183},
    aviary:{rise:84,contacts:20,landings:7,crystals:13,cages:36,paintings:16,armorStands:8,
      originalShelves:1572,originalObsidian:955,obsidian:13,turtles:t===1?1:0,riders:3,
      checkedCells:5000,plannedExits:exits,shelves:2*(t-1),stock36:stock,
      rotation:['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'][r]}};
  const [x,y,z,table]=manifest.boxes.find(p=>p[3]===root+'treasure');
  const ledger={status:'registered',mode:'tiers',target,tier:t,truncated:false,signedSites:37,initial:{initialStock36:stock},
    aviary:{tables:{[root+'barrels']:20,[root+'normal']:12,[root+'treasure']:5},shelves:2*(t-1),
      diamonds:Math.max(0,t-2)*3,fragments:[0,0,1,2,5][t-1]},
    cap36:cap,gemCap:Math.floor(cap/360),goods36:stock,gemDebits:0,supply36:0,remaining36:cap-stock,used:[],usedSites:0,pendingSites:0};
  const snapshot={reportSchema:2,source:'current_server_memory',scope:id,portalCount:1,runtimeAcceptancePassed:false,
    gameTime:100,ledgerLoadId:'A',buildingLoot:ledger,portals:[{id,structure:target,seedExact:seed,phase:'READY',
      selection:{id:'expedition_bridge:external_v8/aviary',provider:'WDA',target},effectiveTier:t,
      destination:{dimension,arrival:exits[0],bounds:[-125,0,20,75,122,215]},exits}]};
  const opened=structuredClone(snapshot);
  opened.gameTime++;
  Object.assign(opened.buildingLoot,{used:[{...place([x,y,z]),table,goods36:63,gemPoints:1,diamondQuota:t>=3?1:0,
    fragmentQuota:t>=3?1:0,finalized:true}],usedSites:1,gemDebits:1,goods36:stock+63,remaining36:cap-stock-99});
  return [build,structuredClone(snapshot),opened,{...structuredClone(opened),gameTime:200,ledgerLoadId:'B'}];
}
test('four orientations, five tiers, opening and reload retain the same account',()=>{
  for(let t=1;t<=5;t++)for(let r=0;r<4;r++){
    const a=sample(t,r),out=check(...a);
    assert.equal(out.status,'CONSISTENT');assert.equal(out.runtimeAcceptancePassed,false);
    assert.equal(out.budget36.openedGoods,63);assert.equal(out.traversalVerified,false);
    assert.equal(check(...a.slice(0,2)).comparison,'INITIAL_ONLY');
  }
});
test('complete tier-V settlement preserves treasure-only fragments and diamonds by table',()=>{
  const a=sample();
  const root='dungeons_arise:chests/aviary/aviary_';
  for(const s of a.slice(2)){
    const remaining={normal:3,barrels:1,treasure:5},fragments=[4,1];
    const rows=manifest.boxes.map(([x,y,z,table])=>{
      const kind=table.slice(root.length);
      return {x:x-100,y:10+y,z:z+40,table,goods36:36,gemPoints:0,finalized:true,
        fragmentQuota:kind==='treasure'?(fragments.shift()??0):0,diamondQuota:remaining[kind]-- > 0 ? 1 : 0};
    });
    const b=s.buildingLoot;
    Object.assign(b,{used:rows,usedSites:37,goods36:119*36,remaining36:b.cap36-119*36,gemDebits:0});
  }
  assert.equal(check(...a).opened,37);
  for(const s of a.slice(2)){
    const rows=s.buildingLoot.used;
    rows.find(r=>r.table===root+'treasure').diamondQuota=0;
    rows.find(r=>r.table===root+'barrels'&&!r.diamondQuota).diamondQuota=1;
  }
  assert.throws(()=>check(...a),assert.AssertionError);
});
test('same-server snapshots and outstanding fills are not reload confirmation',()=>{
  const a=sample();a[3].ledgerLoadId='A';
  assert.equal(check(...a).status,'INCOMPLETE');
  for(const s of a.slice(2)){s.buildingLoot.used[0].finalized=false;s.buildingLoot.pendingSites=1;}
  assert.equal(check(...a).pending.length,2);
});
test('reject partial graphs, mismatched rotations, wrong thresholds and changes after reopening',()=>{
  for(const alter of [
    a=>a[0].plannedPieceCount--,a=>a[0].aviary.rotation='CLOCKWISE_90',a=>a[0].aviary.contacts--,
    a=>a[0].aviary.plannedExits[1].y++,a=>a[0].aviary.turtles++,a=>a[1].buildingLoot.aviary.fragments++,
    a=>a[1].buildingLoot.initial.initialStock36--,a=>a[2].buildingLoot.used[0].x++,
    a=>a[2].buildingLoot.used[0].table=manifest.boxes[0][3],a=>a[2].buildingLoot.used[0].diamondQuota++,
    a=>a[3].buildingLoot.used[0].fragmentQuota++,a=>a[3].buildingLoot.remaining36++,a=>a[3].portals[0].seedExact+='1'
  ]){const a=sample();alter(a);assert.throws(()=>check(...a),assert.AssertionError,String(alter));}
});

test('recognize complete slices, conservative bypass, missing clips and pre-slice reports',()=>{
  const a=sample()
  assert.equal(check(...a).paletteWork,null)
  const work=a[0].aviary.paletteWork={templates:27,visits:243,fullPasses:0,before:6188724,after:687636}
  assert.equal(check(...a).paletteWork.after,687636)
  work.after--
  assert.throws(()=>check(...a),/incomplete aviary palette/)
  work.fullPasses++
  assert.equal(check(...a).paletteWork.fullPasses,1)
  work.before=50
  assert.throws(()=>check(...a),/invalid aviary/)
})
