'use strict';
// A virtual probe is never a real chest, a timed live claim or evidence of an actual reboot.
const assert=require('node:assert/strict');
const {unit36}=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const bottle=unit36['enigmaticlegacy:ichor_bottle'],bread=unit36['minecraft:bread'];
const paths={forge:'recipe.range.combined.inv',create:'handler.version.create.equal.mounted',immersiveengineering:'handler.band.inv'};
function inspect(snapshot){
  assert(snapshot?.scope==='all_instances'&&Array.isArray(snapshot.exteriorLoot),'请导出完整快照');
  const p=snapshot.overflowProbe;
  if(p===undefined)return {status:'not_run'};
  assert(p&&typeof p==='object');
  assert.deepEqual(Object.keys(p).sort(),['actors','cases','claims','routes','schema','scope','tick']);
  assert(p.scope==='isolated_inventory_only'&&p.schema===1&&Number.isInteger(p.tick));
  assert(['synthetic_peer','online_pair'].includes(p.actors));
  assert.deepEqual(p.cases,[
    {mode:'SETTLE',free:0,inBox:0,retained:2,retained36:2*bottle,paid36:0},
    {mode:'SETTLE',free:1,inBox:1,retained:1,retained36:bottle,paid36:bottle},
    {mode:'SETTLE',free:3,inBox:2,retained:0,retained36:0,paid36:2*bottle+bread},
    {mode:'SURVEY',free:0,inBox:0,retained:0,retained36:0,paid36:0}
  ],'填箱、保留和原箱入槽对照不符');
  const checks={foreignDenied:true,fullDenied:true,oneDenied:true,paid:2,replayBlocked:true,reconciled:true};
  assert.deepEqual(p.claims,[checks,checks],'双向领取或重放检查不符');
  assert(p.routes&&p.routes.forge===paths.forge);
  for(const [key,v] of Object.entries(p.routes))assert(Object.hasOwn(paths,key)&&v===paths[key],'库存路径不符');
  const missing=Object.keys(paths).filter(key=>!Object.hasOwn(p.routes,key));
  return {status:missing.length?'missing_route':'checked',actors:p.actors,missing,virtualOnly:true,
          slotCases:p.cases.length,directions:p.claims.length,liveClaimsVerified:false};
}
if(require.main===module){
  try{
    const args=process.argv.slice(2);
    assert(args.length===1||args.length===2&&args[1]==='--pair','用法 node probe.cjs 快照.json [--pair]');
    const result=inspect(JSON.parse(require('node:fs').readFileSync(args[0],'utf8').replace(/^\uFEFF/,'')));
    console.log(JSON.stringify(result,null,2));
    if(result.status!=='checked'||args[1]==='--pair'&&result.actors!=='online_pair')process.exitCode=2;
  }catch(e){console.error(e.code==='ERR_ASSERTION'?'满箱对照与预期不符，请检查快照范围、物品和路径':'无法读取满箱对照');process.exitCode=1}
}
module.exports={inspect};
