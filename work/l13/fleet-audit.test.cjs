'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict'),test=require('node:test');
const {survey,output}=require('./fleet-audit.cjs');
const {check,specs}=require('./fleet-check.cjs');
test('35 份资源与船体接点、原表、乘客和折算物资均可从锁定原件复算',()=>{
  const actual=survey();
  assert.deepEqual(actual,JSON.parse(fs.readFileSync(output)));
  assert.equal(Object.keys(actual.pins).length,35);
  const values={coal_block:36,hay_block:9,player_head:9,dispenser:18,bookshelf:18};
  for(const [target,map] of Object.entries(actual.maps)){
    const [crew,pieces,cages,boxes,stock]=specs[target];
    assert.equal(map.boxes.length,boxes);
    assert.equal(map.joints.length+2,pieces);
    assert.equal(new Set(map.joints.map(j=>j.slice(0,3).join())).size,map.joints.length);
    const spawners=map.joints.filter(j=>Object.values(map.children).find(o=>o.socket===j[3]).cage);
    assert.equal(spawners.length,cages);
    assert.equal(map.joints.length-cages,crew[4]);
    const occupied=new Set();
    for(const [x,y,z,key] of map.joints){
      const child=Object.values(map.children).find(c=>c.socket===key);
      for(let i=0;i<(child.cage?2:3);i++){
        const pos=[x,y+i,z].join();
        assert.ok(x>=0&&x<63&&z>=0&&z<31&&y>=0&&y+i<48,'Outside hull '+pos);
        assert.ok(!occupied.has(pos),'Overlapping native attachments '+pos);
        occupied.add(pos);
      }
    }
    assert.equal(map.salvage.reduce((n,s)=>n+values[s[3].split(':')[1]],0),stock);
  }
  assert.deepEqual(Object.values(actual.maps['dungeons_arise:undead_pirate_ship'].children)
    .flatMap(c=>c.passengers).sort(),['minecraft:parrot','minecraft:silverfish','minecraft:skeleton']);
});
function reports(target,tier){
  const [crew,pieces,cages,boxes,stock]=specs[target],tower=pieces===1;
  const n=crew[tier-1],cost=tower?3:2,spent=n*cost,budget=spent+[0,1,3,6,10][tier-1],waves=Math.max(0,tier-3);
  const build={reportSchema:1,runtimeAcceptancePassed:false,state:'READY',portalPhaseAtFinish:'READY',portal:'p',
    seed:'1111111111111111111',structure:target,plannedPieceCount:pieces,fleet:{tier,retained:n,boundCages:cages,
    checkedBoxes:boxes,settlementEnabled:true,stock36:stock}};
  if(!tower)Object.assign(build.fleet,{shore:{x:0,y:10,z:5},landing:{x:10,y:14,z:5},steps:11,supports:25,deckCells:13});
  if(tier>1)build.encounterBudget={budget,battlePoints:budget+3*waves,reinforcementWaves:waves,reservedPoints:3*waves,
    retainedHostiles:n,retainedCost:cost,deducted:spent,usedPoints:budget,plannedPoints:budget,refundedPoints:0};
  const cap36=[1620,2970,4860,8100,12960][tier-1];
  const signedTables=tower?{'minecraft:chests/basic_chest':4,'minecraft:chests/chest_level_1':1}:{};
  if(!tower)for(const [,,,,table] of require('./bridge/src/main/resources/fleet-v4.json').maps[target].boxes)
    signedTables[table]=(signedTables[table]||0)+1;
  const a={reportSchema:2,source:'current_server_memory',runtimeAcceptancePassed:false,scope:'p',portalCount:1,
    portals:[{id:'p',effectiveTier:tier,structure:target,phase:'READY',seedExact:build.seed,
      selection:{id:'expedition_bridge:external_v4/'+target.split(':')[1],provider:tower?'BIC':'WDA',target},
      destination:{dimension:'dimdoors:dungeon_pockets',bounds:[0,0,0,80,80,80]}}],
    buildingLoot:{status:'registered',mode:'tiers',tier,target,initial:{initialStock36:stock},signedSites:boxes,
      usedSites:0,used:[],pendingSites:0,truncated:false,signedTables,salvageIncluded36:tower?72:stock,remaining36:cap36-stock,cap36}};
  return [build,a];
}
test('20 扇固定门均检查生成证据和独立预算，不冒充实机通过',()=>{
  for(const target of Object.keys(specs))for(let tier=1;tier<=5;tier++){
    const data=reports(target,tier);
    assert.equal(check(...data).runtimeAcceptancePassed,false);
    data[1].buildingLoot.remaining36++;
    assert.throws(()=>check(...data));
  }
});
test('断船、异门、原笼缺失、跨级漏扣和未启用分级试验均拒收',()=>{
  for(const alter of [b=>b.plannedPieceCount--,b=>b.fleet.boundCages--,b=>b.fleet.retained--,
    b=>b.fleet.landing.z++,b=>b.fleet.landing.x=200,b=>b.encounterBudget.deducted--,
    b=>b.fleet.settlementEnabled=false,b=>b.seed='1111111111111111112',b=>b.portal='other',
    (b,a)=>a.buildingLoot.signedTables={},(b,a)=>a.buildingLoot.salvageIncluded36=0,(b,a)=>a.buildingLoot.pendingSites++]){
    const data=reports('dungeons_arise:undead_pirate_ship',5);
    alter(...data);
    assert.throws(()=>check(...data));
  }
});
