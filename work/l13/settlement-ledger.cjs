'use strict';
// Closed, isolated v2 overworld only. No save mutation, no server and no inferred refusal reasons.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {readNbt}=require('./audit-lib.cjs');
const {visit,rolls,unpack,nearby}=require('./settlement-replay.cjs');
const {inspect}=require('./routing-pair.cjs');
const {parse}=require('./field-check.cjs');
const overworld='minecraft:overworld';
function idOf(ints){
  assert.ok(ints.length===4&&ints.every(v=>Number.isInteger(v)&&(v|0)===v),'invalid ledger UUID');
  return ints.map(v=>(v>>>0).toString(16).padStart(8,'0')).join('')
    .replace(/^(.{8})(.{4})(.{4})(.{4})(.+)$/,'$1-$2-$3-$4-$5');
}
function policy(data){
  assert.equal(data.NaturalPolicies.length,1,'requires single-dimension attempts');
  const pin=data.NaturalPolicies[0];
  assert.equal(pin.Dimension,overworld);
  assert.deepEqual({...pin.Policy},{Weights:[150,300,300,150,50,25,25],MinDistance:48,MinAttempts:1,
    SettlementLayout:2,RegionChunks:4,MaxAttempts:2},'not the v2 test policy');
}
const key=p=>(p.X>>4)+','+(p.Z>>4);
function physical(chunk,p,r){
  const {X:x,Y:y,Z:z}=p;
  function state(at){
    const b=chunk.sections.find(s=>s.Y===(at>>4))?.block_states;
    if(!b?.palette?.length)return;
    const i=(x&15)+((z&15)<<4)+((at&15)<<8);
    const index=b.palette.length===1?0:unpack(b.data,Math.max(4,Math.ceil(Math.log2(b.palette.length))),4096)[i];
    return b.palette[index];
  }
  const lower=state(y),upper=state(y+1);
  if(lower?.Name!==r.block||upper?.Name!==r.block||lower.Properties?.half!=='lower'||upper.Properties?.half!=='upper'
      ||lower.Properties.facing!==upper.Properties.facing)return 'blockMismatch';
  const here=chunk.block_entities.filter(e=>e.x===x&&e.y===y&&e.z===z);
  const dest=here[0]?.data?.destination;
  if(here.length!==1||here[0].id!=='dimdoors:entrance_rift'||here[0].closing!==0
      ||dest?.type!=='expedition_bridge:managed_entrance'||dest.portal!==r.id)return 'linkMismatch';
  return 'present';
}
function references(chunk){
  const refs=chunk.structures?.References;
  if(!refs)return 'unknown';
  const ids=Object.keys(refs).filter(k=>refs[k].length);
  if(ids.some(k=>!/^minecraft:village_(plains|desert|savanna|snowy|taiga)$/.test(k)))return 'other';
  return ids.length?'village':'none';
}
function classify(chunk,r,code,observed){
  const group=references(chunk);
  if(group==='unknown'||group==='other')return 'unknown';
  if(observed){
    assert.equal(group==='village',observed==='VILLAGE','snapshot references disagree');
    if(observed==='WILD')assert.ok(r.ticket&&(r.legacy.includes(code)||nearby(r).includes(code)),'wild eligibility mismatch');
    assert.ok(['VILLAGE','CITY','WILD'].includes(observed));
    return observed;
  }
  if(group==='village')return 'villageReferences';
  // A rural ticket is necessary but not sufficient. It cannot, by itself, prove wilderness.
  return !r.ticket?'cityByExclusion':'unknown';
}
function reconcile(data,rows,saved,observations=new Map(),refs=new Map()){
  const attempts=new Set(data.NaturalAttempts.map(x=>idOf(x.Id)));
  assert.equal(attempts.size,data.NaturalAttempts.length,'duplicate attempt');
  const plan=new Map(rows.map(r=>[r.id,r]));
  assert.equal(plan.size,rows.length,'duplicate proposal');
  const accounted=rows.filter(r=>attempts.has(r.id));
  const total={candidates:rows.length,journaled:attempts.size,unmatchedAttempts:attempts.size-accounted.length,
    outsideJournal:rows.length-accounted.length,spacingEligible:accounted.filter(r=>r.spaced).length,
    shift:{primary:0,axial:0,extended:0},portals:0,otherPortals:0,present:0,missingChunk:0,blockMismatch:0,linkMismatch:0,unresolvedPlan:0,
    land:{CITY:0,VILLAGE:0,WILD:0,villageReferences:0,cityByExclusion:0,unknown:0}};
  // Saved references can be counted outside all exports. They cannot prove a city,
  // the absence of a city, or the rejection reason of a particular candidate.
  total.byReference={};
  const category=r=>refs.get(r.at)??(saved.has(r.at)?references(saved.get(r.at)):'unknown');
  for(const r of accounted)if(r.spaced){
    const group=total.byReference[category(r)]??={eligible:0,ticketBits:0,present:0};
    group.eligible++;
    if(r.ticket)group.ticketBits++;
  }
  const found=new Set(),locations=[];
  for(const portal of data.Portals){
    const id=idOf(portal.Id),p=portal.Entrance;
    assert.ok(!found.has(id),'duplicate portal');found.add(id);
    if(!attempts.has(id)){
      assert.ok(!plan.has(id),'natural candidate portal missing journal');
      total.otherPortals++;
      continue;
    }
    total.portals++;
    const r=plan.get(id);
    if(!r){total.unresolvedPlan++;continue;}
    const code=((p.X&15)<<4)|(p.Z&15);
    assert.ok([p.X,p.Y,p.Z].every(Number.isSafeInteger)&&p.Dimension===overworld&&key(p)===r.at&&r.spaced
      &&(r.legacy.includes(code)||r.pads.includes(code))&&portal.Kind===r.kind&&portal.Tier===r.tier
      &&String(portal.Seed)===r.contentSeed,'natural proposal mismatch');
    const observed=observations.get(id);
    if(observed)assert.deepEqual([observed.placedX,observed.placedY,observed.placedZ],[p.X,p.Y,p.Z],'snapshot site mismatch');
    const c=saved.get(key(p));
    if(!c){total.missingChunk++;continue;}
    const status=physical(c,p,r);
    total[status]++;
    if(status!=='present')continue;
    for(const other of locations)assert.ok(Math.hypot(other.X-p.X,other.Z-p.Z)>=48,'spacing mismatch');
    locations.push(p);
    total.byReference[category(r)].present++;
    total.shift[code===r.legacy[0]?'primary':r.legacy.includes(code)?'axial':'extended']++;
    total.land[classify(c,r,code,observed?.land)]++;
  }
  for(const id of observations.keys())assert.ok(found.has(id)&&attempts.has(id),'snapshot portal absent from natural ledger');
  total.spacingRejected=accounted.length-total.spacingEligible;
  total.spacingEligibleWithoutPortal=total.spacingEligible-total.portals+total.unresolvedPlan;
  total.complete=!total.unmatchedAttempts&&total.present===total.portals;
  total.runtimeAcceptancePassed=false;
  return total;
}
function readReports(world){
  const folder=path.join(world,'expedition_reports'),observations=new Map(),excluded={};
  let usable=0;
  for(const file of fs.readdirSync(folder).sort()){
    if(!/^state-.*\.json$/.test(file))continue;
    const report=parse(fs.readFileSync(path.join(folder,file),'utf8'));
    if(report.towerRouting?.comparison?.side!=='routed')continue;
    let run;
    try{run=inspect(report,'routed');}
    catch(e){
      if(!String(e.message).includes('routed_start_leak'))throw e;
      excluded.routed_start_leak=(excluded.routed_start_leak??0)+1;
      continue;
    }
    usable++;
    for(const c of run.chunks.values())for(const s of c.slots)if(s.matches&&s.land){
      const row={land:s.land,placedX:s.placedX,placedY:s.placedY,placedZ:s.placedZ};
      if(observations.has(s.id))assert.deepEqual(observations.get(s.id),row,'conflicting exports');
      observations.set(s.id,row);
    }
  }
  return {usable,excluded,observations};
}
function run(world,reports=false){
  const read=file=>readNbt(fs.readFileSync(path.join(world,file)));
  const data=read('data/expedition_bridge.dat').data;
  policy(data);
  const seed=read('level.dat').Data.WorldGenSettings.seed;
  const wanted=new Set(data.Portals.filter(p=>p.Entrance.Dimension===overworld).map(p=>key(p.Entrance)));
  const saved=new Map(),keys=[],refs=new Map();
  visit(world,c=>{
    const at=c.xPos+','+c.zPos;
    keys.push(at);
    refs.set(at,references(c));
    if(wanted.has(at))saved.set(at,c);
  });
  const rows=[];
  for(let i=0;i<keys.length;i+=16384)rows.push(...rolls(seed,keys.slice(i,i+16384),0,true));
  const {usable,excluded,observations}=reports?readReports(world):{};
  return {fullChunks:keys.length,usable,excluded,...reconcile(data,rows,saved,observations,refs)};
}
module.exports={run,reconcile,policy,idOf};
if(require.main===module){
  assert.ok(process.argv[2]&&(process.argv.length===3||process.argv.length===4&&process.argv[3]==='--reports'),
    'settlement-ledger.cjs <closed disposable world folder> [--reports]');
  const out=run(process.argv[2],process.argv[3]==='--reports');
  console.log(JSON.stringify(out,null,2));
  if(!out.complete||Object.keys(out.excluded??{}).length)process.exitCode=2;
}
