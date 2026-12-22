'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const finite=(n,min=0)=>Number.isFinite(n)&&n>=min;
const integer=(n,min=-Number.MAX_SAFE_INTEGER,max=Number.MAX_SAFE_INTEGER)=>Number.isSafeInteger(n)&&n>=min&&n<=max;
const doors=['CRIMSON','GOLD','UNSTABLE'];
const phases=['NEW','PREPARING','RESERVED','GENERATING','READY','FAILED','CLOSING','CLOSED'];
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
  if(s.physical!=null){
    assert(tower&&t&&t.entranceX!=null,'没有本楼入口记录却有门体结论');
    const elsewhere=(t.entranceX>>4)!==r.chunkX||(t.entranceZ>>4)!==r.chunkZ;
    assert(['OTHER_SECTION','UNLOADED','RECORD_MISMATCH','BROKEN_HALVES','NO_RIFT','WRONG_TARGET',
      'INTACT','CLOSED_CLEAR','CLOSED_REMNANT'].includes(s.physical));
    if(s.physical!=='RECORD_MISMATCH'){
      assert.equal(s.physical==='OTHER_SECTION',elsewhere);
      if(!elsewhere&&s.physical!=='UNLOADED')assert.equal(s.physical.startsWith('CLOSED_'),t.state==='CLOSED');
    }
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
      assert.ok(phases.includes(t.state));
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
    recordedState:t?.state??null,physical:s.physical??null,inspection:i?.result??null,observedHere:s.observedHere,
    previewReady:!!(t?.state==='PREVIEW'&&!s.enabled&&s.observedHere&&p),
    runtimeAcceptancePassed:false};
}

// Three reports: eligible preview, placed door BEFORE entry, same spot after
// reopening. A fourth (before quitting) compares the saved lifecycle too.
function revisit(...rows){
  assert([3,4].includes(rows.length));
  const [a,b]=rows,last=rows.at(-1);
  const reports=rows.map(inspect);
  assert(reports[0].previewReady,'首份必须是本次生成的合格楼顶预览');
  assert.equal(b.local?.state,'NEW','首次进门前须先记录刚放置的门');
  const p=a.possibleSite;
  for(const [index,s] of rows.entries()){
    assert.equal(s.enabled,false);
    assert.equal(s.profile,'mozu_survival');
    assert.deepEqual(s.geometry,a.geometry);
    assert.equal(s.spacingBlocks,a.spacingBlocks);
    for(const k of ['chunkX','chunkZ','seedGroup'])assert.equal(s.run[k],a.run[k],k);
    for(const k of ['session','seedGroup'])assert.ok(typeof s.run[k]==='string'&&s.run[k]);
    for(const k of ['building','proposedDoor','plannedRoofY'])assert.equal(s.local[k],a.local[k],k);
    assert(s.local.building);
    if(!index)continue;
    if(s===last)assert.notEqual(s.run.session,a.run.session,'最后一份必须来自重载后的新会话');
    else assert.equal(s.run.session,a.run.session);
    assert.ok(s.run.gameTime>rows[index-1].run.gameTime,'请按时间顺序导出，不能重复使用旧报告');
    assert.deepEqual([s.local.entranceX,s.local.entranceY,s.local.entranceZ],[p.x,p.y,p.z],'门位与预览不一致');
    const closed=s.local.state==='CLOSED';
    assert(['NEW','READY','CLOSED'].includes(s.local.state),'生成尚未结束或已失败');
    if(closed)assert.notEqual(s.local.proposedDoor,'CRIMSON');
    if(s.physical!=null)assert.equal(s.physical,closed?'CLOSED_CLEAR':'INTACT','请检查门体与目标');
  }
  if(rows.length===4)assert.equal(rows[2].local.state,last.local.state,'存退前后阶段不一致');
  return {door:a.local.proposedDoor,site:{x:p.x,y:p.y,z:p.z},reloaded:last.local.state,
    comparedSavePhase:rows.length===4,physicalChecked:rows.slice(1).every(s=>s.physical!=null),
    scope:'仅对照楼顶登记、门位与已有门体证据。需人工确认同一存档、实际通行和回程。',runtimeAcceptancePassed:false};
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
    const check=files[0]==='revisit';if(check)files.shift();
    assert.ok((check?[3,4]:[1,4]).includes(files.length),check?'revisit 需要预览、放置、可选的存退前报告和重载后报告':'传入一份调查，或依次传入 default 起止、mozu_survival 起止四份调查');
    const rows=files.map(f=>JSON.parse(fs.readFileSync(f,'utf8')));
    console.log(JSON.stringify(check?revisit(...rows):rows.length===1?inspect(rows[0]):compare(...rows),null,2));
  }catch(e){console.error(e.message);process.exitCode=1;}
}
module.exports={inspect,compare,revisit};
