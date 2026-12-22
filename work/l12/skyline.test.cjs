'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect,compare,revisit}=require('./skyline.cjs');
const fixture=()=>['default-start','default-end','survival-start','survival-end'].map(name=>
  JSON.parse(fs.readFileSync(path.join(process.env.MOZU_CITY_SAMPLES||
  path.resolve(__dirname,'../l13/bridge/build/tmp/l12City'),'sky-'+name+'.json'),'utf8')));

test('real Java fixtures distinguish a candidate from placement',()=>{
  const s=fixture()[3];
  assert.equal(inspect(s).previewReady,true);assert.equal(inspect(s).runtimeAcceptancePassed,false);
  s.observedHere=false;assert.equal(inspect(s).previewReady,false);
  delete s.possibleSite;delete s.inspection;
  Object.assign(s.local,{state:'READY',entranceX:-40,entranceY:119,entranceZ:71});
  assert.equal(inspect(s).recordedState,'READY');assert.equal(inspect(s).previewReady,false);
  s.local.entranceX=0;assert.throws(()=>inspect(s));
});
test('short towers, ruins, low platforms, bad orientations and inconsistent probes cannot pass',()=>{
  for(const alter of [s=>s.geometry.floors=7,s=>s.geometry.ruinY=112,s=>s.local.floors=6,
    s=>s.local.proposedDoor='OAK',s=>s.possibleSite.y=s.inspection.site.y=118,
    s=>s.possibleSite.x=s.inspection.site.x=0,s=>s.possibleSite.facing=s.inspection.site.facing=4,
    s=>s.inspection.result='OCCUPIED',s=>s.inspection.safetyChecks=193,s=>s.geometry.rootZ=5]){
    const s=fixture()[3];alter(s);assert.throws(()=>inspect(s));
  }
});
test('negative evidence and occupied sites are valid observations without a trial grant',()=>{
  const s=fixture()[3];delete s.possibleSite;delete s.inspection.site;s.inspection.result='OCCUPIED';
  assert.equal(inspect(s).previewReady,false);
  delete s.inspection;delete s.local;s.observedHere=false;s.geometry.floors=7;s.localStatus='NOT_MAXIMUM';
  assert.equal(inspect(s).floors,7);s.geometry.floors=8;s.geometry.ruinY=118;s.localStatus='RUIN';
  assert.equal(inspect(s).door,null);
});
test('reports use absolute changes in isolated full windows, including a zero-ms baseline',()=>{
  const rows=fixture(),out=compare(...rows);
  assert.equal(out.baseline.addedSamples,110);assert.equal(out.differenceMillis.p95,-3);
  assert.equal(out.runtimeAcceptancePassed,false);
  Object.assign(rows[1].timing,{averageMillis:0,p95Millis:0,peakMillis:0});
  assert.equal(compare(...rows).differenceMillis.p95,6);
});
test('no mixing stale windows, restarts, different origins, views, seeds, players or enabled switches',()=>{
  for(const alter of [s=>s.timing.total=129,s=>s.timing.status='INCOMPATIBLE',s=>s.timing.window=99,
    s=>s.run.gameTime=0,s=>s.run.session='new',s=>s.run.view++,s=>s.run.simulation++,s=>s.run.players++,
    s=>s.run.chunkX++,s=>s.run.seedGroup='other',s=>s.run.naturalEnabled=true,s=>s.profile='onlycities']){
    const rows=fixture();alter(rows[1]);assert.throws(()=>compare(...rows));
  }
  const rows=fixture();rows[0].run.seedGroup=rows[1].run.seedGroup='other';
  assert.throws(()=>compare(...rows));
});
function journey(door='CRIMSON',phase='READY'){
  const s=fixture()[3];s.local.proposedDoor=door;
  function copy(time,state,session){
    const t=structuredClone(s);delete t.inspection;delete t.possibleSite;
    Object.assign(t.local,{entranceX:-25,entranceY:119,entranceZ:71,state});
    t.physical=state==='CLOSED'?'CLOSED_CLEAR':'INTACT';
    t.run.gameTime=time;
    if(session){t.run.session=session;t.observedHere=false;t.recent=[];}
    return t;
  }
  return [s,copy(640,'NEW'),copy(700,phase),copy(740,phase,'reloaded')];
}
test('trial recheck keeps old v2 records separate from intact halves and closed special doors',()=>{
  for(const door of ['CRIMSON','GOLD','UNSTABLE']){
    const rows=journey(door,door==='CRIMSON'?'READY':'CLOSED');
    const out=revisit(...rows);
    assert.equal(out.comparedSavePhase,true);assert.equal(out.physicalChecked,true);
    assert.equal(out.runtimeAcceptancePassed,false);
    for(const row of rows)delete row.physical;
    rows.splice(2,1);
    assert.equal(revisit(...rows).physicalChecked,false);assert.equal(revisit(...rows).comparedSavePhase,false);
  }
});
test('a missing half, wrong link, state rollback, other roof or same session cannot prove restoration',()=>{
  for(const change of [s=>s.physical='NO_RIFT',s=>s.physical='BROKEN_HALVES',s=>s.physical='WRONG_TARGET',
    s=>s.physical='UNLOADED',s=>s.local.state='FAILED',s=>s.local.state='NEW',s=>s.local.entranceX--,
    s=>s.run.session=fixture()[3].run.session,s=>s.run.seedGroup='other',s=>s.local.building='other',
    s=>s.local.proposedDoor='UNSTABLE',s=>s.geometry.width++,s=>s.run.gameTime=641]){
    const rows=journey();change(rows[3]);assert.throws(()=>revisit(...rows));
  }
  const gold=journey('GOLD','CLOSED');gold[3].physical='CLOSED_REMNANT';
  assert.throws(()=>revisit(...gold));assert.throws(()=>revisit(...journey('CRIMSON','CLOSED')));
});
