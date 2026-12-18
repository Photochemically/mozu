'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {site,scan,validate,capture}=require('./capture.cjs');
const id='dungeons_arise:merchant_campsite', location=id+'/test';
const table='dungeons_arise:chests/merchant_campsite/merchant_campsite_map';
const bounds=[-32,10,-32,-1,20,-1];
const element={location,projection:'rigid',processors:'minecraft:empty',element_type:'minecraft:single_pool_element'};
const part={rotation:'NONE',PosX:-21,PosY:12,PosZ:-10,pool_element:element};
const m={Schema:1,StructureStart:{id,Children:[part]},BuildingBounds:bounds};
const containers=()=>[{pos:[0,0,0],id:'minecraft:chest',table}];
const box={x:-21,y:12,z:-10,id:'minecraft:chest',LootTable:table};
test('all native rotations and the stable pre-building surface are respected',()=>{
  for(const [rotation,[x,z]] of Object.entries({NONE:[2,3],CLOCKWISE_90:[-3,2],CLOCKWISE_180:[-2,-3],COUNTERCLOCKWISE_90:[3,-2]})){
    assert.deepEqual(site({...part,rotation},[2,1,3],17),[-21+x,13,-10+z]);
  }
  assert.deepEqual(site({...part,pool_element:{projection:'terrain_matching'}},[0,1,0],17),[-21,17,-10]);
});
test('negative chunks, adjacent pockets and absent or changed tables stay separate',()=>{
  const check=boxes=>scan(m,containers,(x,z)=>x===-2 && z===-1?boxes:[]);
  assert.deepEqual(check([box,{...box,x:-33}]).verified,{[table]:1});
  assert.equal(check([{...box,LootTable:undefined,Items:[]}]).noTable,1);
  assert.equal(check([{...box,LootTable:'wrong'}]).changed,1);
  assert.equal(check([{...box,Items:[]}]).changed,1);
  assert.equal(check([{...box,id:'minecraft:barrel'}]).changed,1);
  assert.equal(check([box,box]).extra,1);
  assert.equal(check([]).missing,1);
  assert.throws(()=>scan({...m,StructureStart:{id,Children:[part,part]}},containers,()=>[]),/Ambiguous/);
});
test('only a matching READY report, ledger, reservation, tier and complete index can corroborate a layout',()=>{
  const rec={Phase:'READY',Structure:id,Id:[0,0,0,0],Seed:'12',Selection:{Tier:2},
    Destination:{Pocket:1,Bounds:bounds,Dimension:'dimdoors:dungeon_pockets'}};
  const manifest={...m,Portal:rec.Id,PortalRecord:{...rec,Phase:'RESERVED'},Seed:rec.Seed};
  const bb={minX:-32,minY:10,minZ:-32,maxX:-1,maxY:20,maxZ:-1};
  const report={reportSchema:1,seed:'12',state:'READY',portalPhaseAtFinish:'READY',portal:'0'.repeat(32),structure:id,
    reservedBounds:bb,buildingBounds:bb,plannedPieceCount:1,
    progress:{structureChunksTotal:4,structureChunksPlaced:4,structureChunksIndexed:4}};
  validate(manifest,rec,report);
  assert.throws(()=>validate(manifest,rec,{...report,seed:'13'}));
  assert.throws(()=>validate(manifest,{...rec,Phase:'FAILED'},report));
  assert.throws(()=>validate(manifest,{...rec,Seed:'13'},report));
  assert.throws(()=>validate(manifest,{...rec,Selection:{Tier:3}},report));
  assert.throws(()=>validate(manifest,rec,{...report,portal:'1'.repeat(32)}));
  assert.throws(()=>validate(manifest,rec,{...report,progress:{...report.progress,structureChunksIndexed:3}}));
});
if(process.env.MOZU_L13_WORLD)test('closed marked world reproduces the anonymized intake exactly',()=>{
  assert.deepEqual(capture(process.env.MOZU_L13_WORLD),require('./observed.json'));
});
