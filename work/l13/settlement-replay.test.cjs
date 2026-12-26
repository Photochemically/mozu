'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {unpack,surface,meter,sample,openOpportunity,district,rolls}=require('./settlement-replay.cjs');
test('1.20.1 heightmap padding, signed data, negative y and double slabs',()=>{
  assert.deepEqual([...unpack([-1n,1n],9,8)],[511,511,511,511,511,511,511,1]);
  assert.throws(()=>unpack([0n],9,8),/packed/);
  const heights=Array(37).fill(0n);
  heights[0]=63n;
  const data=Array(256).fill(0n);
  data[255]=-(1n<<63n);
  const palette=Array.from({length:9},()=>({Name:'minecraft:air'}));
  palette[8]={Name:'minecraft:smooth_stone_slab',Properties:{type:'double'}};
  const t=surface({yPos:-4,Heightmaps:{MOTION_BLOCKING_NO_LEAVES:heights},sections:[
    {Y:-1,block_states:{data,palette}},{Y:0,block_states:{palette:[{Name:'minecraft:stone',Properties:{waterlogged:'true'}}]}}
  ]});
  assert.equal(t.y(0,0),-1);
  assert.equal(t.block(15,-1,15),'double_slab');
  assert.equal(t.block(0,-1,0),'air');
  assert.equal(t.block(0,0,0),'water');
  assert.equal(t.block(5,32,11),'unknown');
  assert.throws(()=>surface({yPos:0}),/height/);
});
test('adjacent 5x5 probes share 20 columns, a height change and a new slot invalidate the cache',()=>{
  const totals={reads:0,reused:0},probe=meter(totals);
  const t=field();
  for(const x of [4,5])assert.equal(sample(t,x,6,'PARK_LIKE',[],0,true,probe),'pass');
  assert.deepEqual(totals,{reads:30,reused:20});
  probe(5,65,6);probe(5,64,6);meter(totals)(5,64,6);
  assert.deepEqual(totals,{reads:33,reused:20});
  assert.deepEqual(rolls('0',[]),[]);
});
test('ticket-independent rural estimate cannot borrow the extra settlement pads',()=>{
  const t=field([6,64,6,'grass']);
  assert.equal(openOpportunity(t,{legacy:[0x66],pads:[0xaa],face:0}),false);
  assert.equal(openOpportunity(t,{legacy:[0x66,0x96],pads:[],face:0}),true);
});
function field(...changes){
  const edits=new Map(changes.map(([x,y,z,b])=>[[x,y,z].join(),b]));
  return {y:()=>64,block:(x,y,z)=>edits.get([x,y,z].join())??(y<64?'grass_block':'air')};
}
test('rural draw keeps only the first 32 legal pads at most eight blocks from the door',()=>{
  const {nearby}=require('./settlement-replay.cjs');
  assert.deepEqual(nearby({legacy:[0x75],pads:[0x35,0x95,0xb7,0xff]}),[0x35,0x95,0xb7]);
  assert.deepEqual(nearby({legacy:[0x75],pads:[0x55,0x73,0x77,0x95,0x57,0x97]}),[0x55,0x73,0x77,0x95,0x57,0x97]);
  const axis=[2,3,5,7,9,11,12,13];
  const pads=axis.flatMap(x=>axis.map(z=>(x<<4)|z)).filter(p=>((p>>4)-7)**2+((p&15)-5)**2<=64);
  assert.deepEqual(nearby({legacy:[0x75],pads}),pads.slice(0,32));
  assert.deepEqual(nearby({legacy:[0x75],pads:[0x35,0x64,0x86]}),[0x35]);
});
test('village bypass and terrain probes do not mix heights or overwrite older columns',()=>{
  const west=[0,63,3,2,66,7],east=[10,63,7,12,69,8];
  assert.equal(sample(field(),6,6,'VILLAGE',[west,east],0,true),'corridor');
  assert.equal(sample(field([8,64,7,'stone']),6,6,'VILLAGE',[west],0,true),'clearance');
  const counts={reads:0,reused:0},visit=meter(counts);
  visit(1,2,3);visit(4,5,6);visit(1,2,3);visit(1,4,3);
  assert.deepEqual(counts,{reads:3,reused:1});
  const misses={reads:0,reused:0};
  assert.equal(sample(field([6,64,6,'cobweb']),6,6,'OPEN_LIKE',[],1,true,meter(misses)),'protected');
  assert.equal(misses.reads,1);
  const reference={reads:0,reused:0};
  assert.equal(sample(field([6,64,6,'cobweb']),6,6,'OPEN_LIKE',[],1,true,meter(reference,true),false,true),'protected');
  assert.equal(reference.reads,13);
});
test('protect mixed references and reject a village without near level pieces',()=>{
  const t=field();
  const refs={'minecraft:village_plains':['1']};
  assert.equal(district(t,{structures:{References:refs}}),'VILLAGE');
  refs['born_in_chaos_v1:farm']=['2'];
  assert.equal(district(t,{structures:{References:refs}}),'PROTECTED');
  assert.equal(sample(t,6,6,'VILLAGE',[],0,true),'far');
  assert.equal(sample(t,6,6,'VILLAGE',[[0,65,0,4,72,5]],0,true),'piece');
  assert.equal(sample(t,6,6,'VILLAGE',[[-3,62,0,2,67,3]],0,true),'pass');
  assert.equal(sample(t,6,6,'PAVING',[],0,true),'street');
});
test('grass on the sides only, requiring solid rim, both ends and hazard exclusion',()=>{
  const check=(edit,mode=true,kind='PARK_LIKE')=>sample(field(edit),6,6,kind,[],0,mode);
  assert.equal(check([5,64,6,'grass']),'pass');
  assert.equal(check([5,64,6,'grass'],false),'clearance');
  assert.equal(check([5,64,6,'grass'],true,'OPEN_LIKE'),'pass');
  assert.equal(sample(field([5,64,6,'grass']),6,6,'OPEN_LIKE',[],0,true,null,true),'clearance');
  assert.equal(check([6,64,6,'fern'],true,'OPEN_LIKE'),'clearance');
  assert.equal(check([6,64,6,'grass']),'clearance');
  assert.equal(check([4,63,4,'air']),'rim');
  assert.equal(check([6,65,4,'stone']),'clearance');
  assert.equal(check([6,64,8,'stone']),'clearance');
  for(const state of ['composter','chest','stonecutter','redstone_wire','oak_fence','wheat','wither_rose'])
    assert.equal(check([8,64,8,state]),'protected',state);
});
test('signed seed and same-chunk replay are reproducible, with eight independent counterfactual layouts',()=>{
  const keys=Array.from({length:120},(_,i)=>(i-60)+',-3');
  const rows=rolls('-9223372036854775808',keys,8);
  assert.equal(new Set(rows.map(r=>r.index)).size,9);
  assert.deepEqual(rows.filter(r=>r.index===0),rolls('-9223372036854775808',keys));
  assert.ok(rows.some(r=>r.pads.length));
  for(const {at,legacy,pads} of rows){
    assert.ok(keys.includes(at));
    if(!legacy.length)assert.deepEqual(pads,[]);
    const sites=[...legacy,...pads];
    assert.equal(new Set(sites).size,sites.length);
    for(const p of sites)assert.ok((p>>4)>=2&&(p>>4)<=13&&(p&15)>=2&&(p&15)<=13);
  }
});

test('projected village union excludes protected pieces and keeps the full edge ring',()=>{
  const {villageMask}=require('./settlement-replay.cjs');
  assert.equal(villageMask([]).empty,true);
  assert.equal(villageMask([[2,32,2,13,39,13]]).empty,true);
  const boxes=[[-10,58,2,-3,61,8],[9,190,-4,12,195,2],[20,69,16,24,78,23]];
  const mask=villageMask(boxes);
  for(let x=2;x<=13;x++)for(let z=2;z<=13;z++){
    const gap=Math.min(...boxes.map(([a,,c,d,,f])=>Math.max(a-x,c-z,x-d,z-f)));
    assert.equal(mask.possible(x*16+z),gap>3&&gap<=12);
  }
});

function ledgerFixture(){
  const id=[-1,1,2,3],uuid='ffffffff-0000-0001-0000-000200000003',block='dimdoors:example';
  const Entrance={Dimension:'minecraft:overworld',X:-9,Y:15,Z:4};
  const portal={Id:id,Kind:'EXPLORATION',Tier:2,Seed:'-1777777777777777777',Entrance};
  const data={NaturalAttempts:[{Id:id}],Portals:[portal,{Id:[1,2,3,4]}]};
  const candidate={id:uuid,at:'-1,0',legacy:[0x74],pads:[],block,spaced:true,
    tier:2,kind:'EXPLORATION',contentSeed:portal.Seed,ticket:false};
  const chunk={structures:{References:{}},block_entities:[{x:-9,y:15,z:4,id:'dimdoors:entrance_rift',
    closing:0,data:{destination:{type:'expedition_bridge:managed_entrance',portal:uuid}}}],
    sections:['lower','upper'].map((half,Y)=>({Y,block_states:{palette:[{Name:block,Properties:{half,facing:'north'}}]}}))};
  const saved=new Map([[candidate.at,chunk]]);
  const seen=new Map();
  const read=()=>require('./settlement-ledger.cjs').reconcile(data,[candidate],saved,seen);
  return {candidate,data,seen,saved,chunk,read,portal};
}
test('ledger requires an exact journal, a matching door across the section boundary and its own live link',()=>{
  const {read,chunk,saved,candidate}=ledgerFixture();
  assert.equal(read().otherPortals,1);assert.equal(read().present,1);
  assert.equal(read().complete,true);assert.equal(read().runtimeAcceptancePassed,false);
  const rift=chunk.block_entities[0];
  rift.data.destination.portal='other';
  assert.equal(read().linkMismatch,1);
  rift.data.destination.portal=candidate.id;rift.closing=1;
  assert.equal(read().complete,false);
  chunk.sections[1].block_states.palette[0].Properties.half='lower';
  assert.equal(read().blockMismatch,1);
  saved.clear();assert.equal(read().missingChunk,1);
});
test('no inferred wild placements or duplicate attempts and no cross-seed matches',()=>{
  const {read,candidate,portal,chunk,data,seen}=ledgerFixture();
  assert.equal(read().land.cityByExclusion,1);
  candidate.ticket=true;assert.equal(read().land.unknown,1);
  const row={placedX:-9,placedY:15,placedZ:4,land:'WILD'};
  seen.set(candidate.id,row);assert.equal(read().land.WILD,1);
  candidate.ticket=false;assert.throws(read,/eligibility/);
  seen.clear();chunk.structures.References['minecraft:village_plains']=[1];
  assert.equal(read().land.villageReferences,1);
  assert.deepEqual(read().byReference.village,{eligible:1,ticketBits:0,present:1});
  chunk.structures.References['mod:other']=[1];
  assert.equal(read().byReference.other.present,1);
  assert.equal(read().land.unknown,1);
  delete chunk.structures.References['mod:other'];
  seen.set(candidate.id,{...row,land:'VILLAGE'});assert.equal(read().land.VILLAGE,1);
  portal.Entrance.X=-25;assert.throws(read,/proposal/);
  portal.Entrance.X=-9;portal.Seed='-1777777777777777778';assert.throws(read,/proposal/);
  portal.Seed=candidate.contentSeed;data.NaturalAttempts.push(data.NaturalAttempts[0]);assert.throws(read,/duplicate/);
  data.NaturalAttempts.length=0;assert.throws(read,/journal/);
});
test('unmatched attempts, layout changes and non-overworld journals are not silently dropped',()=>{
  const {read,data}=ledgerFixture();
  const {policy}=require('./settlement-ledger.cjs');
  data.NaturalAttempts.push({Id:[22,22,22,22]});
  assert.equal(read().complete,false);assert.equal(read().unmatchedAttempts,1);
  const pin={Dimension:'minecraft:overworld',Policy:{MinAttempts:1,MaxAttempts:2,MinDistance:48,
    Weights:[150,300,300,150,50,25,25],RegionChunks:4,SettlementLayout:2}};
  data.NaturalPolicies=[pin];policy(data);
  pin.Policy.MinDistance=51;assert.throws(()=>policy(data),/policy/);
  data.NaturalPolicies.push(pin);assert.throws(()=>policy(data),/single-dimension/);
});
