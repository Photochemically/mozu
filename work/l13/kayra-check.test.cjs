'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {survey,output}=require('./kayra-map.cjs'),{check}=require('./kayra-check.cjs');
const {data:manifest,routes,fluids,component,nearby,unconfirmed,scratch,rawOrder}=survey(),res=path.dirname(output);
test('pinned native pools, compatible joints, double chests and occupied fixtures',()=>{
  assert.deepEqual(manifest,require(output));
  assert.equal(Object.keys(manifest.pins).length,19);
  assert.equal(Object.keys(manifest.variants).length,9);
  assert.equal(manifest.sockets.length,168);assert.deepEqual(manifest.inert,[[90,59,141]]);
  assert.equal(manifest.boxes.length,84);assert.equal(new Set(manifest.boxes.map(b=>b[3])).size,6);
  for(const half of ['left','right'])assert.equal(manifest.boxes.filter(b=>b[4]===half).length,5);
  assert.equal(manifest.fixtures.reduce((total,p)=>total+p[4].length,0),315);
  assert.equal(manifest.stock.bookshelf.count,9068);
  assert.deepEqual(fluids,{water:6740,lava:212,bubble_column:412,waterlogged:68});
});
test('raw file replay retains the complete tail after every dry prefix',()=>{
  assert.deepEqual(rawOrder,{calls:192,dry:544919,tail:691314,maxTail:18268,splitChunks:78});
  assert.equal(rawOrder.tail+rawOrder.dry,scratch.after);
  assert.ok(rawOrder.dry<=rawOrder.calls*3072&&rawOrder.dry>=rawOrder.calls*1024);
});

test('real keep palette clips scratch capacity and pins the obsolete vibration',()=>{
  assert.equal(scratch.visits,144);
  assert.equal(scratch.before,1236233*144);
  assert.equal(scratch.after,1236233);
  assert.ok(scratch.max<=16*16*250&&scratch.max>=Math.ceil(scratch.after/144));
  assert.equal(scratch.oldSensors,1);
});
test('four approaches, guarded ladders, different floors and all garrison origins',()=>{
  assert.deepEqual(routes,[4,4,4,4]);
  const audit=require('./audit/kayra-routes.json');
  assert.deepEqual({routes,component,nearby,unconfirmed},{routes:audit.routes,component:audit.component,nearby:audit.nearby,unconfirmed:audit.unconfirmed});
  assert.equal(component,53951);assert.equal(nearby,66);
  const cells=new Map(manifest.cells.map(([x,y,z,k])=>[[x,y,z].join(),k]));
  assert.equal(cells.size,968);
  for(const [x,y,z,d] of manifest.shafts){
    for(let dy=0;dy<=40;dy++){
      const at=(a,b)=>cells.get([x+a,y+dy,z+b].join());
      assert.equal(at(0,0),d<0?'ladder_north':'ladder_south');
      assert.ok(['light','back','support'].includes(at(0,-d)));
      for(const x of [1,-1])assert.ok(['wall','support'].includes(at(x,0)));
      assert.ok((dy<2||dy>=39)?at(0,d)==='air':['wall','support'].includes(at(0,d)));
    }
  }
  assert.equal(manifest.groups.length,12);
  assert.equal(new Set(manifest.groups.map(g=>g[0][1])).size,10);
  for(const g of manifest.groups)for(const [x,y,z] of g){
    assert.equal(y,g[0][1]);
    for(const [a,,b] of manifest.shafts)assert(Math.max(Math.abs(x-a),Math.abs(z-b))>5);
  }
});
test('512 trial is specific to the exploration dimension and is not a production override',()=>{
  const base=path.join(__dirname,'test-packs/tall-exploration/data');
  const def=require(path.join(base,'expedition_bridge/dimension_type/tall_exploration.json'));
  const dim='dimdoors/dimension/dungeon_pockets.json';
  assert.equal(require(path.join(base,dim)).type,'expedition_bridge:tall_exploration');
  assert.deepEqual([def.min_y,def.height,def.logical_height],[0,512,512]);
  assert(!fs.existsSync(path.join(res,'data',dim)));
});
test('limit surplus cargo without changing its model or introducing an item or Create pickup',()=>{
  const read=p=>JSON.parse(fs.readFileSync(path.join(res,p),'utf8'));
  for(const name of Object.keys(manifest.stock)){
    const k=name==='bookshelf'?'archive_shelf':(['bone_block','coal_block','gold_block'].includes(name)?'sky_':'keep_')+name;
    const variants=Object.values(read('assets/expedition_bridge/blockstates/'+k+'.json').variants);
    assert.equal(variants.length,name==='bone_block'?3:1);
    for(const {model} of variants){
      if(name==='bookshelf'){
        assert.equal(model,'expedition_bridge:block/archive_shelf');
        assert.equal(read('assets/expedition_bridge/models/block/archive_shelf.json').textures.books,'minecraft:block/bookshelf');
      }else assert.ok(model.startsWith('minecraft:block/'+name.replace(/^waxed_/,'')));
    }
    for(const lang of ['zh_cn','en_us'])assert.ok(read('assets/expedition_bridge/lang/'+lang+'.json')['block.expedition_bridge.'+k]);
    assert.ok(read('data/create/tags/blocks/non_movable.json').values.includes('expedition_bridge:'+k));
    for(const folder of ['data/expedition_bridge/loot_tables/blocks','assets/expedition_bridge/models/item'])
      assert.equal(fs.existsSync(path.join(res,folder,k+'.json')),false);
  }
});

function sample(t=5,r=0){
  const a=manifest,dimension='dimdoors:dungeon_pockets',target='dungeons_arise:keep_kayra',id='keep',
        root='dungeons_arise:chests/keep_kayra/keep_kayra_',seed='9134567890123456789',w=163,d=163;
  const place=([x,y,z])=>{
    const [u,v]=[[x,z],[d-z-1,x],[w-x-1,d-z-1],[z,w-x-1]][r];
    return {dimension,x:u-100,y:y+10,z:v+40};
  };

  const exits=a.doors.map(place),i=t-1;
  const stock=36*[92,118,178,262,364][i],base=36*[90,165,270,450,720][i],cap=36*[144,203,290,460,720][i];
  const build={reportSchema:1,state:'READY',portalPhaseAtFinish:'READY',structure:target,portal:id,seed,
    runtimeAcceptancePassed:false,plannedPieceCount:169,
    progress:{terrainBlocksWritten:1,structureChunksTotal:121,structureChunksPlaced:121,structureChunksIndexed:121,deferredFluidTicksRemaining:0},
    buildingBounds:{minX:-100,minY:10,minZ:40,maxX:62,maxY:259,maxZ:202},
    kayra:{height:512,slices:121,paletteBlocks:1236233,cages:168,paintings:20,frogs:t===1?24:0,boxes:84,
      checkedCells:968,guardSectors:12,plannedExits:exits,stock36:stock,potions:[17,26,43,60,77][i],
      rotation:['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'][r]}};
  const members=[0,18,36,47,60][i],elite=[0,0,0,4,6][i],boss=t===5?1:0;
  if(t>1)build.encounterBudget={siteSource:'kayra_v10',retainedHostiles:0,plannedPoints:members,budget:150,
    plannedMembers:members,placedMembers:members,placedRoles:{elite,boss,melee:members-elite-boss},
    fieldWings:a.groups.map((g,j)=>({available:6,placed:[...g.slice(0,4),[g[0][0]+3,g[0][1],g[0][2]]].slice(0,Math.floor((members+11-j)/12)).map(p=>{
      const {x,y,z}=place(p);return [x,y,z];
    })}))};
  const [x,y,z,table]=a.boxes.find(p=>p[3]===root+'treasure'),tables={};
  for(const p of a.boxes)tables[p[3]]=(tables[p[3]]||0)+1;
  const ledger={status:'registered',mode:'tiers',target,tier:t,truncated:false,signedSites:84,initial:{initialStock36:stock},
    kayra:{tables,allowance36:cap-base,gold_block:Math.max(0,t-3),coal_block:[0,0,1,1,2][i],
      bookshelf:[0,2,4,8,12][i],magma_block:4*i,raw_iron_block:Math.max(0,t-3),potions:[17,26,43,60,77][i],
      diamonds:[0,0,3,9,15][i],fragments:t===5?8:0},
    cap36:cap,gemCap:Math.floor(base/360),goods36:stock,gemDebits:0,supply36:0,remaining36:cap-stock,used:[],usedSites:0,pendingSites:0};
  const snapshot={reportSchema:2,source:'current_server_memory',scope:id,portalCount:1,runtimeAcceptancePassed:false,
    gameTime:100,ledgerLoadId:'A',buildingLoot:ledger,portals:[{id,structure:target,seedExact:seed,phase:'READY',
      selection:{id:'expedition_bridge:external_v10/keep_kayra',provider:'WDA',target},effectiveTier:t,
      destination:{dimension,arrival:exits[0],bounds:[-125,0,20,75,511,215]},exits}]};
  const opened=structuredClone(snapshot);
  opened.gameTime++;
  Object.assign(opened.buildingLoot,{used:[{...place([x,y,z]),table,goods36:63,gemPoints:1,diamondQuota:t>=3?1:0,
    fragmentQuota:0,finalized:true}],usedSites:1,gemDebits:1,goods36:stock+63,remaining36:cap-stock-99});

  return [build,structuredClone(snapshot),opened,{...structuredClone(opened),gameTime:200,ledgerLoadId:'B'}];
}
test('all rotations and tiers with before, first-open, restart and same-site evidence',()=>{
  for(let t=1;t<=5;t++)for(let r=0;r<4;r++){
    const args=sample(t,r),out=check(...args);
    assert.equal(out.inspectInGame.length,18);
    const p=out.inspectInGame[0];
    assert.deepEqual([p.x,p.y,p.z],[ [1,22,69],[33,22,141],[-39,22,173],[-71,22,101] ][r]);
    assert.equal(out.status,'CONSISTENT');assert.equal(out.runtimeAcceptancePassed,false);
    assert.equal(out.points.remaining,[52,85,112,198,356][t-1]-99/36);
    assert.equal(check(args[0],args[1]).comparison,'INITIAL_ONLY');
  }
});
test('a garrison may stand outside the keep wall only within its wing and pocket',()=>{
  const rows=sample();
  const point=rows[0].encounterBudget.fieldWings[5].placed[0];
  point[0]=-102;
  assert.doesNotThrow(()=>check(...rows));
  rows[1].portals[0].destination.bounds[0]=-101;
  assert.throws(()=>check(...rows));
  rows[1].portals[0].destination.bounds[0]=-125;
  point[0]=-121;
  assert.throws(()=>check(...rows));
});
test('reject wrong frame, duplicate guards, changed receipt, missing slices or forged quota',()=>{
  for(const edit of [
    ([b])=>b.kayra.slices--,([b])=>b.kayra.height=511,([b])=>b.kayra.frogs++,
    ([b])=>b.encounterBudget.fieldWings[1].placed[0][1]++,
    ([b])=>b.encounterBudget.fieldWings[0].placed[0]=b.encounterBudget.fieldWings[0].placed[1],
    ([b])=>b.plannedPieceCount--,([b])=>b.kayra.potions--,([b])=>b.progress.deferredFluidTicksRemaining++,
    ([,a])=>a.portals[0].exits.pop(),([,a])=>a.buildingLoot.kayra.allowance36++,
    ([,,a])=>a.buildingLoot.used[0].z++,([,,a])=>a.buildingLoot.used[0].fragmentQuota=1,
    ([,,,a])=>a.buildingLoot.remaining36++,([,,,a])=>a.buildingLoot.used[0].diamondQuota=0
  ]){const args=sample();edit(args);assert.throws(()=>check(...args));}
});
test('opening all 84 sites must preserve each wing and the two distinct metal allocations',()=>{
  const args=sample(),counts={};
  let full=0;
  const rows=manifest.boxes.map(([x,y,z,table])=>{
    const rank=counts[table]=(counts[table]??0)+1,treasure=table.endsWith('_treasure');
    return {x:x-100,y:y+10,z:z+40,table,goods36:0,gemPoints:0,diamondQuota:rank<=(treasure?3:2)?1:0,
      fragmentQuota:treasure&&rank===1&&++full<=2?4:0,finalized:true};
  });
  for(const a of args.slice(2)){
    const b=a.buildingLoot;
    Object.assign(b,{used:rows,usedSites:84,gemDebits:0,goods36:b.initial.initialStock36,
        remaining36:b.cap36-b.initial.initialStock36});
  }
  assert.equal(check(...args).opened,84);
  const [one,two]=rows.filter(p=>p.fragmentQuota);
  two.fragmentQuota=0;
  assert.throws(()=>check(...args));
  rows.find(p=>p!==one&&p.table===one.table).fragmentQuota=4;
  assert.throws(()=>check(...args));
});
test('short garrison or missing reload remains inconclusive',()=>{
  let a=sample();a[3].ledgerLoadId='A';assert.equal(check(...a).status,'INCOMPLETE');
  a=sample();const g=a[0].encounterBudget;
  g.placedMembers--;g.placedRoles.melee--;g.fieldWings[1].placed.pop();
  assert.equal(check(...a).status,'INCOMPLETE');
});

test('expanded keep checks the full cost, spacing and every reload edition',()=>{
  const [b,...states]=sample();
  const g=b.encounterBudget;
  for(const a of states)a.portals[0].selection.garrisonEdition=2;
  const roles={melee:38,ranged:18,mobile:9,elite:6,boss:1};
  Object.assign(g,{garrisonEdition:2,battlePoints:160,budget:154,reservedPoints:6,reinforcementWaves:2,
    retainedCost:1,deducted:0,positions:72,plannedMembers:72,placedMembers:72,unplacedMembers:0,plannedRoles:roles,
    placedRoles:roles,plannedMechanicPoints:26,placedMechanicPoints:26,plannedPoints:154,usedPoints:154,
    refundedPoints:0,fieldProbes:160,bossStatus:'placed'});
  for(const [i,w] of g.fieldWings.entries())
    w.placed=manifest.groups[i].map(([x,y,z])=>[x-100,y+10,z+40]);
  const result=check(b,...states);
  assert.equal(result.status,'CONSISTENT');
  assert.deepEqual(result.deployment.perWing,Array(12).fill(6));
  assert.equal(result.deployment.byY.length,10);
  assert.equal(result.allocation.missing,0);
  delete states[2].portals[0].selection.garrisonEdition;
  assert.throws(()=>check(b,...states),/驻军版本/);
  g.usedPoints--;
  assert.throws(()=>check(b,states[0]));
  g.usedPoints++;
  g.fieldWings[0].placed[4]=[...g.fieldWings[0].placed[5]];
  g.fieldWings[0].placed[4][2]++;
  assert.throws(()=>check(b,states[0]));
});

test('compare the same keep guard before opening any boxes and separate the wake cause',()=>{
  const {compareWake}=require('./kayra-check.cjs');
  const [b,a]=sample(5,0);
  const y=b.encounterBudget.fieldWings[0].placed[0][1];
  a.portals[0].destination.nativePocketId=7;
  a.pocketPopulation={available:true,loadedOnly:true,fieldWatch:[
    {unit:'keep-1',startY:y,currentY:y,waiting:true,noAI:true,signal:'WAIT'}]};
  const z=structuredClone(a);
  z.gameTime++;
  const unit=z.pocketPopulation.fieldWatch[0];
  Object.assign(unit,{waiting:false,noAI:false,signal:'VISIBLE'});
  const result=compareWake(b,a,z);
  assert.equal(result.compared,1);
  assert.equal(result.bySignal.VISIBLE,1);assert.equal(result.runtimeAcceptancePassed,false);
  unit.signal='NEAR';assert.equal(compareWake(b,a,z).bySignal.VISIBLE,0);
  unit.unit='different';assert.throws(()=>compareWake(b,a,z),/同一批/);
  unit.unit='keep-1';
  z.gameTime=1;assert.throws(()=>compareWake(b,a,z),/时间倒退/);
  z.gameTime=102;
  z.portals[0].destination.nativePocketId=8;
  assert.throws(()=>compareWake(b,a,z));
});
