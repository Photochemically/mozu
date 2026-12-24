'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),{randomUUID}=require('node:crypto');
const {reference,houseFor,cherry}=require('./field-landmarks.cjs');
const {replay}=require('./field-survey.cjs');
const {triplet}=require('./routing-pair.fixtures.cjs');
const {scout}=require('./routing-lab.cjs');
const {inspect,verify}=require('./field-route.cjs');
const {careerRoot,parse}=require('./field-check.cjs');
const slot=r=>r.towerRouting.comparison.chunks[0].slots[0];
const seeds={outfitter:'-9223372036854775801',electrician:'-9223372036854775786',machinist:'-9223372036854775782',
  gunsmith:'-9223372036854775760',engineer:'-9223372036854775619'};
function fixture(job='engineer',seed=seeds[job]){
  const [control,routed]=triplet(),q=routed.towerRouting.comparison,portal=slot(routed).id;
  const structure='dungeons_arise:small_prairie_house',runId=randomUUID();
  for(const r of [control,routed])Object.assign(slot(r),{job,predictedMap:structure});
  const entrance={dimension:'minecraft:overworld',x:-5,y:75,z:5};
  const pre={id:portal,doorType:'CHERRY',phase:'NEW',seedExact:seed,entrance};
  routed.portals=[pre];
  const house=houseFor(job,seed),grave='grave_nino_4416',refs=reference(),h=refs.get(house);
  const plots=[house,grave].map((id,i)=>({id,origin:{x:i?8:34,y:80-refs.get(id).buried,z:i?33:9}}));
  const point=([x,y,z])=>({x:x+34,y:y+80-h.buried,z:z+9});
  const bits=Buffer.alloc(146);
  for(let z=25;z<34;z++)for(let x=0;x<9;x++)bits[(z*35+x)>>3]|=1<<((z*35+x)&7);
  const window={x:8,y:80,z:8,width:35,depth:35,open:bits.toString('base64')};
  const trace={portal,pocket:17,seed,run:runId,resident:randomUUID(),plots,station:point(h.station.at(-1))};
  const build={portal,runId,structure,seed,state:'READY',portalPhaseAtFinish:'READY',runtimeAcceptancePassed:false,reportSchema:1,
    buildingBounds:{minX:20,minY:80,minZ:20,maxX:30,maxY:90,maxZ:30},
    reservedBounds:{minX:0,minY:0,minZ:0,maxX:100,maxY:180,maxZ:100},
    field:{edition:'grass_v1',ground:1225,usable:81,chancePerTenThousand:661,window,planned:[grave],placed:[grave],
      obstructed:[],job,house,residentAdded:true,budgeted:true,unfunded:['grave_somfunambulist'],exhausted:[],trace}};
  const field={house,credits:1,graves:[grave],crates:2,opened:2,house36:108,fixed36:468,terrain36:81,crate36:216,total36:873};
  const careerSites=h.crates.map(d=>({...point(d),used:true}));
  const sites=plots.map(({id})=>{
    const r=refs.get(id),markers={};
    for(const [k,n] of Object.entries(r.counts))markers[k]={matched:n,expected:n,changed:0,unloaded:0};
    return {id,stone:r.stone,markers,examples:[]};
  });
  const {physical,pendingChunk,decision,attempted,...draw}=slot(routed);
  const source={schema:1,pair:q.pair,side:q.side,seedGroup:q.seedGroup,session:q.session,attempted,slot:{...draw,phase:'READY'}};
  const career={poi:'OCCUPIED',capacity:1,free:0,status:'SEEN',profession:'immersiveengineering:'+job,tagged:true,
    insideHouse:true,insidePocket:true,position:[37,80,13],bound:true,persistent:true,offers:2,used:0,refills:1,lastRefill:905};
  const player=randomUUID();
  const a={reportSchema:2,scope:portal,portalCount:1,source:'current_server_memory',gameTime:1000,ledgerLoadId:routed.ledgerLoadId,
    catalogEnabled:false,naturalEntrancesEnabled:false,
    onlinePlayers:[{id:player,alive:true,position:{dimension:'dimdoors:dungeon_pockets',x:36,y:80,z:13}}],
    runtimeAcceptancePassed:false,portals:[{...structuredClone(pre),phase:'READY',structure,effectiveTier:1,
      selection:{field:job,provider:'WDA',target:structure},participants:[{player,presence:'ACTIVE',temporarilyInLivingSpace:false}],
      destination:{dimension:'dimdoors:dungeon_pockets',nativePocketId:17,bounds:[0,0,0,100,180,100]}}],
    buildingLoot:{status:'registered',tier:1,target:structure,field,signedSites:3,careerSites,
      used:[72,144].map((goods36,i)=>({...careerSites[i],table:careerRoot,goods36,gemPoints:0})),
      goods36:873,gemDebits:0,supply36:0,cap36:1080,remaining36:207},
    fieldInspection:{schema:1,source,trace:structuredClone(trace),status:'OBSERVED',sites,career,runtimeAcceptancePassed:false}};
  const again=structuredClone(a);
  again.ledgerLoadId=randomUUID();again.fieldInspection.source.session=randomUUID();
  return [control,routed,build,a,again];
}
test('44 pinned originals independently reproduce the observed landmark set',()=>{
  const refs=[...reference().values()];
  assert.equal(refs.length,44);
  assert.equal(refs.reduce((n,r)=>n+Object.values(r.counts).reduce((x,y)=>x+y,0),0),5122);
  assert.equal(new Set(refs.filter(x=>x.stone).map(x=>x.stone)).size,19);
  assert.equal(refs.reduce((n,r)=>n+r.station.length,0),35);
  assert.equal(refs.reduce((n,r)=>n+(r.counts.STOCK||0),0),38);
  assert.equal(houseFor('engineer','927'),'snowy_engineer');
  assert.deepEqual(cherry('-9223372036854775808'),{job:'electrician',map:'dungeons_arise:monastery',house:'snowy_electrician'});
});
test('three placements match the Java survey including random draws, shuffle, spacing and buried origin',()=>{
  const map={x:-50,y:68,z:-80,width:40,depth:40,open:Buffer.alloc(200,255).toString('base64')};
  const r=replay(map,5,'1',[],1600);
  assert.equal(r.usable,1600);assert.equal(r.chance,9000);
  assert.deepEqual(r.plots,[
    {id:'grave_memesus',origin:{x:-38,y:66,z:-50}},
    {id:'grave_the_gentleman_frog',origin:{x:-26,y:67,z:-60}},
    {id:'grave_2_dling',origin:{x:-50,y:67,z:-65}}
  ]);
  assert.deepEqual(r.draws.map(x=>x.roll),[5923,1348,943]);
  assert.equal(replay({...map,open:''},5,'1',[],1600).usable,0);
  assert.throws(()=>replay({...map,width:2000000},5,'1',[],1600));
  assert.throws(()=>replay({...map,open:'AA=='},5,'1',[],1600));
  assert.throws(()=>replay({...map,width:1,depth:3,open:'CA=='},5,'1',[],3));
  assert.throws(()=>replay(map,5,'1',[],1599));
});
test('occupation and footprint predictions remain independent from both in-game snapshots',()=>{
  const args=fixture(),[a,b,build]=args;
  const {id,x,z,door,spaced,alternates,job,predictedMap:map}=slot(b);
  const h={id,x,z,job,map,house:'snowy_engineer',roll:354};
  const w={centerX:-1,centerZ:0,slots:[{id,x,z,door,spaced,alternates}],careers:[h]};
  const layout={schema:1,pair:a.towerRouting.comparison.pair,windows:[w]};
  assert.ok(verify(...args,layout).entry.layout);
  h.roll++;assert.throws(()=>verify(...args,layout));h.roll--;
  h.job='outfitter';assert.throws(()=>verify(...args,layout));h.job=job;
  build.field.window.open='';assert.throws(()=>verify(...args));
  assert.throws(()=>verify(...fixture('engineer',seeds.machinist)));
});
test('optional extra windows cover the missing professions without changing the first three comparison centers',()=>{
  const windows=scout('-9303127',true);
  assert.deepEqual(windows.slice(0,3).map(w=>[w.blockX,w.blockZ]),[[4232,5512],[3336,3080],[4616,2952]]);
  assert.deepEqual(new Set(windows.flatMap(w=>w.careers.filter(x=>x.central).map(x=>x.job))),new Set(Object.keys(seeds)));
  for(const [i,w] of windows.entries()){
    for(const c of w.careers)assert.ok(w.slots.some(s=>s.id===c.id&&s.door==='CHERRY'&&s.spaced));
    for(const v of windows.slice(0,i))assert.ok(Math.max(Math.abs(w.centerX-v.centerX),Math.abs(w.centerZ-v.centerZ))>=36);
  }
});
test('all professions, both halves, negative long seeds and roaming after reload',()=>{
  for(const job of ['engineer','electrician','machinist','gunsmith','outfitter']){
    const args=fixture(job);
    Object.assign(args[4].fieldInspection.career,{insideHouse:false,position:[45,80,45]});
    const reports=args.map(r=>parse(JSON.stringify(r).replace(/"seed":"(-\d+)"/g,'"seed":$1')));
    const out=verify(...reports);
    assert.deepEqual(out.pending,[]);assert.deepEqual(out.changed,[]);
    assert.equal(out.reload.career.home,false);assert.equal(out.runtimeAcceptancePassed,false);
    assert.equal(out.career.job,job);
  }
});
test('no fixture, manual door, reused area, different map, arrival or foreign session can stand in for a natural visit',()=>{
  for(const mutate of [
    ([a])=>a.towerRouting.comparison.chunks[0].fresh=false,
    ([,r])=>slot(r).decision='UNOBSERVED',([,r])=>r.portals[0].phase='READY',
    ([,r])=>r.portals[0].entrance.x++,([,r])=>r.portals[0].seedExact='2',
    ([,,,a])=>a.fieldInspection.source.attempted=false,([,,,a])=>a.fieldInspection.source.slot.id=randomUUID(),
    ([,,,a])=>a.fieldInspection.source.slot.predictedMap='dungeons_arise:monastery',
    ([,,,a])=>a.fieldInspection.source.pair=randomUUID(),([,,,a])=>a.fieldInspection.source.slot.placedX++,
    ([,,,a])=>a.portals[0].participants[0].presence='ENTERING',([,,,a])=>a.portals[0].participants[0].temporarilyInLivingSpace=true,
    ([,,,a])=>a.fieldInspection.source.session=randomUUID(),([,,,a])=>a.portals[0].selection.field='outfitter',
    ([,,,a])=>a.onlinePlayers[0].position.x=200,([,,,a])=>a.onlinePlayers[0].id=randomUUID(),
    ([,,,a])=>a.onlinePlayers[0].position.dimension='minecraft:overworld',([,,,a])=>a.catalogEnabled=true
  ]){const args=fixture();mutate(args);assert.throws(()=>verify(...args));}
});
test('independent build ID, station, footprint, tombstone variant, container count and resident identity',()=>{
  for(const mutate of [
    (b,a)=>a.fieldInspection.status='NO_RECEIPT',(b,a)=>a.portals[0].destination.nativePocketId++,
    (b,a)=>a.fieldInspection.trace.resident=randomUUID(),b=>b.runId=randomUUID(),
    (b,a)=>a.fieldInspection.sites[1].stone='born_in_chaos_v1:tombstone_orion',
    (b,a)=>a.fieldInspection.sites[0].markers.STATION.expected--,(b,a)=>delete a.fieldInspection.sites[1].markers.STOCK,
    (b,a)=>a.fieldInspection.sites[0].markers.SHELL.matched++,
    (b,a)=>a.buildingLoot.careerSites[0].z++,(b,a)=>a.buildingLoot.used[0].x++,
    (b,a)=>a.buildingLoot.careerSites[1].used=false,
    (b,a)=>a.portals[0].destination.bounds[3]=30
  ]){const [,,b,a]=fixture('gunsmith');mutate(b,a);assert.throws(()=>inspect(b,a));}
  for(const mutate of [t=>t.station.x+=3,t=>t.plots[1].origin.y++,t=>t.plots[1].origin.x=11,t=>t.plots.pop()]){
    const [,,b,a]=fixture();mutate(b.field.trace);mutate(a.fieldInspection.trace);assert.throws(()=>inspect(b,a));
  }
});
test('unloaded, changed, not seen, unclaimed and uninitialized remain distinct',()=>{
  const [,,b,a]=fixture('electrician'),o=a.fieldInspection,c=o.career;
  Object.assign(o.sites[0].markers.STATION,{matched:1,unloaded:1});
  Object.assign(o.sites[1].markers.MEMORIAL,{matched:0,changed:1});
  Object.assign(c,{offers:-1,used:-1,refills:0,poi:'UNCLAIMED',bound:false});delete c.lastRefill;
  const r=inspect(b,a);
  assert.equal(r.pending.length,3);
  assert.deepEqual(r.changed,['grave_nino_4416/MEMORIAL','UNCLAIMED','bound']);
  o.career={poi:'UNLOADED',status:'NOT_SEEN'};
  assert.ok(inspect(b,a).pending.includes('尚未找到原村民'));
});
test('fresh snapshot required on restart, original resident, no lost refill and no second charge',()=>{
  for(const mutate of [
    (a,d)=>d.ledgerLoadId=a.ledgerLoadId,(a,d)=>d.fieldInspection.source.session=a.fieldInspection.source.session,
    (a,d)=>d.fieldInspection.career.lastRefill--,(a,d)=>d.fieldInspection.career.lastRefill=2000,
    (a,d)=>d.fieldInspection.trace.resident=randomUUID(),(a,d)=>d.portals[0].destination.bounds[4]++,
    (a,d)=>{const l=d.buildingLoot;l.remaining36--;l.goods36++;l.used[0].goods36++;l.field.crate36++;l.field.total36++;},
    (a,d)=>{d.buildingLoot.used[0].goods36++;d.buildingLoot.used[1].goods36--;}
  ]){const args=fixture();mutate(...args.slice(3));assert.throws(()=>verify(...args));}
  assert.ok(verify(...fixture().slice(0,4)).pending.includes('待重载复核'));
});
test('an occupied grave does not become a phantom charge or a successful grave sample',()=>{
  const [,,b,a]=fixture(),f=b.field,l=a.buildingLoot;
  f.obstructed=f.placed;f.placed=[];f.trace.plots.pop();a.fieldInspection.trace.plots.pop();a.fieldInspection.sites.pop();
  Object.assign(l.field,{graves:[],credits:0,fixed36:0,terrain36:0,total36:324});
  l.goods36=324;l.remaining36=756;
  assert.ok(inspect(b,a).pending.some(x=>x.includes('无实落墓地')));
  f.obstructed=[];assert.throws(()=>inspect(b,a));
});
test('first visit, untouched crates and a later refill precede a clean restart',()=>{
  const args=fixture(),before=structuredClone(args[3]),l=before.buildingLoot,c=before.fieldInspection.career;
  Object.assign(c,{offers:-1,used:-1,refills:0});delete c.lastRefill;
  before.gameTime=720;
  l.careerSites.forEach(s=>s.used=false);
  l.used=[];l.goods36-=216;l.remaining36+=216;
  Object.assign(l.field,{opened:0,crate36:0,total36:657});
  const run=()=>verify(...args,undefined,before);
  assert.deepEqual(run().pending,[]);
  c.trades=0;
  const [now,later]=args.slice(3,5).map(r=>r.fieldInspection.career);
  now.trades=0;later.trades=0;
  assert.ok(run().pending.includes('未记录到实际成交'));
  for(const r of [now,later])Object.assign(r,{trades:1,lastTrade:800});
  assert.deepEqual(run().pending,[]);
  now.lastTrade=later.lastTrade=906;
  assert.ok(run().pending.includes('未观察到首次入门后的新补货'));
  now.lastTrade=800;later.trades=0;delete later.lastTrade;
  assert.throws(run,/成交记录回退/);
  Object.assign(later,{trades:1,lastTrade:800});
  before.gameTime=905;assert.ok(run().pending.includes('未观察到首次入门后的新补货'));
  before.gameTime=1000;assert.throws(run);
  before.gameTime=720;before.ledgerLoadId=randomUUID();assert.throws(run);
});
test('a valid non-cherry plot without a draw has no resident, chest or grave claim',()=>{
  const [,,build,a]=fixture(),f=build.field,p=a.portals[0],o=a.fieldInspection;
  p.doorType='OAK';p.effectiveTier=2;p.selection.field='grass_v1';
  delete f.job;delete f.house;delete f.residentAdded;
  delete f.trace.resident;delete f.trace.station;f.trace.plots=[];
  f.planned=[];f.placed=[];f.unfunded=[];f.window.open='';f.usable=f.chancePerTenThousand=0;
  o.sites=[];delete o.career;o.trace=structuredClone(f.trace);delete a.buildingLoot;
  const result=inspect(build,a);
  assert.ok(!result.career&&result.draws[0].threshold===0&&result.pending.length===1);
  o.career={status:'SEEN'};assert.throws(()=>inspect(build,a));
});
