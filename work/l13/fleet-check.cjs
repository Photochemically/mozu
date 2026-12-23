'use strict';
// Compare one completed build with its own initial audit. Opening and reload are a separate three-snapshot check.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const cabin=require('./structure-review/fleet-cabin.json');
const hulls=require('./bridge/src/main/resources/fleet-v4.json').maps;
// Non-binding guide. Only project hidden sites when one audited orientation matches the live footprint and landing.
function guide(target,bounds,landing){
  const name=target.split(':')[1],site=cabin.sites[name],matches=[];
  if(!site||!bounds)return {status:'unmatched'};
  const {minX,minY,minZ,maxX,maxY,maxZ}=bounds;
  if(![minX,minY,minZ,maxX,maxY,maxZ].every(Number.isSafeInteger)||maxY-minY!==47)return {status:'unmatched'};
  for(const [r,p] of cabin.landings[name].entries()){
    if(maxX-minX!==(r%2?30:62)||maxZ-minZ!==(r%2?62:30))continue;
    function world([x,y,z]){
      for(let i=0;i<r;i++)[x,z]=[-z,x];
      return {x:x+(r===1||r===2?maxX:minX),y:y+minY,z:z+(r>=2?maxZ:minZ)};
    }
    const at=world(p);
    if(at.x!==landing.x||at.y!==landing.y||at.z!==landing.z)continue;
    const route=site.routes[p.join()].interactive;
    const manual=hulls[target].boxes.filter(b=>route.manual.includes(b.slice(0,3).join()))
        .map(b=>({...world(b),table:b[4]}));
    matches.push({status:'projected_only',rotation:r,estimatedNear:route.near,manual});
  }
  return matches.length===1?matches[0]:{status:'unmatched'};
}
const specs={
  'born_in_chaos_v1:observation_tower_plains':[[0,1,2,3,4],1,3,5,600],
  'dungeons_arise:illager_corsair':[[0,1,3,6,13],16,1,15,477],
  'dungeons_arise:illager_galley':[[0,1,3,6,8],11,1,11,0],
  'dungeons_arise:undead_pirate_ship':[[0,1,3,9,22],30,6,28,531]
};
function check(build,a){
  assert.ok(build.reportSchema===1&&build.runtimeAcceptancePassed===false&&build.state==='READY'&&build.portalPhaseAtFinish==='READY');
  assert.ok(a.reportSchema===2&&a.source==='current_server_memory'&&a.runtimeAcceptancePassed===false);
  assert.ok(a.scope&&a.scope===build.portal&&a.portalCount===1&&a.portals.length===1);
  const p=a.portals[0],tier=p.effectiveTier,target=p.structure;
  assert.ok(p.id===a.scope&&p.phase==='READY'&&p.destination?.dimension==='dimdoors:dungeon_pockets');
  const dark=target==='born_in_chaos_v1:dark_tower_plain';
  assert.ok(Number.isInteger(tier)&&tier>=1&&tier<=5&&(dark||Object.hasOwn(specs,target)));
  assert.ok(typeof p.seedExact==='string'&&p.seedExact===build.seed&&build.structure===target);
  const [crew,pieces,cages,boxes,stock]=dark?[[0,2,5,8,11],1,8,9,[675,1107,2547,4059,4059][tier-1]]:specs[target];
  const tower=pieces===1,f=build.fleet;
  assert.ok(p.selection.target===target&&p.selection.provider===(tower?'BIC':'WDA'));
  assert.equal(p.selection.id,'expedition_bridge:external_v'+(dark?5:4)+'/'+target.split(':')[1]);
  assert.equal(build.plannedPieceCount,pieces);
  assert.equal(f.tier,tier);
  assert.equal(f.retained,crew[tier-1]);
  assert.equal(f.boundCages,cages);
  assert.equal(f.checkedBoxes,boxes);
  if(!tower){
    assert.ok(Number.isInteger(f.steps)&&f.steps>=4&&f.steps<=129);
    assert.ok(Number.isInteger(f.supports)&&f.supports>=0&&f.supports<=3*f.steps);
    assert.ok(Number.isInteger(f.deckCells)&&f.deckCells>=8&&f.deckCells<=256);
    const lo=p.destination.bounds.slice(0,3),hi=p.destination.bounds.slice(3);
    for(const end of [f.shore,f.landing])
      assert.ok([end.x,end.y,end.z].every((v,i)=>Number.isInteger(v)&&v>=lo[i]&&v<=hi[i]));
    const dx=Math.abs(f.landing.x-f.shore.x),dz=Math.abs(f.landing.z-f.shore.z);
    assert.ok(dx*dz===0&&dx+dz===f.steps-1&&f.landing.y>=f.shore.y&&f.landing.y-f.shore.y<=16);
  }else assert.equal(f.steps,undefined);
  const plan=build.encounterBudget;
  if(tier===1)assert.equal(plan,undefined);
  else{
    assert.equal(plan.retainedHostiles,f.retained);
    assert.equal(plan.retainedCost,dark?tier-1:tower?3:2);
    assert.equal(plan.deducted,plan.retainedCost*f.retained);
    assert.equal(plan.reinforcementWaves,Math.max(0,tier-3));
    assert.equal(plan.reservedPoints,3*plan.reinforcementWaves);
    assert.equal(plan.budget,plan.deducted+[1,3,6,10][tier-2]);
    assert.equal(plan.battlePoints,plan.budget+plan.reservedPoints);
    assert.ok(plan.deducted<=plan.usedPoints&&plan.usedPoints<=plan.plannedPoints&&plan.plannedPoints<=plan.budget);
    assert.equal(plan.refundedPoints,plan.plannedPoints-plan.usedPoints);
  }
  const b=a.buildingLoot;
  assert.equal(f.settlementEnabled,true,'未启用分级试验，无法核验整栋预算');
  assert.equal(f.stock36,stock);
  assert.ok(b.status==='registered'&&b.mode==='tiers'&&b.target===target&&b.tier===tier);
  assert.equal(b.signedSites,boxes);
  const mix=dark?{'minecraft:chests/basic_chest':2,'minecraft:chests/chest_level_1':3,
    'minecraft:chests/chest_level_2':2,'minecraft:chests/chest_level_3':2}:
    tower?{'minecraft:chests/basic_chest':4,'minecraft:chests/chest_level_1':1}:{};
  if(!tower)for(const [,,,,table] of hulls[target].boxes)mix[table]=(mix[table]||0)+1;
  assert.deepEqual(b.signedTables,mix);
  assert.equal(b.salvageIncluded36,dark?207:tower?72:stock);
  assert.equal(b.truncated,false);
  assert.equal(b.pendingSites,0);
  assert.deepEqual(b.used,[]);
  assert.equal(b.initial.initialStock36,stock);
  assert.equal(b.usedSites,0,'首份快照请在打开任何箱位前导出');
  assert.equal(b.remaining36+stock,b.cap36);
  assert.equal(b.cap36,[1620,2970,4860,8100,12960][tier-1]);
  return {target,tier,pieces,cages,boxes,crew:f.retained,landing:f.landing,remaining36:b.remaining36,
    cabin:tower?undefined:guide(target,build.buildingBounds,f.landing),
    traversalVerified:false,cageSpawnVerified:false,runtimeAcceptancePassed:false};
}
module.exports={check,specs,guide};
if(require.main===module){
  assert.equal(process.argv.length,4,'node fleet-check.cjs wda-build.json initial.json');
  console.log(JSON.stringify(check(...process.argv.slice(2).map(f=>parse(fs.readFileSync(f,'utf8')))),null,2));
}
