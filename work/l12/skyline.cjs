'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const finite=(n,min=0)=>Number.isFinite(n)&&n>=min;
const integer=(n,min=-Number.MAX_SAFE_INTEGER,max=Number.MAX_SAFE_INTEGER)=>Number.isSafeInteger(n)&&n>=min&&n<=max;
const doors=['CRIMSON','GOLD','UNSTABLE'];
const inside=(geometry,x,z)=>x>=geometry.rootX&&x<geometry.rootX+geometry.width&&
  z>=geometry.rootZ&&z<geometry.rootZ+geometry.depth;

// Validate the distinction between geometry, one session's actual generation
// callback and a placed portal. Never promote a planned spot to a test pass.
function inspect(s){
  assert.equal(s.version,2,'需要第 2 版 skyline 报告');
  const {run:r,local:t,geometry:g,inspection:i,possibleSite:p}=s;
  assert.ok(typeof s.profile==='string'&&r&&integer(r.chunkX)&&integer(r.chunkZ)&&integer(r.gameTime,0));
  assert.ok(integer(r.view,1)&&integer(r.simulation,1)&&integer(r.players,0)&&typeof r.naturalEnabled==='boolean');
  assert.ok(integer(s.spacingBlocks,16,256)&&integer(s.pendingSections,0));
  assert.equal(s.enabled,s.profile==='mozu_survival'&&r.naturalEnabled);
  assert.ok(typeof s.observedHere==='boolean'&&Array.isArray(s.recent)&&s.recent.length<=32);
  for(const recent of s.recent)assert.ok(recent.floors===8&&doors.includes(recent.proposedDoor));
  const tower=s.localStatus==='TOWER';
  if(g){
    assert.ok(integer(g.rootX)&&integer(g.rootZ)&&integer(g.width,1,16)&&integer(g.depth,1,16)&&
      integer(g.floors,0,256)&&integer(g.ground)&&inside(g,r.chunkX,r.chunkZ));
    if(s.profile==='mozu_survival')assert.equal(s.localStatus,g.floors!==8?'NOT_MAXIMUM':g.ruinY!=null?'RUIN':'TOWER');
  }
  if(!tower){
    assert.ok(!t&&!p&&!i&&!s.observedHere,'低楼、残楼或区域未知时不应有楼顶门提案');
    if(['NOT_MAXIMUM','RUIN'].includes(s.localStatus))assert.ok(g&&s.profile==='mozu_survival');
  }else{
    assert.equal(s.profile,'mozu_survival');
    assert.ok(g&&g.floors===8&&g.ruinY==null&&t&&t.floors===8&&doors.includes(t.proposedDoor));
    assert.equal(t.x,r.chunkX*16+8);assert.equal(t.z,r.chunkZ*16+8);
    assert.equal(t.plannedRoofY,g.ground+48);
    const placed=[t.entranceX,t.entranceY,t.entranceZ].filter(v=>v!=null);
    if(placed.length){
      assert.ok(placed.length===3&&placed.every(v=>integer(v))&&!p&&!i&&inside(g,t.entranceX>>4,t.entranceZ>>4));
      assert.ok(!['PREVIEW','WAITING','UNTRACKED','ATTEMPTED'].includes(t.state));
      if((t.entranceX>>4)===r.chunkX&&(t.entranceZ>>4)===r.chunkZ)
        assert.ok(integer(t.entranceY,t.plannedRoofY,t.plannedRoofY+6));
    }else assert.ok(['WAITING','SPACING','OCCUPIED','NO_SITE','WRITE_ERROR','PREVIEW','UNTRACKED','ATTEMPTED'].includes(t.state));
    if(i){
      assert.ok(['READY','NO_LANE','UNSAFE','OCCUPIED','SPACING'].includes(i.result));
      assert.ok(integer(i.spacingChecks,0,144)&&integer(i.safetyChecks,0,192)&&integer(i.occupancyChecks,0,144));
      assert.equal(i.result==='READY',!!p);
      assert.deepEqual(i.site??null,p??null);
      if(p){
        assert.ok(integer(p.x,r.chunkX*16+2,r.chunkX*16+13)&&integer(p.z,r.chunkZ*16+2,r.chunkZ*16+13));
        assert.ok(integer(p.y,t.plannedRoofY,t.plannedRoofY+6)&&integer(p.facing,0,3));
        assert.ok(i.spacingChecks>=1&&i.safetyChecks>=2&&i.occupancyChecks>=1);
      }
    }else assert.ok(!p);
  }
  return {profile:s.profile,local:s.localStatus,floors:g?.floors??null,door:t?.proposedDoor??null,
    recordedState:t?.state??null,inspection:i?.result??null,observedHere:s.observedHere,
    previewReady:!!(t?.state==='PREVIEW'&&!s.enabled&&s.observedHere&&p),
    runtimeAcceptancePassed:false};
}

function segment(a,b,profile){
  for(const s of [a,b]){
    inspect(s);assert.equal(s.profile,profile);
    const {run:r,timing:t}=s;
    assert.ok(typeof r.session==='string'&&r.session&&typeof r.seedGroup==='string'&&r.seedGroup);
    assert.equal(r.naturalEnabled,false,'只比较正式自然入口关闭时的样本');
    assert.equal(r.players,1,'只比较单人窗口');
    assert.ok(t&&integer(t.total,0)&&t.window===Math.min(100,t.total));
    if(t.status==='EMPTY'&&s===a)assert.equal(t.total,0);
    else assert.ok(t.status==='OK'&&t.total>0&&finite(t.averageMillis)&&integer(t.p95Millis,0)&&
      integer(t.peakMillis,t.p95Millis)&&t.averageMillis<=t.peakMillis,'没有有效的生成计时');
  }
  for(const k of ['session','seedGroup','view','simulation'])assert.equal(a.run[k],b.run[k],k);
  assert.ok(b.run.gameTime>a.run.gameTime,'起止顺序错误或已重启');
  const count=b.timing.total-a.timing.total;
  assert.ok(count>=100&&b.timing.window===100,'本段未新增 100 个计时样本，可能混入旧窗口');
  const {averageMillis,p95Millis,peakMillis}=b.timing;
  return {addedSamples:count,window:100,averageMillis,p95Millis,peakMillis};
}

function compare(a,b,c,d){
  const baseline=segment(a,b,'default'),survival=segment(c,d,'mozu_survival');
  assert.notEqual(a.run.session,c.run.session,'需要两个独立世界');
  for(const [x,y] of [[a,c],[b,d]])for(const k of ['seedGroup','view','simulation','chunkX','chunkZ'])
    assert.equal(x.run[k],y.run[k],'两组条件不一致 '+k);
  return {baseline,survival,differenceMillis:{mean:survival.averageMillis-baseline.averageMillis,
    p95:survival.p95Millis-baseline.p95Millis,peak:survival.peakMillis-baseline.peakMillis},
    scope:'仅比较 Lost Cities 末尾各 100 次计时。沿途路线需人工一致，无法推断整服性能。',runtimeAcceptancePassed:false};
}
if(require.main===module){
  try{
    const files=process.argv.slice(2);
    assert.ok([1,4].includes(files.length),'传入一份调查，或依次传入 default 起止、mozu_survival 起止四份调查');
    const rows=files.map(f=>JSON.parse(fs.readFileSync(f,'utf8')));
    console.log(JSON.stringify(rows.length===1?inspect(rows[0]):compare(...rows),null,2));
  }catch(e){console.error(e.message);process.exitCode=1;}
}
module.exports={inspect,compare};
