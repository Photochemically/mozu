'use strict';
// Paired, same-chunk observations plus time-separated activity from the same stamped C1 resident.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {parse}=require('./field-check.cjs');
const {compare,inspect}=require('./routing-pair.cjs');
const farm='born_in_chaos_v1:farm';
const house=/^(plains|snowy|savanna|desert|taiga)_(engineer|machinist|electrician|outfitter|gunsmith)$/;
const pool=/^minecraft:village\/(plains|snowy|savanna|desert|taiga)\/houses$/;
const village=/^minecraft:village_(plains|snowy|savanna|desert|taiga)$/;
const nat=n=>assert.ok(Number.isSafeInteger(n)&&n>=0,'invalid count');
const pos=p=>assert.ok(Array.isArray(p)&&p.length===3&&p.every(Number.isSafeInteger),'invalid coordinate');
const uuid=id=>assert.match(id,/^(?![0-]+$)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/);
function housing(run){
  const q=run.q,removed=q.side==='routed',names=new Map();
  let count=0,vanilla=0;
  for(const [key,v] of Object.entries(q.housingPools)){
    assert.match(key,pool);
    [v.draws,v.input,v.output,v.vanilla].forEach(nat);
    assert.ok(v.draws>0);
    let offered=0;
    for(const [name,n] of Object.entries(v.careers)){
      assert.match(name,house);nat(n);assert.ok(n>0);
      names.set(name,(names.get(name)||0)+n);
      offered+=n;
    }
    assert.ok(v.input>=v.vanilla+offered,'候选明细超出总数');
    assert.equal(v.output,v.input-(removed?offered:0),'住宅池额外减少或过滤不完整');
    count+=offered;vanilla+=v.vanilla;
  }
  assert.equal(q.careerOffers,count);
  assert.equal(q.careerFiltered,removed?count:0);
  for(const cell of run.chunks.values()){
    const detailed=cell.villages??[];
    assert.deepEqual(detailed.map(x=>x.id).sort(),cell.starts.filter(id=>village.test(id)).sort(),'缺少实际村庄拼图记录');
    let careers=0;
    for(const v of detailed){
      nat(v.pieces);nat(v.vanillaHouses);
      assert.ok(v.pieces>0&&v.pieces>=v.vanillaHouses+v.careers.length);
      assert.equal(new Set(v.careers.map(s=>s.origin.join(','))).size,v.careers.length);
      for(const c of v.careers){assert.match(c.name,house);pos(c.origin);careers++;}
    }
    assert.equal(cell.careerPieces,careers);
  }
  return {vanilla,careers:Object.fromEntries(names)};
}
function villages(a,b,again){
  const control=housing(a),routed=housing(b),same=[],pending=[];
  if(again)housing(again);
  for(const [k,l] of a.chunks){
    const r=b.chunks.get(k);
    if(!l.fresh||!r?.fresh||l.startsThisSession===false||r.startsThisSession===false)continue;
    for(const v of l.villages??[]){
      const dest=r.villages?.find(x=>x.id===v.id);
      if(!dest)continue;
      assert.equal(dest.careers.length,0,'分流后仍有 IE 职业房');
      const filtered=v.careers.map(x=>x.name);
      const theme=v.id.split('_')[1],poolKey='minecraft:village/'+theme+'/houses';
      const drawn=filtered.filter(name=>a.q.housingPools[poolKey]?.careers[name]>0&&b.q.housingPools[poolKey]?.careers[name]>0
        &&a.q.housingPools[poolKey].vanilla&&b.q.housingPools[poolKey].vanilla);
      const later=again?.chunks.get(k);
      if(later){
        assert.equal(later.fresh,false);
        assert.deepEqual(later.villages?.find(x=>x.id===v.id),dest,'重载后村庄拼图改变');
      }
      same.push({chunk:k,id:v.id,vanillaBefore:v.vanillaHouses,vanillaAfter:dest.vanillaHouses,
        controlHouses:filtered,sessionCandidates:drawn,reloaded:!!later});
    }
  }
  const samples=same.filter(s=>s.sessionCandidates.length&&s.vanillaBefore&&s.vanillaAfter);
  if(!samples.length||!control.vanilla||!routed.vanilla)pending.push('缺少双方同址的原版住宅与对照组 IE 职业房');
  if(!samples.some(s=>s.reloaded))pending.push('尚缺该村庄重载记录');
  return {control,routed,same,pending};
}
function at(row,x,y,z){
  const [a,b,c]=row.origin;
  switch(row.rotation){
    case 'NONE':return [a+x,b+y,c+z];
    case 'CLOCKWISE_90':return [a-z,b+y,c+x];
    case 'CLOCKWISE_180':return [a-x,b+y,c-z];
    case 'COUNTERCLOCKWISE_90':return [a+z,b+y,c-x];
    default:assert.fail('unknown rotation');
  }
}
const cropActions={immediateReplants:'immediateReplantsAt',bareHarvests:'bareHarvestsAt'};
const history={trades:'lastTrade',refills:'lastRefill',harvests:'harvestsAt',plantings:'plantingsAt'};
function restState(row,f,time){
  const r=f.rest;
  assert.ok(f.routed&&r&&['PENDING','CLAIMED','ASSIGNED','SKIPPED','OBSTRUCTED','UNAVAILABLE'].includes(r.lodging)
    &&typeof r.sleepingHere==='boolean'&&(!r.sleepingHere||row.bed==='PRESENT'),'住宿状态异常');
  if(r.lodging==='CLAIMED')assert.equal(f.arrival,'CLAIMED','未认岗先认床');
  nat(r.nights);nat(r.mornings);
  assert.ok(r.mornings<=r.nights&&!!r.nights===('nightDay' in r),'过夜次数不符');
  if(r.nights)nat(r.nightDay);
  for(const [count,at] of [['nights','nightAt'],['mornings','morningAt']]){
    assert.equal(!!r[count],at in r,'缺少过夜时间');
    if(r[count]){nat(r[at]);assert.ok(r[at]<=time,'过夜时间晚于导出');}
  }
  if(r.mornings)assert.ok(r.nightAt!==r.morningAt&&(r.mornings<r.nights||r.morningAt>r.nightAt)
    &&r.morningAt-r.nightAt<=24000,'过夜时间矛盾');
  const morning=!!r.mornings&&r.morningAt>r.nightAt;
  if('sameDay' in r)assert.ok(typeof r.sameDay==='boolean'&&(!r.sameDay||morning&&time-r.morningAt<24000),'苏醒日期异常');
  if(['hintAt','hintMorning','lastHint','stationHints','fieldHints'].some(k=>k in r)){
    for(const k of ['hintAt','hintMorning','stationHints','fieldHints'])nat(r[k]);
    assert.ok('sameDay' in r&&r.hintMorning>0&&r.hintMorning<=r.morningAt&&r.hintAt>=r.hintMorning+100
      &&r.hintAt-r.hintMorning<24000&&r.hintAt<=time&&(r.hintMorning===r.morningAt||r.hintAt<r.morningAt)
      &&r.stationHints<=2&&r.fieldHints<=2
      &&(r.lastHint==='STATION'&&r.stationHints>0||r.lastHint==='FIELD'&&r.fieldHints>0),'引导记录异常');
  }
  if(['returns','returnAt','returnAction','reservedAt'].some(k=>k in r)){
    nat(r.returns);nat(r.returnAt);
    assert.ok(r.lodging==='CLAIMED'&&r.returns>0&&r.returnAt<=time
      &&['REDIRECT','RETURN','CLAIM'].includes(r.returnAction),'返场记录异常');
    if('reservedAt' in r){
      nat(r.reservedAt);
      assert.ok(r.reservedAt<=r.returnAt&&(r.reservedAt<r.returnAt||r.returnAction==='CLAIM'),'工位申请时间异常');
    }
  }
  const after=t=>morning&&r.sameDay!==false&&t>r.morningAt;
  return {...r,morning,workAfter:after(f.lastStationWorkAt??f.stationWorkAt),
    harvestAfter:after(f.harvestsAt),plantAfter:after(f.plantingsAt),refillAfter:after(f.lastRefill)};
}
function checkRest(f,g,lo){
  if(!f.rest)return;
  const a=f.rest,b=g.rest;
  assert.ok(b&&f.id===g.id,'过夜身份或记录缺失');
  if(a.lodging!=='PENDING')assert.equal(a.lodging,b.lodging,'首次住宿记录改变');
  for(const [key,at] of [['nights','nightAt'],['mornings','morningAt']]){
    assert.ok(b[key]>=a[key],'过夜计数回退');
    if(b[key]===a[key])assert.equal(b[at],a[at],'未新增过夜却改变时间');
    else assert.ok(b[at]>=lo&&b[at]>(a[at]??-1),'新增过夜时间倒退');
  }
  if(a.returns!==undefined||b.returns!==undefined){
    assert.ok(b.returns>=(a.returns??0)&&(b.reservedAt??-1)>=(a.reservedAt??-1),'返场计数回退');
    if(a.returns===b.returns){
      for(const k of ['returnAt','returnAction','reservedAt'])assert.equal(a[k],b[k],'返场记录变化');
    }else assert.ok(b.returnAt>=lo&&b.returnAt>(a.returnAt??-1),'返场时间倒退');
  }
  if(a.hintAt!==undefined||b.hintAt!==undefined){
    if(a.hintAt===b.hintAt){
      for(const k of ['hintMorning','stationHints','fieldHints','lastHint'])assert.equal(b[k],a[k],'引导记录变化');
    }else{
      assert.ok(b.hintAt>=lo&&b.hintAt>=(a.hintAt??-200)+200&&b.hintMorning>=(a.hintMorning??0),'引导时间回退');
      const same=b.hintMorning===a.hintMorning;
      const station=b.stationHints-(same?a.stationHints:0),field=b.fieldHints-(same?a.fieldHints:0);
      assert.ok(station>=0&&field>=0&&(b.lastHint==='FIELD'?field:station)>0,'引导计数回退');
    }
  }
  if(b.nights===a.nights)assert.equal(a.nightDay,b.nightDay,'过夜日期变化');
  else assert.ok(b.nightDay-(a.nightDay??-1)>=b.nights-a.nights,'过夜日期倒退');
}
function site(row,side,time){
  const pending=[],changed=[],hints=[];
  nat(time);pos(row.origin);
  for(const [key,p] of Object.entries({station:[9,1,4],home:[13,2,9],chest:[11,2,9],water:[4,0,6]}))
    assert.deepEqual(row[key],at(row,...p),'模板坐标不符 '+key);
  for(const key of ['bed','crate','irrigation']){
    const value=row[key];
    assert.ok(['UNLOADED','PRESENT',key==='irrigation'?'DRY':'CHANGED'].includes(value));
    if(value==='UNLOADED')pending.push(key+' 未加载');
    else if(value!=='PRESENT')changed.push(key);
  }
  for(const n of [row.unloaded,row.wet,row.farmland,row.ripe,row.growing,row.empty,row.other,row.wheat,row.lit,row.randomTickSpeed])nat(n);
  assert.equal(row.ripe+row.growing+row.empty+row.other+row.unloaded,37,'耕地列数不符');
  assert.ok(row.wet<=row.farmland&&row.farmland<=37-row.unloaded&&row.wheat<=row.ripe+row.growing&&row.lit<=37-row.unloaded);
  if(row.unloaded)pending.push('田地未全部加载');
  if(row.farmland<37-row.unloaded)changed.push('耕地缺失');
  if(!row.wet||row.wet<row.farmland)hints.push('检查灌溉');
  if(!row.lit)hints.push('当前光照不足，白天再看');
  if(!row.randomTickSpeed)hints.push('随机刻关闭');
  assert.equal(typeof row.mobGriefing,'boolean');
  if(!row.mobGriefing)hints.push('生物破坏规则关闭，另查模组干预');
  if(!row.ripe)hints.push('当前没有成熟作物');
  assert.ok(['UNLOADED','UNCLAIMED','OCCUPIED','BLOCK_MISSING','POI_MISSING'].includes(row.poi));
  if(['OCCUPIED','UNCLAIMED'].includes(row.poi)){
    [row.compost,row.free,row.capacity].forEach(nat);
    assert.ok(row.compost<=8&&row.capacity>0&&row.free<=row.capacity);
    assert.equal(row.free<row.capacity,row.poi==='OCCUPIED');
  }else if(row.poi==='UNLOADED')pending.push('堆肥桶未加载');
  else changed.push(row.poi);
  assert.ok(row.farmers.length<=1&&row.spirits.length<=1,'同址原生实体重复');
  row.spirits.forEach(uuid);
  if(!row.spirits.length)pending.push('范围内未见原南瓜之灵');
  const f=row.farmers[0];
  const result={origin:row.origin,rotation:row.rotation,station:row.station,poi:row.poi,
    farmland:row.farmland,moist:row.wet,lit:row.lit,wheat:row.wheat,ripe:row.ripe,seedlings:row.growing,
    spiritSeen:!!row.spirits.length,pending,changed,hints};
  if('prevented' in row){
    const {trampling,naturalHostiles}=row.prevented;
    nat(trampling);nat(naturalHostiles);
    const counters=result.preventedThisSession={trampling,naturalHostiles};
    if('blockedTargets' in row.prevented||'releasedTargets' in row.prevented){
      const {blockedTargets,releasedTargets}=row.prevented;
      nat(blockedTargets);nat(releasedTargets);
      Object.assign(counters,{blockedTargets,releasedTargets});
    }
    if('stoppedMelee' in row.prevented||'sparedBlocks' in row.prevented){
      const {stoppedMelee,sparedBlocks}=row.prevented;
      nat(stoppedMelee);nat(sparedBlocks);
      Object.assign(counters,{stoppedMelee,sparedBlocks});
    }
    assert.ok(side==='routed'||Object.values(counters).every(n=>n===0),'对照组不应拦截');
  }
  if('soilLoss' in row){
    assert.equal(row.soilLoss.length,37-row.unloaded-row.farmland,'耕地损失与实测不符');
    const expected=new Set();
    for(let x=2;x<=6;x++)for(let z=3;z<=10;z++)if(!(z===3&&(x===2||x===4)||z===6&&x===4))
      expected.add(at(row,x,0,z).join(','));
    for(const loss of row.soilLoss){
      pos(loss.at);assert.ok(expected.delete(loss.at.join(',')),'未知或重复田格');
      assert.match(loss.replacement,/^[a-z0-9_.-]+:[a-z0-9_./-]+$/);
      assert.notEqual(loss.replacement,'minecraft:farmland');
    }
    assert.deepEqual(row.farmerSpawn,at(row,12,2,4));
    for(const web of [row.spawnWeb,...row.farmers.map(v=>v.web)]){
      assert.ok(['CLEAR','WEB','UNLOADED'].includes(web));
      if(web==='UNLOADED')pending.push('未读到农夫或初始站位');
      if(web==='WEB')changed.push('农夫或初始站位有蛛网');
    }
    result.soilLoss=row.soilLoss;result.spawnWeb=row.spawnWeb;
  }
  if('access' in row){
    const labels={room:'室内通道',door:'西侧门',stairs:'台阶',station:'堆肥桶前',field:'田边'};
    assert.deepEqual(Object.keys(row.access).sort(),Object.keys(labels).sort(),'通路字段不全');
    for(const [part,label] of Object.entries(labels)){
      const state=row.access[part];
      assert.ok(['CLEAR','UNLOADED','WEB','BLOCKED'].includes(state),'通路状态不明');
      if(state==='UNLOADED')pending.push(label+'未加载');
      else if(state!=='CLEAR')changed.push(label+(state==='WEB'?'有蛛网':'原通路受阻或改建'));
    }
    result.access=row.access;
  }
  if(row.farmerEvents!==undefined){
    const events=row.farmerEvents;
    assert.ok(Array.isArray(events)&&events.length<=8);
    for(const e of events){
      uuid(e.id);nat(e.time);pos([e.x,e.y,e.z]);
      assert.ok(e.time<=time&&['TICK','LEFT','KILLED','DISCARDED','UNLOADED_TO_CHUNK','UNLOADED_WITH_PLAYER',
        'CHANGED_DIMENSION','CONVERTED'].includes(e.event),'农夫离场记录异常');
      if('actor' in e||'lastDamage' in e){
        assert.equal(e.event,'KILLED');
        const key=/^[a-z0-9_.-]+:[a-z0-9_./-]+$/;
        assert.match(e.lastDamage,key);
        if('actor' in e)assert.match(e.actor,key);
      }
    }
    result.farmerEvents=events;
    if(!f){
      if(events.some(e=>e.event==='CONVERTED'))hints.push('本次会话观察到原农夫转化为僵尸村民');
      const last=events.at(-1);
      hints.push(last?'本次会话最后记录 '+last.event+' @ '+[last.x,last.y,last.z].join(','):'本次会话未记到原农夫活动');
    }
  }
  if(!f){pending.push('范围内未见带来源的农夫');return result;}
  uuid(f.id);pos(f.position);
  if('health' in f||'maxHealth' in f||'insidePlot' in f){
    const {health,maxHealth,insidePlot}=f;
    assert.ok(Number.isFinite(health)&&Number.isFinite(maxHealth)&&health>=0&&maxHealth>0,'生命记录异常');
    const lo=at(row,0,1,0),hi=at(row,17,4,12);
    assert.equal(insidePlot,f.position.every((n,i)=>n>=Math.min(lo[i],hi[i])&&n<=Math.max(lo[i],hi[i])),'农场边界不符');
    result.vitals={health,maxHealth,insidePlot};
    if(!health)pending.push('原农夫当前生命为零');
    if('onPlot' in f){
      assert.ok(typeof f.onPlot==='boolean'&&(!insidePlot||f.onPlot),'农场脚下坐标异常');
      result.vitals.onPlot=f.onPlot;
    }
    if(!(f.onPlot??insidePlot))hints.push('原农夫已离开工作范围');
  }
  if('firstAccess' in f){
    const allowed={CLEAR:['CLAIMED','UNAVAILABLE','SKIPPED'],UNLOADED:['UNLOADED'],WEB:['OBSTRUCTED'],BLOCKED:['OBSTRUCTED']};
    assert.ok(row.access&&f.routed&&Object.hasOwn(allowed,f.firstAccess)&&allowed[f.firstAccess].includes(f.arrival),
      '首次通行与认岗结果矛盾');
    result.firstAccess=f.firstAccess;
  }
  if('stationWorkAt' in f){
    assert.ok(row.access&&f.routed,'非分流农夫记录到岗');
    nat(f.stationWorkAt);assert.ok(f.stationWorkAt<=time,'到岗时间晚于导出');
    result.stationWorkAt=f.stationWorkAt;
  }else if(row.access&&side==='routed')hints.push('尚未见农夫在原堆肥桶实际工作');
  if('stationVisits' in f||'lastStationWorkAt' in f){
    nat(f.stationVisits);nat(f.lastStationWorkAt);
    assert.ok(f.stationVisits>0&&f.lastStationWorkAt<=time&&f.stationWorkAt<=f.lastStationWorkAt
      &&(f.stationVisits===1)===(f.stationWorkAt===f.lastStationWorkAt)
      &&f.stationVisits<=f.lastStationWorkAt-f.stationWorkAt+1,'反复到岗时间或次数异常');
    result.stationVisits=f.stationVisits;
    result.lastStationWorkAt=f.lastStationWorkAt;
  }
  if(f.arrival==='OBSTRUCTED')assert.ok('firstAccess' in f,'缺少首次受阻的通路检查');
  assert.equal(f.tagged,true);
  assert.equal(f.routed,side==='routed');
  assert.equal(f.jobCleared,f.routed);assert.equal(f.homeCleared,f.routed);
  if(f.routed){
    assert.ok(['PENDING','CLAIMED','ASSIGNED','UNAVAILABLE','SKIPPED','MISSING','UNLOADED','OBSTRUCTED'].includes(f.arrival));
    if(f.arrival!=='CLAIMED')hints.push('首次认岗 '+f.arrival+'，单独核对后续自然认岗');
    if(f.arrival==='PENDING')pending.push('尚未执行首次认岗');
  }else assert.equal(f.arrival,'CONTROL');
  nat(f.seedItems);
  if(!f.seedItems)hints.push('农夫当前没有可识别的种植物品');
  for(const k of ['job','home'])assert.ok(['LOCAL','NONE','ELSEWHERE'].includes(f[k]));
  if(f.profession!=='minecraft:farmer')pending.push('原村民当前不是农夫');
  if(f.job!=='LOCAL'||row.poi!=='OCCUPIED')pending.push('未同时确认本站认领与占用');
  if(f.home!=='LOCAL')hints.push('尚未认领本地床');
  assert.equal(typeof f.initialized,'boolean');
  assert.ok(f.initialized||!f.offers.length);
  for(const o of f.offers){
    [o.base,o.quantity,o.uses,o.limit].forEach(nat);
    assert.ok(o.limit>0&&o.uses<=o.limit&&o.base>0&&o.quantity>0);
    assert.ok(typeof o.input==='string'&&typeof o.output==='string');
  }
  const orders=f.offers.filter(x=>x.output==='minecraft:emerald').map(x=>x.input);
  const original=[['minecraft:potato',26],['minecraft:beetroot',15]].every(([id,count])=>
    f.offers.some(o=>o.input===id&&o.base===count&&o.output==='minecraft:emerald'&&o.quantity===1&&o.limit===16));
  if(!original)(f.routed?pending:hints).push('原两笔农产品交易不齐');
  for(const [k,t] of Object.entries(history)){
    nat(f[k]);nat(f[t]);assert.ok(f[t]<=time&&(f[k]||f[t]===0));
  }
  if(Object.keys(cropActions).some(k=>k in f||cropActions[k] in f)){
    assert.ok(f.routed,'对照组出现分流耕作记录');
    for(const [k,t] of Object.entries(cropActions)){
      nat(f[k]);nat(f[t]);
      assert.ok(f[t]<=f.harvestsAt&&(f[k]||!f[t]),'收割分项时间异常');
      result[k]=f[k];result[t]=f[t];
    }
    assert.ok(f.immediateReplants+f.bareHarvests<=f.harvests&&f.immediateReplants<=f.plantings
      &&f.immediateReplantsAt<=f.plantingsAt,'补种与收割分项不符');
    if(f.bareHarvestsAt>f.plantingsAt)hints.push('最近一次收割后暂未见补种，请对照空田和余种');
  }
  if('rest' in f){
    result.rest=restState(row,f,time);
    if(f.home!=='LOCAL')hints.push('当前未认领本屋床位，请检查床和实际睡眠');
    if(result.rest.morning&&!(result.rest.workAfter&&result.rest.harvestAfter&&result.rest.plantAfter))
      hints.push('已观察到次日起床，仍待新到岗、收割和补种');
  }
  return {...result,profession:f.profession,job:f.job,home:f.home,arrival:f.arrival,original,orders,seedItems:f.seedItems,
    trades:f.trades,refills:f.refills,harvests:f.harvests,plantings:f.plantings};
}
function progress(a,b,lo,hi){
  const f=a.farmers[0],g=b.farmers[0];
  assert.deepEqual(a.origin,b.origin);assert.equal(a.rotation,b.rotation);
  if(a.spirits.length&&b.spirits.length)assert.equal(a.spirits[0],b.spirits[0],'南瓜之灵身份改变');
  if(!f||!g)return;
  assert.equal(f.id,g.id,'原农夫被更换');
  checkRest(f,g,lo);
  if('firstAccess' in f)assert.equal(g.firstAccess,f.firstAccess,'首次通行记录变化');
  if('stationWorkAt' in f)assert.equal(g.stationWorkAt,f.stationWorkAt,'首次到岗记录变化');
  if(f.arrival!=='PENDING')assert.equal(g.arrival,f.arrival,'首次认岗结果改变');
  const counters={...history};
  if('stationVisits' in f)counters.stationVisits='lastStationWorkAt';
  if('immediateReplants' in f)Object.assign(counters,cropActions);
  for(const [key,t] of Object.entries(counters)){
    assert.ok(g[key]>=f[key]&&g[t]>=f[t]&&g[t]<=hi,key+' 记录回退');
    if(g[key]===f[key])assert.equal(g[t],f[t]);
    else assert.ok(g[t]>=lo&&(key!=='stationVisits'||g[t]>f[t]),key+' 时间异常');
  }
  // Report only activity observed between exports. A reload with unchanged totals
  // proves persistence but must not count as another shift.
  const diff={};
  for(const key of Object.keys(counters))diff[key]=g[key]-f[key];
  if('immediateReplants' in diff){
    assert.ok(diff.immediateReplants+diff.bareHarvests===diff.harvests
      &&diff.immediateReplants<=diff.plantings,'新增耕作与分项不符');
  }
  if(f.rest&&g.rest){
    diff.nights=g.rest.nights-f.rest.nights;
    diff.mornings=g.rest.mornings-f.rest.mornings;
  }
  return diff;
}
function verify(control,routed,activity,reload,mode='both'){
  assert.ok(['farm','village','both'].includes(mode));
  const baseline=compare(control,routed);
  const a=inspect(control,'control'),b=inspect(routed,'routed'),
    w=activity&&inspect(activity,'routed'),z=reload&&inspect(reload,'routed');
  for(const r of [w,z])if(r){
    for(const k of ['version','padRadius','wildRadius','infillLimit','infillChecks'])
      assert.equal(r.q.settlements?.[k],b.q.settlements?.[k],'农场选址版本不一致 '+k);
    assert.equal(r.q.pair,b.q.pair);assert.equal(r.q.seedGroup,b.q.seedGroup);
    assert.notEqual(r.load,a.load);assert.notEqual(r.q.session,a.q.session);
  }
  if(w){
    assert.equal(w.load,b.load);assert.equal(w.q.session,b.q.session);
    assert.ok(activity.gameTime>routed.gameTime);
  }
  if(z){
    assert.notEqual(z.load,b.load);assert.notEqual(z.q.session,b.q.session);
    assert.ok(reload.gameTime>=(activity??routed).gameTime);
  }
  const out={mode,pending:[],changed:[],otherPairGaps:baseline.missing,runtimeAcceptancePassed:false};
  if(mode!=='farm'){
    out.village=villages(a,b,z);out.pending.push(...out.village.pending);
    if(mode==='village')return out;
  }
  out.farms=[];
  for(const [k,l] of a.chunks){
    const r=b.chunks.get(k);
    if(!l.fresh||!r?.fresh||l.startsThisSession===false||r.startsThisSession===false||!a.observed.get(k)?.has(farm)||!b.observed.get(k)?.has(farm))continue;
    const one=cell=>{
      if(!cell)return;
      assert.ok(cell.starts.includes(farm)&&cell.farms?.length===1,'缺少原小农场拼图或重复写入');
      return cell.farms[0];
    };
    const left=one(l),first=one(r),work=one(w?.chunks.get(k)),later=one(z?.chunks.get(k));
    const shift=b.q.settlements?.farmConflicts.find(s=>s.x===r.x&&s.z===r.z);
    if(shift){
      assert.ok(Number.isSafeInteger(shift.targetX)&&Number.isSafeInteger(shift.targetZ)
        &&Math.max(Math.abs(shift.targetX-r.x),Math.abs(shift.targetZ-r.z))<=5
        &&(shift.targetX!==r.x||shift.targetZ!==r.z),'无效农场换址');
      assert.deepEqual([first.origin[0],first.origin[2]],[16*shift.targetX,16*shift.targetZ],'换址坐标不符');
    }else{
      assert.equal(left.rotation,first.rotation);
      assert.ok([0,2].every(i=>left.origin[i]===first.origin[i]),'同址农场水平位置改变');
    }
    if(later)assert.equal(z.chunks.get(k).fresh,false,'重载重新生成');
    const c=site(left,'control',control.gameTime),i=site(first,'routed',routed.gameTime);
    if(left.farmers.length&&first.farmers.length)assert.notEqual(left.farmers[0].id,first.farmers[0].id,'两个世界共用农夫');
    const row={chunk:k,control:c,initial:i};
    if(shift)row.relocated=shift;
    if(work){
      row.activity=site(work,'routed',activity.gameTime);
      row.sinceInitial=progress(first,work,routed.gameTime,activity.gameTime);
      const person=work.farmers[0],initial=first.farmers[0];
      if(person&&initial){
        if(person.trades<=initial.trades||person.lastTrade<=routed.gameTime)out.pending.push(k+' 尚无新交易');
        if(person.refills<=initial.refills||person.lastRefill<=person.lastTrade)out.pending.push(k+' 需在成交后完成补货');
        if(!person.harvests||!person.plantings)out.pending.push(k+' 缺少原农夫在本田的收割或补种');
      }
    }else out.pending.push(k+' 缺少同一会话的交易与耕作快照');
    if(later){
      row.reload=site(later,'routed',reload.gameTime);
      progress(first,later,routed.gameTime,reload.gameTime);
      if(work)row.sinceActivity=progress(work,later,activity.gameTime,reload.gameTime);
    }else out.pending.push(k+' 缺少重载后的农场');
    for(const stage of ['control','initial','activity','reload'])if(row[stage]){
      const part=row[stage];
      if(stage==='control'&&b.q.settlements)row.controlDamage=part.changed;
      else out.changed.push(...part.changed.map(x=>k+' '+stage+' '+x));
      for(const p of part.pending){
        if(['control','initial'].includes(stage)&&['未同时确认本站认领与占用','原村民当前不是农夫'].includes(p))continue;
        if(stage==='initial'&&p==='尚未执行首次认岗')continue;
        out.pending.push(k+' '+stage+' '+p);
      }
    }
    out.farms.push(row);
  }
  if(!out.farms.length)out.pending.push('缺少双方同址的新小农场有效起点');
  return out;
}
module.exports={verify,housing,site,at,checkRest};
if(require.main===module){
  const [mode,...paths]=process.argv.slice(2);
  assert.ok(paths.length>=2&&paths.length<=(mode==='village'?3:4),
    'village-farm.cjs farm|both control.json routed.json [activity.json [reload.json]] | village control.json routed.json [reload.json]');
  const [a,b,c,d]=paths.map(p=>parse(fs.readFileSync(p,'utf8')));
  const out=mode==='village'?verify(a,b,undefined,c,mode):verify(a,b,c,d,mode);
  console.log(JSON.stringify(out,null,2));
  if(out.changed.length)process.exitCode=1;
  else if(out.pending.length)process.exitCode=2;
}
