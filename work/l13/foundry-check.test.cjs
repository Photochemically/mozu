'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs');
const {inspect,output}=require('./foundry-map.cjs'),{check}=require('./foundry-check.cjs');
const audit=inspect();
test('all 47 original pieces, seven source pools and native generator match signed evidence',()=>{
  assert.deepEqual(audit.data,JSON.parse(fs.readFileSync(output,'utf8')));
  const stock=require('./bridge/src/main/resources/b4/foundry-stock-v1.json');
  assert.equal(audit.raw.size,47);
  let boxes=0,cages=0;
  for(const [id,part] of Object.entries(audit.data.parts)){
    assert.deepEqual(['ancient_debris','gold_block','gold_ore'].map(k=>part.sites.filter(s=>s[4]==='minecraft:'+k).length),stock[id]);
    boxes+=part.sites.filter(s=>s[3]==='box').length;
    cages+=part.sites.filter(s=>s[3]==='cage').length;
  }
  assert.equal(boxes,13);assert.equal(cages,8);
});
test('original shaft walls, water, lava, both horizontal decks and mechanisms are distinct',()=>{
  const t=audit.raw.get('dungeons_arise:foundry/foundry_crossing_start_0');
  const cells=new Map(t.blocks.map(b=>[b.pos.join(),t.palette[b.state].Name.slice(10)]));
  const at=(x,y,z)=>cells.get([x,y,z].join());
  assert.equal(at(6,1,13),'lava');
  assert.equal(at(15,2,15),'water');
  for(let y=2;y<=31;y++){
    assert.equal(at(6,y,13),y===31?'red_terracotta':'air');
    if(y<28)for(const [x,z] of [[6,12],[6,14],[7,13]])assert.equal(at(x,y,z),'air');
    else assert.equal(at(7,y,13),'gray_terracotta');
  }
  for(const y of [3,32]){
    const ports=t.blocks.filter(b=>b.pos[1]===y&&b.nbt?.final_state==='minecraft:air');
    assert.equal(ports.length,4);
    for(const [x,z] of [[4,13],[5,13]])assert.equal(at(x,y,z),'air');
  }
  for(const [id,count] of [['dispenser',4],['lever',4],['campfire',4],['lava',520]])
    assert.equal([...cells.values()].filter(x=>x===id).length,count);
});
test('28 open main sockets keep two clear blocks; the two caps remain sealed',()=>{
  let ports=0,lava=0;
  const caps=[];
  for(const [id,t] of audit.raw){
    if(t.blocks.some(b=>t.palette[b.state].Name==='minecraft:lava'))lava++;
    if(id.includes('foundry_corridor_terminator_')){
      const cap=t.blocks.find(b=>b.nbt?.name==='dungeons_arise:foundry_corridor');
      caps.push(cap.nbt.final_state);
    }
    if(!id.includes('foundry_corridor_')||t.size[0]!==31||t.size[2]!==31)continue;
    const cells=new Map(t.blocks.map(b=>[b.pos.join(),t.palette[b.state].Name]));
    for(const port of t.blocks.filter(b=>b.nbt?.name==='dungeons_arise:foundry_corridor')){
      const [x,y,z]=port.pos;
      assert.equal(port.nbt.final_state,'minecraft:air');
      assert.equal(cells.get([x,y+1,z].join()),'minecraft:air');
      assert.equal(cells.get([x,y-1,z].join()),'minecraft:red_terracotta');
      ports++;
    }
  }
  assert.deepEqual(caps.sort(),['minecraft:obsidian','minecraft:polished_basalt']);
  assert.equal(ports,28);assert.equal(lava,17);
});
function reports(){
  const dimension='dimdoors:dungeon_pockets',target='dungeons_arise:foundry',site=(x,y,z)=>({dimension,x,y,z});
  const exits=[site(0,50,0),site(-37,55,0),site(45,21,0)];
  const table='dungeons_arise:chests/foundry/foundry_treasure';
  const f={stock36:1440,original36:2160,debris:4,goldBlocks:0,goldOre:0,spawners:7,tables:{[table]:2}};
  const build={reportSchema:1,runtimeAcceptancePassed:false,state:'READY',portalPhaseAtFinish:'READY',portal:'A',
    structure:target,seed:'123',plannedPieceCount:25,
    foundry:{...f,shaftFoot:{x:3,y:21,z:0},upperSteps:50,lowerSteps:42,rotation:'NONE',plannedExits:exits},
    buildingBounds:{minX:-53,minY:10,minZ:-40,maxX:64,maxY:70,maxZ:40},
    progress:{terrainBlocksWritten:12345,structureChunksTotal:8,structureChunksPlaced:8,structureChunksIndexed:8,deferredFluidTicksRemaining:0}};
  function snap(i){
    const portal={id:'A',phase:'READY',effectiveTier:5,seedExact:'123',structure:target,
      selection:{id:'expedition_bridge:external_v6/foundry',target,provider:'WDA'},
      destination:{dimension,arrival:exits[0],bounds:[-90,-30,-80,100,115,80]},exits:exits.slice().reverse()};
    const used=i?[{table,x:40,y:21,z:1,goods36:36,gemPoints:4,fragmentQuota:0,diamondQuota:6,finalized:true}]:[];
    return structuredClone({reportSchema:2,source:'current_server_memory',scope:'A',portalCount:1,portals:[portal],
      runtimeAcceptancePassed:false,gameTime:100+i,ledgerLoadId:i===2?'y':'x',
      buildingLoot:{mode:'tiers',status:'registered',target,tier:5,cap36:25920,remaining36:24480-(i?180:0),
        signedSites:2,truncated:false,usedSites:used.length,used,pendingSites:0,initial:{initialStock36:1440},
        foundry:{...f,chestFragments:0,chestDiamonds:9},goods36:1440+(i?36:0),gemDebits:i?4:0,gemCap:108,supply36:0}});
  }
  return [build,snap(0),snap(1),snap(2)];
}
test('single initial snapshot and reload are evidence, never gameplay acceptance',()=>{
  const args=reports();
  assert.equal(check(...args.slice(0,2)).status,'CONSISTENT');
  const result=check(...args);
  assert.equal(result.status,'CONSISTENT');assert.equal(result.opened,1);
  assert.equal(result.runtimeAcceptancePassed,false);
  args[3].ledgerLoadId='x';
  assert.equal(check(...args).status,'INCOMPLETE');
});
test('reject clipped assembly, mixed builds, bad landings, extra exits or pending fluid ticks',()=>{
  for(const edit of [a=>a[0].progress.structureChunksIndexed--,a=>a[0].progress.deferredFluidTicksRemaining++,
    a=>a[0].foundry.shaftFoot.x++,a=>a[0].buildingBounds.maxY=110,a=>a[1].portals[0].exits.pop(),
    a=>a[0].portal='B',a=>a[0].foundry.lowerSteps=0,a=>a[1].portals[0].destination.arrival.z++]) {
    const a=reports();edit(a);assert.throws(()=>check(...a));
  }
});
test('reject changed stock, unknown tables, double spending and refreshed chests',()=>{
  for(const edit of [b=>b.remaining36++,b=>b.foundry.chestFragments++,b=>b.used[0].table='minecraft:chests/simple_dungeon',
    b=>b.used[0].fragmentQuota++,b=>b.used[0].x++,b=>b.used.push(b.used[0]),b=>b.initial.initialStock36++]) {
    const a=reports();edit(a[3].buildingLoot);assert.throws(()=>check(...a));
  }
});
