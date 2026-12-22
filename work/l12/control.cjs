'use strict';
// Text only. Never opens a world, writes a datapack, or runs a game command.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {inspect:survey}=require('./city.cjs'),{inspect}=require('./spawns.cjs');
function plan(d,side='east'){
  survey(d);
  assert(['LIT','LIVING'].includes(d.room.state)&&d.focus.status==='OK','需要清理并照明的城内房间');
  const direction={east:[1,0],south:[0,1],west:[-1,0],north:[0,-1]};
  assert(Object.hasOwn(direction,side));
  const [dx,dz]=direction[side],{x,y,z,dimension}=d;
  assert(Math.abs(x)<29999975&&Math.abs(z)<29999975&&y>=-64&&y<320);
  const target=[x,y,z].join(' '),block=[x+dx*7,y,z+dz*7].join(' ');
  const where='/execute if dimension '+dimension;
  // Pos must be a homogeneous list of doubles, including integral Y and negative coordinates.
  const entity='id:zombie,Pos:['+(x+0.5)+','+y+'.0,'+(z+0.5)+'],Tags:[L12C]';
  const data='Delay:60,MinSpawnDelay:30000,MaxSpawnDelay:30001,SpawnCount:1,SpawnData:{entity:{'+entity+'},custom_spawn_rules:{}}';
  const commands={
    pressure:'/expedition city pressure '+target,
    watch:'/expedition city watch '+target,
    place:where+' run setblock '+block+' spawner{'+data+'} keep',
    remove:where+' if block '+block+' spawner{SpawnData:{entity:{Tags:[L12C]}}} run setblock '+block+' air',
    report:'/expedition city report'
  };
  for(const cmd of Object.values(commands))assert(cmd.length<=256,'超出聊天栏长度');
  return {dimension,target,block,side,commands};
}
function compare(secure,lit){
  const a=inspect(secure),b=inspect(lit);
  assert.equal(secure.schema,lit.schema);assert.deepEqual(secure.formation,lit.formation);
  assert.deepEqual(a.center,b.center);assert.equal(a.dimension,b.dimension);assert.deepEqual(secure.rules,lit.rules);
  for(const [summary,expected,reason] of [[a,'SHELTER','PROTECTED'],[b,'LIT','PASS']]){
    assert.equal(summary.mode,'ENFORCE');assert.equal(summary.evidence,'OBSERVED');
    assert.equal(summary.initial,expected);
    const rows=summary.groups.filter(g=>g.control);
    assert.equal(rows.length,1,'需要一组目标格 L12C 僵尸入场记录');
    const g=rows[0];assert.equal(g.seen,1);assert.equal(g.band,expected);assert.equal(g.reason,reason);
    assert.equal(g.present,Number(reason==='PASS'));assert.equal(g.cancelled,Number(reason==='PROTECTED'));
  }
  return {center:a.center,dimension:a.dimension,protectedCancelled:1,litPresent:1,runtimeAcceptancePassed:false};
}
module.exports={plan,compare};
if(require.main===module){
  const [mode,file,last]=process.argv.slice(2),read=p=>JSON.parse(fs.readFileSync(p,'utf8'));
  assert(mode==='plan'||mode==='compare');
  const result=mode==='plan'?plan(read(file),last):compare(read(file),read(last));
  console.log(JSON.stringify(result,null,2));
}
