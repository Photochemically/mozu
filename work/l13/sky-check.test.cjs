'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect,output,dirs,solid}=require('./sky-map.cjs'),{check}=require('./sky-check.cjs');
const source=inspect(),manifest=require(output),res=path.dirname(output);
test('original WDA definitions, pools, templates and cargo tables reproduce every pin and fixture',()=>{
  for(const [ship,n] of Object.entries({rider:[18,8,4,10,9,0,338],conqueror:[14,4,4,12,16,0,321],challenger:[22,6,2,33,12,2,692]})){
    const {data:a}=source[ship];
    assert.deepEqual(a,manifest[ship]);
    assert.deepEqual(['pins','origins','roots','sockets','boxes','protect','cells'].map(k=>Object.keys(a[k]).length),n);
    const boxes=new Set(a.boxes.map(p=>p.slice(0,3).join()));
    assert.equal(boxes.size,n[4]);
    for(const p of a.protect)assert(boxes.has(p.join()));
    for(const side of ['left','right'])assert.equal(a.boxes.filter(p=>p[5]===side).length,ship==='conqueror'?0:1);
  }
});
test('hull fits native jigsaw radius and each interior child fits just one parent',()=>{
  for(const {data:a,grid} of Object.values(source)){
    for(const name of a.roots){
      const b=a.origins[name];
      for(const i of [0,2]){
        const center=b[i]+Math.floor(b[i+3]/2);
        assert.ok(Math.max(center,a.size[i]-center)<=113);
      }
    }
    const spans=Object.values(a.origins),filled=new Set();
    for(const [x,y,z,,actor] of a.sockets){
      const matches=spans.filter(b=>[x,y,z].every((v,i)=>v>=b[i]&&v<b[i]+b[i+3]));
      assert.equal(matches.length,1);
      const end=y+(actor?3:1);
      assert(end<matches[0][1]+matches[0][4]);
      for(let level=actor?y+1:y;level<=end;level++){
        const slot=[x,level,z].join();
        assert(!filled.has(slot));filled.add(slot);
      }
    }
    for(const [x,y,z,role] of a.cells)if(role==='support')
      assert.match(grid.get([x,y,z].join()).s,/^(spruce|oak|dark_oak)_planks$/);
  }
});
// Conservative grid model. The stowed landing door is a blocker. Stair/slab surfaces
// are approximated by their upper cell; player motion and use of doors still need a live test.
function explore({data,grid},from){
  const blocked=new Set(data.doors.map(String));
  const at=(x,y,z)=>grid.get([x,y,z].join());
  const block=(...p)=>at(...p)?.s;
  const free=(...p)=>!block(...p)||/(_button|_door|_sign|ladder|_carpet|_banner)$/.test(block(...p));
  function can(x,y,z){
    if(!free(x,y,z)||!free(x,y+1,z)||blocked.has([x,y,z].join()))return false;
    const floor=block(x,y-1,z);
    return block(x,y,z)==='ladder'||solid(floor)||floor&&/(_slab|_stairs)$/.test(floor);
  }
  const seen=new Map(),q=[from];
  assert(can(...from));
  seen.set(String(from),0);
  for(const p of q){
    const [x,y,z]=p;
    for(const [dx,dz] of [...dirs,[0,0]])for(const dy of [0,1,-1]){
      const r=[x+dx,y+dy,z+dz];
      if(seen.has(String(r))||!can(...r))continue;
      if(dy>0&&!free(x,y+2,z)||dy<0&&!free(r[0],y+1,r[2]))continue;
      if(!dx&&!dz&&block(x,y,z)!=='ladder'&&block(...r)!=='ladder')continue;
      if(dy>0&&at(x,y-1,z)?.pr?.type==='bottom'&&solid(block(r[0],y,r[2])))continue;
      seen.set(String(r),seen.get(String(p))+1);q.push(r);
    }
  }
  const unreachable=data.boxes.filter(([u,v,w])=>!q.some(([x,y,z])=>Math.abs(x-u)+Math.abs(z-w)<=2&&Math.abs(y-v)<=1));
  const steps=data.doors.slice(data.docks.length).map(([x,y,z])=>Math.min(...dirs.map(([a,b])=>seen.get([x+a,y,z+b].join())??Infinity)));
  return {seen,unreachable,steps};
}
test('each boarding ramp reaches every retreat and the other dock, without bridging',()=>{
  for(const [ship,obj] of Object.entries(source)){
    const {docks}=obj.data;
    for(const d of docks){
      const {steps,seen,unreachable}=explore(obj,d.slice(0,3));
      assert.deepEqual(steps,ship==='rider'?[28,32]:ship==='conqueror'?[18,38]:d===docks[0]?[58,85]:[65,34]);
      assert.deepEqual(unreachable.map(p=>p.slice(0,3)),ship==='challenger'?[[25,9,57]]:[]);
      for(const other of docks)assert.equal(seen.get(other.slice(0,3).join()),other===d?0:51);
    }
  }
});
test('limit surplus cargo without changing its model or introducing an item or Create pickup',()=>{
  const read=p=>JSON.parse(fs.readFileSync(path.join(res,p),'utf8'));
  for(const name of ['gold_block','coal_block','bone_block']){
    const k='sky_'+name;
    const variants=Object.values(read('assets/expedition_bridge/blockstates/'+k+'.json').variants);
    assert.equal(variants.length,name==='bone_block'?3:1);
    for(const {model} of variants)assert.ok(model.startsWith('minecraft:block/'+name));
    for(const lang of ['zh_cn','en_us'])assert.ok(read('assets/expedition_bridge/lang/'+lang+'.json')['block.expedition_bridge.'+k]);
    assert.ok(read('data/create/tags/blocks/non_movable.json').values.includes('expedition_bridge:'+k));
    for(const folder of ['data/expedition_bridge/loot_tables/blocks','assets/expedition_bridge/models/item'])
      assert.equal(fs.existsSync(path.join(res,folder,k+'.json')),false);
  }
});
function sample(ship,t=5,r=0){
  const a=manifest[ship],dimension='dimdoors:dungeon_pockets',target='dungeons_arise:heavenly_'+ship,id='air',
        root='dungeons_arise:chests/heavenly_'+ship+'/heavenly_'+ship+'_',seed='9134567890123456789';
  const [w,h,d]=a.size,rx=r%2?d:w,rz=r%2?w:d;
  const place=([x,y,z])=>{
    const [u,v]=[[x,z],[d-z-1,x],[w-x-1,d-z-1],[z,w-x-1]][r];
    return {dimension,x:u-100,y:y+10,z:v+40};
  };
  const exits=a.doors.map(place),ri=ship==='rider',ch=ship==='challenger',i=t-1;
  const stock=36*(ri?[182,182,200,245,290][i]:ch?67:[0,6,12,24,36][i]);
  const base=36*(ch?[90,165,270,450,720]:[60,110,180,300,480])[i];
  const cap=ri?[210,230,260,336,480][i]*36:base;
  const build={reportSchema:1,state:'READY',portalPhaseAtFinish:'READY',structure:target,portal:id,seed,
    runtimeAcceptancePassed:false,plannedPieceCount:ri?18:ch?39:16,
    progress:{terrainBlocksWritten:0,structureChunksTotal:81,structureChunksPlaced:81,structureChunksIndexed:81,deferredFluidTicksRemaining:0},
    buildingBounds:{minX:-100,minY:10,minZ:40,maxX:rx-101,maxY:h+9,maxZ:rz+39},
    airship:{ship,root:a.roots[r%a.roots.length],cages:ri?10:ch?26:12,actors:ch?[0,1,3,5,7][i]:0,
      boxes:a.boxes.length,overlapSkips:ch?2:0,checkedCells:a.cells.length,plannedExits:exits,stock36:stock,
      rotation:['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'][r]}};
  const [x,y,z,table]=a.boxes.find(p=>p[3]===root+'treasure'),tables={};
  for(const p of a.boxes)tables[p[3]]=(tables[p[3]]||0)+1;
  const ledger={status:'registered',mode:'tiers',target,tier:t,truncated:false,signedSites:a.boxes.length,initial:{initialStock36:stock},
    airship:{ship,tables,allowance36:cap-base,gold_block:ri?Math.max(0,t-3):0,coal_block:ri?Math.max(0,t-2):0,
      bone_block:ri||ch?0:[0,2,4,8,12][i],diamonds:(ri?[0,0,1,2,2]:ch?[0,0,3,7,10]:[0,0,2,4,5])[i],
      fragments:(ri?[0,0,0,0,0]:ch?[0,0,1,3,7]:[0,0,1,2,2])[i]},
    cap36:cap,gemCap:Math.floor(base/360),goods36:stock,gemDebits:0,supply36:0,remaining36:cap-stock,used:[],usedSites:0,pendingSites:0};
  const snapshot={reportSchema:2,source:'current_server_memory',scope:id,portalCount:1,runtimeAcceptancePassed:false,
    gameTime:100,ledgerLoadId:'A',buildingLoot:ledger,portals:[{id,structure:target,seedExact:seed,phase:'READY',
      selection:{id:'expedition_bridge:external_v9/heavenly_'+ship,provider:'WDA',target},effectiveTier:t,
      destination:{dimension,arrival:exits[0],bounds:[-125,0,20,75,122,215]},exits}]};
  const opened=structuredClone(snapshot);
  opened.gameTime++;
  Object.assign(opened.buildingLoot,{used:[{...place([x,y,z]),table,goods36:63,gemPoints:1,diamondQuota:t>=3?1:0,
    fragmentQuota:!ri&&t>=3?1:0,finalized:true}],usedSites:1,gemDebits:1,goods36:stock+63,remaining36:cap-stock-99});
  return [build,structuredClone(snapshot),opened,{...structuredClone(opened),gameTime:200,ledgerLoadId:'B'}];
}
test('four orientations, five tiers, opening and reload retain the same account',()=>{
  for(const ship of Object.keys(manifest))for(let t=1;t<=5;t++)for(let r=0;r<4;r++){
    const a=sample(ship,t,r),out=check(...a);
    assert.equal(out.status,'CONSISTENT');assert.equal(out.runtimeAcceptancePassed,false);
    assert.equal(out.budget36.openedGoods,63);assert.equal(out.traversalVerified,false);
    assert.equal(check(...a.slice(0,2)).comparison,'INITIAL_ONLY');
  }
});

test('reject shifted decks, wrong tickets, budget drift and mismatched crews',()=>{
  for(const change of [
    ([b])=>b.buildingBounds.maxZ++,([b])=>b.airship.actors--,([b])=>b.airship.cages--,
    ([b])=>b.airship.root='other',([b])=>b.airship.plannedExits[1].y++,
    ([,a])=>a.portals[0].destination.arrival.x++,([,a])=>a.buildingLoot.airship.allowance36++,
    ([,a])=>a.buildingLoot.initial.initialStock36++,([,,a])=>a.buildingLoot.used[0].z++,
    ([,,a])=>a.buildingLoot.used[0].fragmentQuota=2,([,,,a])=>a.buildingLoot.remaining36++,
    ([,,,a])=>a.portals[0].seedExact='0',([,,,a])=>a.buildingLoot.used[0].diamondQuota=0
  ]){
    const a=sample('challenger');change(a);assert.throws(()=>check(...a));
  }
});
test('same ledger load or pending open is inconclusive',()=>{
  let a=sample('rider');
  a[3].ledgerLoadId='A';
  assert.equal(check(...a).status,'INCOMPLETE');
  a=sample('conqueror');
  for(const {buildingLoot:b} of a.slice(2)){b.used[0].finalized=false;b.pendingSites=1;}
  assert.equal(check(...a).status,'INCOMPLETE');
});
test('whole ship counts cannot hide a transfer from the theater to the treasury',()=>{
  const a=sample('challenger');
  const tables=manifest.challenger.boxes,rows=[];
  let stage=0,treasure=0;
  for(const [x,y,z,table] of tables){
    let fragmentQuota=0;
    if(table.endsWith('_theater'))fragmentQuota=stage++===0?4:0;
    if(table.endsWith('_treasure'))fragmentQuota=treasure++<3?1:0;
    rows.push({x:x-100,y:y+10,z:z+40,table,goods36:0,gemPoints:0,
      diamondQuota:table.endsWith('_supply')?0:1,fragmentQuota,finalized:true});
  }
  for(const {buildingLoot:b} of a.slice(2)){
    rows[0].goods36=63;rows[0].gemPoints=1;b.used=structuredClone(rows);b.usedSites=rows.length;
  }
  assert.equal(check(...a).opened,12);
  for(const {buildingLoot:b} of a.slice(2)){
    b.used.find(p=>p.fragmentQuota===4).fragmentQuota=0;
    b.used.find(p=>p.table.endsWith('_treasure')&&!p.fragmentQuota).fragmentQuota=4;
  }
  assert.throws(()=>check(...a));
});
