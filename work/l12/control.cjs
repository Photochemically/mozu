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
  assert.equal(secure.schema,lit.schema);assert.deepEqual(secure.farm,lit.farm);assert.deepEqual(secure.formation,lit.formation);
  assert.deepEqual(a.center,b.center);assert.equal(a.dimension,b.dimension);assert.deepEqual(secure.rules,lit.rules);
  let block;
  for(const [summary,expected,reason] of [[a,'SHELTER','PROTECTED'],[b,'LIT','PASS']]){
    assert.equal(summary.mode,'ENFORCE');assert.equal(summary.evidence,'OBSERVED');
    assert.equal(summary.initial,expected);
    const rows=summary.groups.filter(g=>g.control);
    assert.equal(rows.length,1,'需要一组目标格 L12C 僵尸入场记录');
    const g=rows[0];
    if(secure.schema>=3){
      assert(g.cage,'需要核实刷怪笼方块坐标');
      const {x,y,z}=summary.center,dx=Math.abs(g.cage.x-x),dz=Math.abs(g.cage.z-z);
      assert(g.cage.y===y&&dx+dz===7&&dx*dz===0);
      if(block)assert.deepEqual(g.cage,block);
      block=g.cage;
    }
    assert.equal(g.seen,1);assert.equal(g.band,expected);assert.equal(g.reason,reason);
    assert.equal(g.present,Number(reason==='PASS'));assert.equal(g.cancelled,Number(reason==='PROTECTED'));
  }
  return {center:a.center,dimension:a.dimension,block,protectedCancelled:1,litPresent:1,runtimeAcceptancePassed:false};
}
// Two simultaneous operator windows, one marked server join. Compare
// independent session tokens, not names, UUIDs of players, or wall clocks.
function shared(left,right){
  const a=inspect(left),b=inspect(right);
  assert(left.schema>=3);assert.equal(left.schema,right.schema);
  assert.notEqual(left.windowId,right.windowId,'同一窗口的重复导出');
  assert.equal(a.dimension,b.dimension);assert.deepEqual(a.center,b.center);
  for(const k of ['rules','formation','farm'])assert.deepEqual(left[k],right[k]);
  function witness(data,summary){
    assert.equal(summary.evidence,'OBSERVED');assert.equal(summary.mode,'ENFORCE');
    const rows=data.rows.filter(r=>r.key.control);
    assert.equal(rows.length,1);const r=rows[0];assert.equal(r.seen,1);
    assert(r.key.cage&&r.first.controlEvent&&!r.first.exempt);
    const dx=Math.abs(a.center.x-r.key.cage.x),dz=Math.abs(a.center.z-r.key.cage.z);
    assert(dx+dz===7&&dx*dz===0&&r.key.cage.y===a.center.y);
    if(r.key.band==='LIT'){
      assert.equal(r.key.reason,'PASS');assert.equal(r.present,1);
    }else{
      assert.equal(r.key.band,'SHELTER');assert.equal(r.key.reason,'PROTECTED');assert.equal(r.cancelled,1);
    }
    return r;
  }
  const r=witness(left,a);assert.deepEqual(r,witness(right,b),'两个窗口没有记录到同一次标记入场');
  return {dimension:a.dimension,center:a.center,block:r.key.cage,windows:2,uniqueAttempts:1,
    present:r.present,cancelled:r.cancelled,runtimeAcceptancePassed:false};
}
// Compare the first decision of a matching group, never two aggregate
// totals. Different centers and start times can give different later counts.
function overlap(left,right){
  const a=inspect(left),b=inspect(right);
  for(const d of [left,right])assert.equal(d.schema,4);
  assert.notEqual(left.windowId,right.windowId,'同一窗口的重复导出');
  assert.equal(a.dimension,b.dimension);
  for(const k of ['rules','formation','farm'])assert.deepEqual(left[k],right[k]);
  for(const s of [a,b]){
    assert.equal(s.mode,'ENFORCE');assert.equal(s.evidence,'OBSERVED');
    assert.equal(s.missing,0,'有入场记录未能核实');
  }
  const events=new Map(right.rows.filter(r=>r.witness).map(r=>[r.witness.event,r]));
  const matches=[];
  for(const r of left.rows){
    if(!r.witness||!events.has(r.witness.event))continue;
    const other=events.get(r.witness.event);
    assert.deepEqual(r.witness,other.witness,'同次入场的刻末状态不一致');
    assert.deepEqual(r.first,other.first,'同次入场的压力或坐标不一致');
    // control is relative to the observation center, not the spawn location.
    assert.deepEqual({...r.key,control:false},{...other.key,control:false},'同次入场的判定不一致');
    matches.push({tick:r.first.tick,point:r.first.point,source:r.key.raw,entity:r.key.entity,
      band:r.key.band,reason:r.key.reason,outcome:r.witness.outcome});
  }
  assert(matches.length,'两份报告没有共同的分组首例，无法推断共享结果');
  return {dimension:a.dimension,centers:[a.center,b.center],matchedExamples:matches.length,matches,
    runtimeAcceptancePassed:false};
}
module.exports={plan,compare,shared,overlap};
if(require.main===module){
  const [mode,file,last]=process.argv.slice(2),read=p=>JSON.parse(fs.readFileSync(p,'utf8'));
  assert(['plan','compare','shared','overlap'].includes(mode));
  const result=mode==='plan'?plan(read(file),last):({shared,compare,overlap})[mode](read(file),read(last));
  console.log(JSON.stringify(result,null,2));
}
