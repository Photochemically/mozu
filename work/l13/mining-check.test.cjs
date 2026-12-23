'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect,output}=require('./mining-map.cjs'),{check}=require('./mining-check.cjs');
const audit=inspect(),res=path.dirname(output);
test('all native pieces and both pools match the assembly manifest',()=>{
  assert.deepEqual(audit.data,JSON.parse(fs.readFileSync(output,'utf8')));
  const sites=Object.values(audit.data.parts).flatMap(p=>p.sites);
  const count=k=>sites.filter(row=>row[3]===k).length;
  assert.equal(count('chest'),1);assert.equal(count('barrel'),11);assert.equal(count('cage'),4);
  assert.equal(count('powered_rail'),120);assert.equal(count('rail'),37);
  assert.equal(count('coal_ore'),31);assert.equal(count('iron_ore'),52);
  assert.equal(count('bubble_base'),2);assert.equal(count('magma_block'),322);
  for(const t of audit.raw.values())assert.equal(t.entities.length,0);
});
test('each tunnel has a continuous track bed, level sockets, a separate loading point and a clear overhead envelope',()=>{
  let sockets=0,slopes=0;
  for(const [id,t] of audit.raw){
    const {platform,sites}=audit.data.parts[id];
    if(!platform)continue;
    const cells=new Map(t.blocks.map(b=>[b.pos.join(),t.palette[b.state]]));
    const at=(x,y,z)=>cells.get([x,y,z].join());
    const track=sites.filter(s=>s[3].endsWith('rail'));
    const rail=(x,y,z)=>track.some(([a,b,c])=>a===x&&b===y&&c===z);
    const [x,y,z]=platform[1];
    assert.ok(!track.some(([a,b,c])=>Math.abs(a-x)+Math.abs(c-z)<2));
    assert.equal(at(x,y,z).Name,'minecraft:air');
    for(const b of t.blocks.filter(b=>b.nbt?.pool?.endsWith('_main'))){
      const [x,y,z]=b.pos;
      assert.equal(b.nbt.final_state,'minecraft:air');assert.ok(rail(x,y-1,z));sockets++;
    }
    for(const [x,y,z,,shape] of track){
      assert.ok(['minecraft:spruce_planks','minecraft:spruce_log','minecraft:spruce_slab'].includes(at(x,y-1,z).Name));
      assert.notEqual(at(x,y-1,z).Properties?.type,'bottom');
      for(let i=1;i<=3;i++)assert.ok(['minecraft:air','minecraft:jigsaw'].includes(at(x,y+i,z).Name));
      if(shape.startsWith('ascending')){
        assert.equal(shape,'ascending_west');assert.ok(rail(x-1,y+1,z)&&rail(x+1,y,z));slopes++;
      }
    }
    for(const [x,y,z] of sites.filter(s=>s[3]==='bubble_base'))
      assert.equal(at(x,y+1,z).Name,'minecraft:bubble_column');
  }
  assert.equal(sockets,9);assert.equal(slopes,7);
});
test('mine track variants cover every turn and power state with no custom items or loot tables',()=>{
  const read=p=>JSON.parse(fs.readFileSync(path.join(res,p),'utf8'));
  const tag=read('data/minecraft/tags/blocks/rails.json');
  assert.equal(tag.replace,false);
  assert.deepEqual(tag.values,['expedition_bridge:mine_rail','expedition_bridge:mine_powered_rail']);
  const shapes=['east_west','north_south',...['north','east','west','south'].map(x=>'ascending_'+x)];
  for(const key of ['mine_rail','mine_powered_rail','mine_magma']){
    const variants=read('assets/expedition_bridge/blockstates/'+key+'.json').variants;
    const states=key==='mine_magma'?['']:key==='mine_rail'?
      [...shapes,'north_east','south_west','south_east','north_west'].map(x=>'shape='+x):
      [false,true].flatMap(power=>shapes.map(x=>'powered='+power+',shape='+x));
    assert.deepEqual(Object.keys(variants).sort(),states.sort());
    for(const [state,v] of Object.entries(variants)){
      if(key==='mine_magma'){assert.equal(v.model,'minecraft:block/magma_block');continue;}
      const shape=state.split('shape=')[1];
      const suffix=shape.startsWith('ascending_')?(/north|east/.test(shape)?'_raised_ne':'_raised_sw'):
        shapes.includes(shape)?'':'_corner';
      const name=key.slice(5)+(state.startsWith('powered=true')?'_on':'')+suffix;
      assert.equal(v.model,'expedition_bridge:block/mine_'+name);
      assert.deepEqual(read('assets/expedition_bridge/models/block/mine_'+name+'.json'),
        {parent:'minecraft:block/'+name,render_type:'minecraft:cutout'});
    }
    for(const lang of ['zh_cn','en_us'])assert.ok(read('assets/expedition_bridge/lang/'+lang+'.json')['block.expedition_bridge.'+key]);
    for(const folder of ['data/expedition_bridge/loot_tables/blocks','assets/expedition_bridge/models/item'])
      assert.equal(fs.existsSync(path.join(res,folder,key+'.json')),false);
  }
});
function reports(){
  const dimension='dimdoors:dungeon_pockets',target='dungeons_arise:mining_system',site=(x,y,z)=>({dimension,x,y,z});
  const exits=[site(0,28,0),site(-37,21,0),site(45,21,0)];
  const table='dungeons_arise:chests/mining_system/mining_system_treasure';
  const segments={straight:1,triple:0,turn:1,descent:1,cages:3};
  const kept={iron:12,coal:10,rails:12,powered:4,torches:14,bread:7};
  const stock36=203*36;
  const f={tier:5,stock36,segments,kept,rails:19,poweredRails:78,ironOre:36,coalOre:25,
    carts:1,bubbleBases:2,mineMagma:322,tables:{[table]:1,[table.replace('treasure','barrels')]:7}};
  const build={reportSchema:1,runtimeAcceptancePassed:false,state:'READY',portalPhaseAtFinish:'READY',portal:'A',
    structure:target,seed:'123',plannedPieceCount:6,
    mining:{...f,steps:[0,48,56],cartSite:site(33,21,2),toCart:52,plannedExits:exits,lowY:21,highY:28,verifiedRails:97},
    buildingBounds:{minX:-53,minY:10,minZ:-40,maxX:64,maxY:70,maxZ:40},
    progress:{terrainBlocksWritten:12345,structureChunksTotal:8,structureChunksPlaced:8,structureChunksIndexed:8,deferredFluidTicksRemaining:0}};
  function snap(i){
    const portal={id:'A',phase:'READY',effectiveTier:5,seedExact:'123',structure:target,
      selection:{id:'expedition_bridge:external_v7/mining_system',target,provider:'WDA'},
      destination:{dimension,arrival:exits[0],bounds:[-90,-30,-80,100,115,80]},exits:exits.slice().reverse()};
    const used=i?[{table,x:40,y:21,z:1,goods36:36,gemPoints:4,finalized:true}]:[];
    return structuredClone({reportSchema:2,source:'current_server_memory',scope:'A',portalCount:1,portals:[portal],
      runtimeAcceptancePassed:false,gameTime:100+i,ledgerLoadId:i===2?'y':'x',
      buildingLoot:{mode:'tiers',status:'registered',target,tier:5,cap36:25920,remaining36:25920-stock36-(i?180:0),
        signedSites:8,truncated:false,usedSites:used.length,used,pendingSites:0,initial:{initialStock36:stock36},
        mining:f,mineCart:{state:'loaded',x:33,y:21,z:2,originalContents:!i,atBerth:true,empty:!!i},
        goods36:stock36+(i?36:0),gemDebits:i?4:0,gemCap:108,supply36:0}});
  }
  return [build,snap(0),snap(1),snap(2)];
}
test('after collection a moved cart must retain the signed original berth within the same pocket',()=>{
  const a=reports();
  for(const s of a.slice(2))Object.assign(s.buildingLoot.mineCart,{x:34,z:3,atBerth:false,berth:[33,21,2]});
  assert.equal(check(...a).status,'CONSISTENT');
  a[3].buildingLoot.mineCart.berth[2]++;
  assert.throws(()=>check(...a),/原泊位/);
  a[3].buildingLoot.mineCart.berth[2]--;
  a[3].buildingLoot.mineCart.x=999;
  assert.throws(()=>check(...a));
});
test('initial and reopened records distinguish first payout from a second debit',()=>{
  const a=reports();
  const first=check(...a.slice(0,2));
  assert.equal(first.status,'CONSISTENT');
  assert.equal(first.comparison,'INITIAL_ONLY');
  assert.deepEqual(first.points,{total:720,prepaid:203,openedGoods:0,gems:0,remaining:517});
  const r=check(...a);assert.equal(r.status,'CONSISTENT');assert.equal(r.opened,1);
  assert.equal(r.comparison,'INITIAL_TAKEN_RELOADED');
  assert.deepEqual(r.points,{total:720,prepaid:203,openedGoods:1,gems:4,remaining:512});
  assert.equal(r.budget36.remaining,512*36);
  assert.equal(r.trackRise,7);assert.equal(r.runtimeAcceptancePassed,false);
});
test('unloaded cart, missing restart or unsettled claim cannot certify delivery',()=>{
  for(const edit of [a=>a[2].buildingLoot.mineCart={state:'not_loaded_or_removed'},a=>a[3].ledgerLoadId='x',
    a=>{for(const s of a.slice(2)){s.buildingLoot.used[0].finalized=false;s.buildingLoot.pendingSites=1;}}]){
    const a=reports();edit(a);assert.equal(check(...a).status,'INCOMPLETE');
  }
});
test('reject altered topology, wrong mine, changed freight, stock or duplicate payment',()=>{
  for(const edit of [a=>a[0].mining.verifiedRails--,a=>a[0].mining.highY++,a=>a[0].plannedPieceCount++,
    a=>a[0].mining.steps.pop(),a=>a[0].progress.deferredFluidTicksRemaining++,a=>a[1].scope='B',
    a=>a[1].buildingLoot.remaining36++,a=>a[1].buildingLoot.mining.kept.coal++,
    a=>{for(const s of a.slice(1))delete s.buildingLoot.mining.segments;},
    a=>{for(const s of a.slice(1))delete s.buildingLoot.mining.carts;},
    a=>a[3].buildingLoot.mineCart.originalContents=true,a=>a[3].buildingLoot.used[0].x++,
    a=>a[1].buildingLoot.mineCart.z++,a=>a[3].buildingLoot.mineCart.state='identity_mismatch',a=>a[2].buildingLoot.initial.initialStock36--]){
    const a=reports();edit(a);assert.throws(()=>check(...a));
  }
});
