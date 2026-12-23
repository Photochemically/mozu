'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs');
const {pumpkin,foundry}=require('./dark-check.cjs');
const {survey,output,prices}=require('./foundry-stock.cjs');
test('foundry nested rolls and optional tags match all original prices',()=>{
  const table=prices();
  assert.equal(Object.keys(table).length,118);
  assert.equal(table['minecraft:gold_block'],9*table['minecraft:gold_ingot']);
  assert.equal(table['minecraft:netherite_ingot'],4*table['minecraft:netherite_scrap']);
  assert.deepEqual(table,require('./bridge/src/main/resources/b4/foundry-prices-v1.json'));
});
const {check}=require('./fleet-check.cjs');
const base={reportSchema:2,source:'current_server_memory',ledgerLoadId:'load1',gameTime:7,runtimeAcceptancePassed:false};
test('47 original templates, no guessed physical count and all six exact table references',()=>{
  const {pieces,boxes,unreferenced}=survey();
  assert.deepEqual(pieces,JSON.parse(fs.readFileSync(output,'utf8')));
  assert.equal(Object.keys(pieces).length,47);
  assert.deepEqual(Object.values(boxes).sort(),[1,1,2,2,3,4]);
  assert.deepEqual(unreferenced,['dungeons_arise:foundry/foundry_corridor_pedestal_4',
    'dungeons_arise:foundry/foundry_corridor_terminator_0']);
  assert.deepEqual(pieces['dungeons_arise:foundry/foundry_passage_5_straight_debris'],[6,0,4]);
});
test('foundry report keeps physical stock separate and refuses partial groups or duplicated quotas',()=>{
  const b={family:'foundry',grade:5,id:'vanilla/dungeons_arise:foundry/3/-1',foundryDebris:6,
    foundryGoldOre:4,foundryGoldBlocks:0,foundryStock36:3024,sites:2,share36:36,budget36:72,
    foundryScrapUnits:0,foundryLooseDiamonds:3};
  const e={host:'minecraft:overworld',profile:'foundry',root:'dungeons_arise:chests/foundry/foundry_normal',
    mode:'SURVEY',state:'PENDING',building:b};
  const r={...base,scope:'all_instances',exteriorLoot:[{...e,sample:'a'},{...e,sample:'b'}]};
  assert.equal(foundry(r).reservations[b.id].diamonds,6);
  for(const change of [{foundryScrapUnits:1},{foundryLooseDiamonds:7},{foundryStock36:360},{budget36:144}]){
    const bad=structuredClone(r);
    bad.exteriorLoot[1].building={...b,...change};
    assert.throws(()=>foundry(bad));
  }
  r.exteriorLoot.pop();assert.throws(()=>foundry(r));
});
function altar(branch){
  const type='born_in_chaos_v1:'+(branch==='LORD'?'lord_pumpkinhead_head':'pumpkinhead');
  const encounterId='bic_pumpkin_'+branch.toLowerCase();
  const a={branch,state:'JOINED',encounterId,rootUuid:'r',defeated:true,acceptedHeadDeathUuid:'h',
    stageAdmissions:[{role:'HEAD',entityUuid:'h',status:'JOINED',type}],
    rewardV1:{type,head:'h',stage:'FINAL',cancelledAtObservation:false,proposedItems:{'born_in_chaos_v1:bagof_candy':1}}};
  const p={id:'p',phase:'READY',effectiveTier:5,selection:{id:'expedition_bridge:acceptance/bic_pumpkin_v'},
    structure:'born_in_chaos_v1:infernal_pumpkin',destination:{dimension:'dimdoors:dungeon_pockets'},
    recordedDefeatedBossIds:[encounterId],pumpkinTrigger:a};
  const r={...base,scope:'p',portalCount:1,portals:[p]};
  return [r,{...structuredClone(r),ledgerLoadId:'load2'}];
}
test('pumpkin branches require matching final receipts across actual reload and never imply pickup',()=>{
  for(const branch of ['LORD','SIR']){
    const reports=altar(branch);
    assert.equal(pumpkin(reports).status,'STABLE_PROPOSAL');
    assert.equal(pumpkin(reports).pickupVerified,false);
    for(const edit of [a=>a.rewardV1.head='other',a=>a.rewardV1.stage='DEATH_ACCEPTED',
        a=>a.rewardV1.proposedItems={},a=>a.defeated=false,a=>delete a.rewardV1]){
      const bad=structuredClone(reports);
      edit(bad[1].portals[0].pumpkinTrigger);assert.throws(()=>pumpkin(bad));
    }
    assert.throws(()=>pumpkin([reports[0],reports[0]]));
    for(const r of reports)r.portals[0].pumpkinTrigger.rewardV1.cancelledAtObservation=true;
    assert.equal(pumpkin(reports).status,'CANCELLED');
  }
});
test('dark V5 distinguishes all five budgets from the legacy tower, before any chest opens',()=>{
  const target='born_in_chaos_v1:dark_tower_plain';
  for(let tier=1;tier<=5;tier++){
    const stock=[675,1107,2547,4059,4059][tier-1],n=[0,2,5,8,11][tier-1],cost=tier-1,waves=Math.max(0,tier-3);
    const budget=[0,3,13,30,54][tier-1],cap36=[1620,2970,4860,8100,12960][tier-1];
    const build={reportSchema:1,runtimeAcceptancePassed:false,state:'READY',portalPhaseAtFinish:'READY',portal:'tower',
      seed:'123',structure:target,plannedPieceCount:1,fleet:{tier,retained:n,boundCages:8,checkedBoxes:9,settlementEnabled:true,stock36:stock}};
    if(tier>1)build.encounterBudget={budget,battlePoints:budget+3*waves,retainedCost:cost,deducted:n*cost,retainedHostiles:n,
      reinforcementWaves:waves,reservedPoints:3*waves,usedPoints:budget,plannedPoints:budget,refundedPoints:0};
    const a={...base,scope:'tower',portalCount:1,portals:[{id:'tower',phase:'READY',effectiveTier:tier,structure:target,
      seedExact:'123',selection:{target,id:'expedition_bridge:external_v5/dark_tower_plain',provider:'BIC'},
      destination:{dimension:'dimdoors:dungeon_pockets'}}],
      buildingLoot:{tier,target,status:'registered',mode:'tiers',signedSites:9,salvageIncluded36:207,
        signedTables:{'minecraft:chests/basic_chest':2,'minecraft:chests/chest_level_1':3,
          'minecraft:chests/chest_level_2':2,'minecraft:chests/chest_level_3':2},
        pendingSites:0,truncated:false,initial:{initialStock36:stock},used:[],usedSites:0,cap36,remaining36:cap36-stock}};
    assert.equal(check(build,a).crew,n);
    a.portals[0].selection.id='expedition_bridge:acceptance/bic_dark_tower_v';
    assert.throws(()=>check(build,a));
  }
});
