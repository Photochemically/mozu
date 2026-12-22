'use strict';
// Read one fixed-radius observation at a time. Two exports can include the same events.
const assert=require('node:assert/strict'),fs=require('node:fs');
const categories={NATURAL:'NATURAL',SPAWNER:'CAGE',MOB_SUMMONED:'SUMMON',REINFORCEMENT:'SUMMON',
  EVENT:'EVENT',PATROL:'PATROL',STRUCTURE:'STRUCTURE',CHUNK_GENERATION:'STRUCTURE',JOCKEY:'TRANSFORM',
  BREEDING:'TRANSFORM',CONVERSION:'TRANSFORM',TRIGGERED:'MANUAL',BUCKET:'MANUAL',DISPENSER:'MANUAL',
  SPAWN_EGG:'MANUAL',COMMAND:'MANUAL',UNVERIFIED:'UNVERIFIED'};
const cap={NATURAL:'natural',CAGE:'cage',SUMMON:'summon',EVENT:'event',PATROL:'event'};
const bases={PARK:'QUIET',CITY_OPEN:'QUIET',STREET:'STREET',HIGHWAY:'STREET',ROOF:'STREET',
  BUILDING:'BUILDING',CELLAR:'DEEP',RAIL:'DEEP',RUIN:'DEEP'};
function number(n){assert(Number.isSafeInteger(n)&&n>=0,'Invalid counter');return n;}
function point(p){for(const n of [p.x,p.y,p.z])assert(Number.isSafeInteger(n)&&Math.abs(n)<=30000000);}
function classify(site,room){
  assert(['UNCHECKED','UNKNOWN','OPEN','SMALL','DARK','LIT','LIVING','CONTESTED'].includes(room));
  assert(['OK','NO_API','NO_PROFILE','UNLOADED','OUT_OF_BOUNDS','INCOMPATIBLE'].includes(site.status));
  if(site.status!=='OK'){assert.equal(site.zone,'UNAVAILABLE');return 'OUTSIDE';}
  if(['OUTSIDE','BELOW','ABOVE'].includes(site.zone))return 'OUTSIDE';
  assert(Object.hasOwn(bases,site.zone));
  return room==='LIVING'?'SHELTER':room==='LIT'?'LIT':bases[site.zone];
}
function limit(rules,band){return band==='SHELTER'?0:band==='OUTSIDE'?-1:rules[band.toLowerCase()];}
function reason(r,b,source,c,exempt){
  for(const k of ['local','district','source','dimension'])number(c[k]);
  assert(c.local<=c.district&&c.source<=c.dimension);
  if(b==='OUTSIDE')return 'OUTSIDE';
  if(exempt)return 'EXEMPT';
  if(b==='SHELTER')return 'PROTECTED';
  return c.local>=limit(r,b)?'LOCAL':c.district>=r.district?'DISTRICT':
    c.source>=r[cap[source]]?'SOURCE':c.dimension>=r.dimension?'DIMENSION':'PASS';
}
function inspect(d){
  assert.equal(d.schema,1);assert.equal(d.runtimeAcceptancePassed,false);
  assert(['minecraft:overworld','lostcities:lostcity'].includes(d.dimension));
  assert.equal(d.radius,32);assert.equal(d.vertical,10);
  for(const t of [d.start,d.until,d.exportedAt])assert(Number.isSafeInteger(t));
  assert(d.exportedAt>=d.start);assert.equal(d.until,Math.min(d.exportedAt,d.start+2400));
  const r=d.rules;assert(['OBSERVE','ENFORCE'].includes(r.mode));
  for(const name of ['lit','quiet','street','building','deep','district','natural','cage','summon','event','dimension'])
    assert(number(r[name])>=1&&r[name]<=512);
  const center=d.initial.position;point(center);assert.deepEqual(center,d.current.position);
  for(const p of [d.initial,d.current]){
    assert.equal(p.band,classify(p,p.room));
    assert.equal(p.localLimit,limit(r,p.band));
    assert.equal(p.forecast.NATURAL,reason(r,p.band,'NATURAL',p.natural,false));
  }
  assert(Array.isArray(d.rows)&&d.rows.length<=2048);
  const summary={dimension:d.dimension,center,ticks:d.until-d.start,mode:r.mode,
    initial:d.initial.band,current:d.current.band,stages:{},joins:0,managedPresent:0,unverifiedPresent:0,
    apothPresent:0,cityDenied:0,wouldDeny:0,otherCancelled:0,missing:0,pending:0,overridden:0,
    dropped:number(d.dropped),groups:[],runtimeAcceptancePassed:false};
  const seenKeys=new Set();
  for(const row of d.rows){
    const k=row.key;
    const id=JSON.stringify(Object.entries(k).sort(([a],[b])=>a.localeCompare(b)));
    assert(!seenKeys.has(id),'Duplicate bucket');seenKeys.add(id);
    assert(['POSITION','POSITION_DENIED','FINALIZE','SPAWN_STOPPED','JOIN'].includes(k.stage));
    assert(['APOTH_MINIBOSS','APOTH_BOSS','NONE'].includes(k.mark));
    assert(typeof k.raw==='string'&&/^[A-Z_]+$/.test(k.raw));
    assert.equal(k.source,Object.hasOwn(categories,k.raw)?categories[k.raw]:'OTHER');
    assert(/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(k.entity));
    for(const flag of [k.deny,k.wouldDeny,k.priorCancel,k.control])assert.equal(typeof flag,'boolean');
    const n=number(row.seen);assert(n>0);
    summary.stages[k.stage]=(summary.stages[k.stage]||0)+n;
    const total=number(row.present)+number(row.cancelled)+number(row.missing)+number(row.pending);
    if(k.stage!=='JOIN'){
      classify(k,'UNCHECKED');assert.equal(total,0);assert(!row.first&&!k.deny&&!k.wouldDeny&&!k.priorCancel&&!k.control&&!k.reason&&!k.band);
      continue;
    }
    assert.equal(n,total,'Join outcome imbalance');
    const f=row.first,p=f.point;point(p);assert.equal(typeof f.exempt,'boolean');
    assert(Number.isSafeInteger(f.tick)&&f.tick>=d.start&&f.tick<=d.until&&f.tick<d.start+2400);
    assert(Math.abs(p.y-center.y)<=10&&(p.x-center.x)**2+(p.z-center.z)**2<=32**2);
    if(k.control){
      assert.equal(k.source,'CAGE');assert.equal(k.entity,'minecraft:zombie');
      assert.deepEqual(p,center);
    }
    if(k.priorCancel||!Object.hasOwn(cap,k.source))assert(f.exempt);
    assert.equal(k.band,classify(k,f.room));
    assert.equal(k.reason,reason(r,k.band,k.source,f.counts,f.exempt));
    assert.equal(k.wouldDeny,['LOCAL','SOURCE','DISTRICT','DIMENSION','PROTECTED'].includes(k.reason));
    assert.equal(k.deny,k.wouldDeny&&r.mode==='ENFORCE');
    summary.joins+=n;summary.pending+=row.pending;summary.missing+=row.missing;
    if(k.deny){summary.cityDenied+=n;summary.overridden+=row.present;}
    else summary.otherCancelled+=row.cancelled;
    if(k.wouldDeny)summary.wouldDeny+=n;
    if(!f.exempt&&k.band!=='OUTSIDE')summary.managedPresent+=row.present;
    if(k.source==='UNVERIFIED')summary.unverifiedPresent+=row.present;
    if(k.mark!=='NONE')summary.apothPresent+=row.present;
    summary.groups.push({control:k.control,zone:k.zone,band:k.band,entity:k.entity,source:k.raw,mark:k.mark,
      reason:k.reason,seen:n,present:row.present,cancelled:row.cancelled,missing:row.missing,pending:row.pending});
  }
  summary.evidence=summary.overridden?'CHECK_OVERRIDE':summary.pending||summary.dropped?'INCOMPLETE':
    summary.joins?'OBSERVED':d.rows.length?'NO_JOIN':'NO_SAMPLE';
  return summary;
}
if(require.main===module){
  if(process.argv.length!==3)throw new Error('node work/l12/spawns.cjs <city-spawns-....json>');
  console.log(JSON.stringify(inspect(JSON.parse(fs.readFileSync(process.argv[2],'utf8'))),null,2));
}
module.exports={inspect};
