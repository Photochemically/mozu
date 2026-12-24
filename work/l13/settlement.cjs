'use strict';
// Read-only paired reports. No extrapolation from possible starts and no claim of runtime acceptance.
const fs=require('node:fs'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs');
const {inspect,compare}=require('./routing-pair.cjs');
const {site}=require('./village-farm.cjs');
const farm='born_in_chaos_v1:farm',int=Number.isSafeInteger;
const key=r=>r.x+','+r.z;
const distance=(x,z,a,b)=>Math.max(Math.abs(x-a),Math.abs(z-b));
function evidence(run,routed){
  const q=run.q,s=q.settlements;
  assert.equal(s?.version,2,'需要新建的第二版双世界');
  for(const [rows,cap] of [[s.buffers,256],[s.preserved,256],[s.farmConflicts,64]]){
    assert.ok(rows.length<=(routed?cap:0),'对照世界被改写或记录超限');
    assert.equal(new Set(rows.map(key)).size,rows.length,'重复保护记录');
    for(const r of rows)assert.ok(int(r.x)&&int(r.z));
  }
  for(const r of [...s.buffers,...s.preserved]){
    assert.match(r.structure,/^[a-z0-9_.-]+:[a-z0-9_./-]+$/);
    const border=s.buffers.includes(r);
    if(border){
      assert.ok(int(r.neighborX)&&int(r.neighborZ));
      assert.equal(distance(r.x,r.z,r.neighborX,r.neighborZ),1,'隔离带超出相邻范围');
    }
    const source=run.chunks.get(border?r.neighborX+','+r.neighborZ:key(r));
    if(source)assert.ok(r.structure===farm?source.land.farms:source.land.villages,'保护记录缺少对应引用');
  }
  for(const r of s.farmConflicts){
    assert.ok(int(r.attempts)&&r.attempts>=0&&r.attempts<=24);
    const c=run.chunks.get(key(r));
    if(!('targetX' in r)&&!('targetZ' in r)){
      assert.ok(!c?.starts.includes(farm),'冲突放弃却写入了农场');
      continue;
    }
    assert.ok(int(r.targetX)&&int(r.targetZ)&&r.attempts>0);
    const d=distance(r.x,r.z,r.targetX,r.targetZ);
    assert.ok(d>0&&d<=5,'换址越界');
    if(c){
      assert.ok(c.starts.includes(farm)&&c.farms?.length===1,'换址丢失');
      const [x,,z]=c.farms[0].origin;
      assert.deepEqual([x,z],[16*r.targetX,16*r.targetZ],'换址未兑现');
    }
  }
}
function summarize(groups){
  assert.ok(groups.length);
  const seen=new Map(),chunks=new Set(),preserved=new Set(),buffers=new Set(),moves=new Map();
  const changed=new Set(),pending=new Set(),farms=new Set(),after=new Set(),village=new Set();
  let pair,seedGroup;
  for(const [control,routed,reload] of groups){
    const a=inspect(control,'control'),b=inspect(routed,'routed'),z=reload&&inspect(reload,'routed');
    compare(control,routed,reload);
    pair??=b.q.pair;seedGroup??=b.q.seedGroup;
    assert.equal(b.q.pair,pair,'混用双世界');assert.equal(b.q.seedGroup,seedGroup);
    evidence(a,false);evidence(b,true);if(z)evidence(z,true);
    const s=b.q.settlements;
    for(const r of s.preserved)if(b.chunks.get(key(r))?.fresh)preserved.add(key(r));
    for(const r of s.buffers)if(b.chunks.get(key(r))?.fresh)buffers.add(key(r));
    for(const r of s.farmConflicts){
      const k=key(r);
      if(moves.has(k))assert.deepEqual(r,moves.get(k),'换址记录变化');
      moves.set(k,r);
      if(!('targetX' in r))changed.add(k+' 冲突点无可用农场位置');
    }
    for(const [k,c] of b.chunks){
      const l=a.chunks.get(k);
      if(!c.fresh||!l?.fresh)continue;
      chunks.add(k);
      if(c.land.overlap==='UNLOADED')pending.add(k+' 共同引用起点未加载');
      else if(c.land.overlap&&c.land.overlap!=='CLEAR')changed.add(k+' 农场与村庄仍冲突或起点异常');
      for(const id of l.starts)if(id===farm||id.startsWith('minecraft:village_')){
        if(!c.starts.includes(id))changed.add(k+' 缺少 '+id);
        else if(id!==farm)village.add(k);
      }
      if(c.starts.includes(farm)){
        assert.equal(c.farms?.length,1,'缺少完整小农场');
        const f=c.farms[0];
        assert.ok(Array.isArray(f.soilLoss),'缺少田地明细');
        const [x,,y]=f.origin;
        if(!moves.has(k)&&(x!==c.x*16||y!==c.z*16))pending.add(k+' 需导出换址时的报告');
        const state=site(f,'routed',routed.gameTime);
        for(const msg of state.changed)changed.add(k+' '+msg);
        for(const msg of state.pending)pending.add(k+' '+msg);
        farms.add(k);
        const re=z?.chunks.get(k);
        if(re){
          assert.equal(re.farms?.length,1);
          const r=re.farms[0];
          assert.deepEqual(r.origin,f.origin);assert.equal(r.rotation,f.rotation);
          const check=site(r,'routed',reload.gameTime);
          for(const msg of check.changed)changed.add(k+' 重载 '+msg);
          for(const msg of check.pending)pending.add(k+' 重载 '+msg);
          if(f.farmers.length&&r.farmers.length)assert.equal(r.farmers[0].id,f.farmers[0].id);
          after.add(k);
        }
      }
      for(const proposal of c.slots){
        const prev=seen.get(proposal.id);
        if(prev){
          for(const p of ['x','z','door','wildTicket','spaced'])assert.equal(prev[p],proposal[p]);
          if(prev.attempted&&proposal.attempted){
            for(const p of ['matches','placedX','placedY','placedZ'])assert.equal(prev[p],proposal[p]);
            if(prev.land||!proposal.land)continue;
          }
          if(prev.attempted&&!proposal.attempted)continue;
        }
        seen.set(proposal.id,proposal);
      }
    }
  }
  const byLand={},decisions={},actual={CITY:0,VILLAGE:0,WILD:0,UNKNOWN:0},doors=[];
  let open=0;
  for(const s of seen.values()){
    const label=s.land??'UNKNOWN';
    if(!s.attempted)open++;
    byLand[label]=(byLand[label]||0)+1;
    decisions[s.decision]=(decisions[s.decision]||0)+1;
    if(!s.matches)continue;
    for(const p of doors)assert.ok(Math.hypot(s.placedX-p.x,s.placedZ-p.z)>=48,'相邻窗口的门过近');
    doors.push({x:s.placedX,y:s.placedY,z:s.placedZ,kind:s.door,land:label});
    actual[label]++;
  }
  if(!chunks.size)pending.add('缺少双方同址新区块');
  if(!village.size)pending.add('缺少保留的村庄起点');
  if(!farms.size||after.size<farms.size)pending.add('缺少农场或重载');
  if(!preserved.size||!buffers.size)pending.add('缺少原址保护或相邻避让证据');
  if(![...moves.values()].some(r=>'targetX' in r&&farms.has(key(r))))pending.add('尚未核实一次成功换址');
  if(!actual.CITY||!actual.VILLAGE||!decisions.WILDERNESS)pending.add('缺少城市门、村庄门或野外拒绝样本');
  if(actual.UNKNOWN||open)pending.add('落门区域未知或仍在等待');
  return {runtimeAcceptancePassed:false,pairedFreshChunks:chunks.size,protected:preserved.size,buffered:buffers.size,
    villageStarts:village.size,farms:farms.size,reloadedFarms:after.size,conflicts:[...moves.values()],
    slots:seen.size,byLand,decisions,open,actual,doors,
    observedSettlementShare:doors.length&&!actual.UNKNOWN?(actual.VILLAGE+actual.CITY)/doors.length:null,
    changed:[...changed],pending:[...pending]};
}
module.exports={summarize};
if(require.main===module){
  const paths=process.argv.slice(2);
  const step=paths[0]==='--reload'?3:2;
  if(step===3)paths.shift();
  assert.ok(paths.length&&paths.length%step===0,'settlement.cjs [--reload] A.json B.json [B-reload.json] ...');
  const groups=[];
  while(paths.length)groups.push(paths.splice(0,step).map(p=>parse(fs.readFileSync(p,'utf8'))));
  const result=summarize(groups);console.log(JSON.stringify(result,null,2));
  if(result.changed.length)process.exitCode=1;
  else if(result.pending.length)process.exitCode=2;
}
