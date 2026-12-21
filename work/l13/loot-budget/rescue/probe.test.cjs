'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {inspect}=require('./probe.cjs'),{check}=require('./check.cjs');
const {mkdtempSync,writeFileSync,unlinkSync,rmdirSync}=require('node:fs');
const {join}=require('node:path'),{spawnSync}=require('node:child_process');
function sample(){
  const claims=Array.from({length:2},()=>({foreignDenied:true,fullDenied:true,oneDenied:true,paid:2,replayBlocked:true,reconciled:true}));
  return {scope:'all_instances',exteriorLoot:[],overflowProbe:{schema:1,tick:200,scope:'isolated_inventory_only',
    actors:'synthetic_peer',claims,routes:{forge:'recipe.range.combined.inv',create:'handler.version.create.equal.mounted',
      immersiveengineering:'handler.band.inv'},cases:[
    {mode:'SETTLE',free:0,inBox:0,retained:2,paid36:0,retained36:288},
    {mode:'SETTLE',free:1,inBox:1,retained:1,paid36:144,retained36:144},
    {mode:'SETTLE',free:3,inBox:2,retained:0,paid36:324,retained36:0},
    {mode:'SURVEY',free:0,inBox:0,retained:0,paid36:0,retained36:0}]}};
}
test('virtual runs and real enrolled records never substitute for one another',()=>{
  const s=sample();
  assert.deepEqual(inspect(s),{status:'checked',actors:'synthetic_peer',missing:[],virtualOnly:true,
    slotCases:4,directions:2,liveClaimsVerified:false});
  s.overflowProbe.actors='online_pair';
  assert.equal(inspect(s).liveClaimsVerified,false);
  delete s.overflowProbe;s.exteriorLoot=[{parcel:{state:'CLAIMED'}}];
  assert.equal(inspect(s).status,'not_run');
  assert.throws(()=>inspect({...s,scope:'one_instance'}));
});
test('reordering cases, replacing originals, double charging and survey delivery fail',()=>{
  for(const mutate of [p=>p.cases.reverse(),p=>p.cases[1].retained=0,p=>p.cases[0].paid36=288,
                       p=>p.cases[2].paid36=288,p=>p.cases[3].retained36=144]){
    const s=sample();mutate(s.overflowProbe);assert.throws(()=>inspect(s));
  }
});
test('both directions, remaining slots and old-copy reconciliation required',()=>{
  for(const i of [0,1])for(const key of Object.keys(sample().overflowProbe.claims[i])){
    const s=sample();s.overflowProbe.claims[i][key]=false;assert.throws(()=>inspect(s));
  }
});
test('reject names, payloads, foreign paths and unrecognized modes',()=>{
  for(const mutate of [p=>p.owner='actor',p=>p.claims[0].nbt={},p=>p.cases[0].key='raw',
    p=>p.actors='online',p=>p.routes.bad='inv',p=>p.routes.create='handler.inv',p=>p.tick=null]){
    const s=sample();mutate(s.overflowProbe);assert.throws(()=>inspect(s));
  }
});
test('missing optional routes are visible gaps',()=>{
  const s=sample();delete s.overflowProbe.routes.immersiveengineering;
  assert.deepEqual(inspect(s).missing,['immersiveengineering']);
  delete s.overflowProbe.routes.forge;assert.throws(()=>inspect(s));
});
test('live menu evidence remains restricted to matching physical owners and at most eight layers',()=>{
  const box=(kind,menuPath)=>check({access:'player',menu:{status:'CLEAN'},kind,menuPath});
  box('chest','handler.version.create.equal.mounted');
  box('trapped','recipe.create.mountedpair');
  box('crate','handler.band.gui');box('reinforced','gui');
  box('cart','handler.band.inv');
  for(const path of ['gui','recipe.band.gui','handler.mountedpair','handler.band.unknown','recipe'+'.create'.repeat(9)+'.mounted'])
    assert.throws(()=>box('cart',path));
});
test('CLI distinguishes missing pair, missing mod, invalid data and successful virtual check',()=>{
  const dir=mkdtempSync(join(require('node:os').tmpdir(),'mozu-overflow-')),file=join(dir,'case.json');
  const run=(s,...args)=>{
    writeFileSync(file,JSON.stringify(s));
    return spawnSync(process.execPath,[require.resolve('./probe.cjs'),file,...args],{encoding:'utf8'}).status;
  };
  try{
    const s=sample();assert.equal(run(s),0);assert.equal(run(s,'--pair'),2);
    s.overflowProbe.actors='online_pair';assert.equal(run(s,'--pair'),0);
    delete s.overflowProbe.routes.create;assert.equal(run(s),2);
    s.overflowProbe.cases=[];assert.equal(run(s),1);
    delete s.overflowProbe;assert.equal(run(s),2);
  }finally{unlinkSync(file);rmdirSync(dir)}
});
