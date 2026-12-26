'use strict';
// Scoped evidence for the original WDA villagers. The IE annex and unobserved visitors never count.
const fs=require('node:fs');
const assert=require('node:assert/strict');
const {check,parse}=require('./field-check.cjs');
const {kind,jobs,themes}=require('./resident-sources.cjs');
const {houseFor}=require('./field-landmarks.cjs');
const uuid=x=>assert.match(x,/^(?![0-]+$)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/);
const nat=n=>assert.ok(Number.isSafeInteger(n)&&n>=0);
const xyz=p=>[p.x,p.y,p.z];
function pos(p,b){
  assert.ok(xyz(p).every((n,i)=>Number.isSafeInteger(n)&&n>=b[i]&&n<=b[i+3]),'坐标在口袋外');
  return xyz(p).join(',');
}
function checkSite(site,row,b,out){
  const key=pos(site.at,b),role=kind(site.block);
  assert.ok(role);assert.equal(row.kind,role);assert.deepEqual(row.at,site.at);
  if(row.status==='UNLOADED')out.pending.push(key+' 岗位或设施区块未加载');
  else if(['CHANGED','NO_BLOCK_ENTITY','POI_MISMATCH','INVALID_TICKETS'].includes(row.status))
    out.changed.push(key+' '+row.status);
  else{
    assert.ok(row.block===site.block||[site.block,row.block].every(s=>kind(s)==='JOB'&&s.endsWith('cauldron')));
    if(role==='UTILITY')assert.equal(row.status,'PRESENT');
    else{
      const expected=role==='JOB'?jobs[row.block.slice(10)]:role==='BED'?'home':'meeting';
      assert.equal(row.poi,'minecraft:'+expected);
      [row.free,row.capacity].forEach(nat);
      assert.ok(row.capacity>=1&&row.free<=row.capacity);
      assert.equal(row.status,row.free<row.capacity?'OCCUPIED':'FREE');
    }
  }
  out.totals[role]++;
  return key;
}
function verifyPerson(siteMap,point,c,trace,b,a,out){
  const at=p=>pos(p,b);
  uuid(point.id);at(point.spawn);
  assert.equal(typeof point.stalePotential,'boolean');
  if(point.stalePotential){assert.equal(out.name,'greenwood_pub');out.cleared++;}
  assert.equal(c.id,point.id);
  if(c.status==='NOT_SEEN'){out.pending.push(c.id+' 原居民暂未见');return;}
  if(['FOREIGN_RESIDENT','NOT_LIVING_VILLAGER','OUTSIDE'].includes(c.status)){
    out.changed.push(c.id+' '+c.status);return;
  }
  assert.equal(c.status,'SEEN');at(c.position);
  for(const flag of [c.baby,c.noAi])assert.equal(typeof flag,'boolean');
  if(c.baby||c.noAi)out.changed.push(c.id+' 原居民状态改变');
  for(const name of ['job','home','potential']){
    if(['NONE','OUTSIDE','FOREIGN'].includes(c[name])){
      assert.ok(!c[name+'At']);
      if(c[name]!=='NONE')out.changed.push(c.id+' '+name+' '+c[name]);
    }else{
      const k=at(c[name+'At']);
      const source=siteMap.has(k)?'BODY':trace.station&&k===at(trace.station)?'ANNEX':'OTHER';
      assert.equal(c[name],source);
      if(name==='job'&&source==='ANNEX')out.changed.push(c.id+' 原村民占用了附属职业房岗位');
    }
  }
  assert.match(c.profession,/^[a-z0-9_.-]+:[a-z0-9_./-]+$/);
  if(c.offers===-1){assert.equal(c.used,-1);assert.equal(c.available,-1);}
  else{[c.offers,c.used,c.available].forEach(nat);assert.ok(c.available<=c.offers);}
  for(const k of ['trades','refills']){
    nat(c[k]);nat(c[k+'Time']);assert.ok(c[k+'Time']<=a.gameTime);
    if(!c[k])assert.ok(!c[k+'Time']&&!c[k+'At']);
    if(c[k+'At']){at(c[k+'At']);assert.ok(c[k+'Profession']);}
    else assert.equal(c[k+'Profession'],undefined);
  }
  if(c.jobAt)assert.ok(['OCCUPIED','FREE','MISMATCH','UNLOADED'].includes(c.occupation));
  const station=c.job==='BODY'?siteMap.get(at(c.jobAt)):null;
  const bound=!!(station&&station.kind==='JOB'&&station.status==='OCCUPIED'
    &&station.poi===c.profession&&c.occupation==='OCCUPIED'&&!c.noAi&&!c.baby);
  if(c.job==='BODY'&&!bound)out.pending.push(c.id+' 尚未确认本站与职业匹配');
  if(bound)out.claims++;
  out.seen++;
  out.roster.push({id:c.id,position:c.position,profession:c.profession,job:c.job,station:c.jobAt,bound,
    offers:c.offers,available:c.available,used:c.used,trades:c.trades,refills:c.refills});
}
function inspect(build,a){
  const summary=check(build,a,{annexOnly:true});
  const p=a.portals[0],o=a.fieldInspection,t=build.residents,f=build.field.trace,b=p.destination.bounds;
  assert.ok(themes.includes(summary.name));uuid(p.id);uuid(a.ledgerLoadId);uuid(build.runId);nat(a.gameTime);
  assert.deepEqual(b,['minX','minY','minZ','maxX','maxY','maxZ'].map(k=>build.reservedBounds[k]));
  assert.ok(b.every(Number.isSafeInteger));
  assert.ok(p.participants.some(r=>r.presence==='ACTIVE'&&r.temporarilyInLivingSpace===false&&a.onlinePlayers.some(v=>
    v.id===r.player&&v.alive&&v.position.dimension===p.destination.dimension&&xyz(v.position).every((n,i)=>Number.isFinite(n)&&n>=b[i]&&n<b[i+3]+1))),
    '请在目标口袋内导出');
  assert.equal(o.schema,1);assert.equal(o.runtimeAcceptancePassed,false);assert.equal(o.status,'OBSERVED');
  assert.equal(p.selection.provider,'WDA');assert.equal(p.selection.field,build.field.job??'grass_v1');
  assert.ok(t&&o.residents?.status==='OBSERVED','缺少本批首建居民记录，勿重建旧门');
  assert.deepEqual(o.trace,f);assert.deepEqual(o.residents.trace,t);
  for(const tr of [t,f]){
    assert.equal(tr.run,build.runId);assert.equal(tr.portal,p.id);assert.equal(tr.seed,p.seedExact);
    nat(tr.pocket);assert.equal(tr.pocket,p.destination.nativePocketId);
  }
  assert.equal(t.tier,p.effectiveTier);assert.equal(t.target,p.structure);
  if(p.doorType==='CHERRY'){
    uuid(f.resident);pos(f.station,b);
    assert.equal(build.field.house,houseFor(build.field.job,p.seedExact));
    assert.equal(f.plots[0].id,build.field.house);
  }else assert.ok(!f.resident&&!f.station);
  const out={name:summary.name,tier:t.tier,load:a.ledgerLoadId,tick:a.gameTime,dayTime:o.residents.dayTime,fixedSky:o.residents.fixedSky,
    roster:[],totals:{BED:0,JOB:0,BELL:0,UTILITY:0},seen:0,cleared:0,claims:0,filtered:t.filtered,
    original:t.people.length,annex:f.resident??null,pending:[],changed:[]};
  assert.equal(typeof out.fixedSky,'boolean');nat(out.dayTime);nat(t.filtered);
  assert.ok(t.filtered<=256&&t.people.length<=256&&t.sites.length<=1024);
  assert.equal(t.people.length,o.residents.people.length);assert.equal(t.sites.length,o.residents.sites.length);
  const map=new Map(),ids=new Set();
  for(const [i,s] of t.sites.entries()){
    const r=o.residents.sites[i],key=checkSite(s,r,b,out);
    assert.ok(!map.has(key)&&(!f.station||key!==pos(f.station,b)),'岗位重复或混入附属岗位');map.set(key,r);
  }
  for(const [i,person] of t.people.entries()){
    assert.ok(!ids.has(person.id)&&person.id!==f.resident,'原居民重复或与附属村民混用');
    ids.add(person.id);verifyPerson(map,person,o.residents.people[i],f,b,a,out);
  }
  const claims=new Set();
  for(const c of out.roster.filter(v=>v.bound)){
    const k=pos(c.station,b);assert.ok(!claims.has(k),'两人占同一岗位');claims.add(k);
  }
  if(out.name==='merchant_campsite')assert.equal(out.totals.JOB,0,'原营地出现未经复核的工作站');
  if(out.tier===1){
    assert.equal(t.filtered,0);
    if(!out.original)out.pending.push('本次未抽中原村民');
    if(out.name!=='merchant_campsite'&&!out.totals.JOB)out.pending.push('缺少原建筑工作站');
  }else{
    assert.equal(out.original,0,'敌对等级保留了模板村民');
    if(!t.filtered)out.pending.push('未抽中可验证过滤的模板村民');
    // The absence of villagers says nothing about the replacement squad.
    const b=build.encounterBudget;
    if(b?.siteSource==='grass_v1'){
      for(const k of ['fieldProbes','positions','retainedHostiles','plannedMembers','placedMembers',
          'unplacedMembers','budget','usedPoints','deducted'])nat(b[k]);
      assert.ok(b.fieldProbes<=4096&&b.positions<=b.fieldProbes&&b.plannedMembers<=b.positions
        &&b.placedMembers+b.unplacedMembers===b.plannedMembers&&b.deducted<=b.usedPoints
        &&b.usedPoints<=b.budget&&b.usedPoints-b.deducted>=b.placedMembers,'驻军统计矛盾');
      out.garrison={probed:b.fieldProbes,available:b.positions,retained:b.retainedHostiles,
        placed:b.placedMembers,used:b.usedPoints,budget:b.budget};
      if(b.fieldClear!==undefined||b.fieldPassages!==undefined||b.pubReserve!==undefined||b.pubYardSites!==undefined){
        const full=check(build,a);
        assert.ok(full.fieldCells,'缺少巡查格明细');
        Object.assign(out.garrison,{cells:full.fieldCells,target:full.target,shortfall:full.missingPositions,allocation:full.allocation});
        if(full.missingPositions>0&&b.positions)out.pending.push('可用站位少于驻军目标');
        if(full.allocation.notPlanned>0)out.pending.push('安全站位未用足，核对编队和剩余点数');
      }
      if(b.deducted<b.budget&&!b.placedMembers)
        out.pending.push(!b.positions?'驻军未找到安全站位':'已有站位但无新增驻军');
      if(b.unplacedMembers)out.pending.push('计划驻军未全部落位');
    }else if(t.tier===2)out.pending.push('缺少二级驻军落位记录');
  }
  if(!t.sites.length)out.pending.push('缺少原建筑设施');
  out.workstations=o.residents.sites.filter(s=>s.kind==='JOB'||s.kind==='UTILITY');
  return out;
}
function events(s){return new Map(s.fieldInspection.residents.people.filter(c=>c.status==='SEEN').map(c=>[c.id,c]));}
function compare(a,b){
  assert.ok(b.gameTime>=a.gameTime,'游戏时间回退');
  const next=events(b);
  for(const [id,v] of events(a)){
    const w=next.get(id);if(!w)continue;
    for(const key of ['trades','refills']){
      assert.ok(w[key]>=v[key]&&w[key+'Time']>=v[key+'Time'],'活动记录回退');
      if(w[key]===v[key])for(const suffix of ['Time','At','Profession'])assert.deepEqual(w[key+suffix],v[key+suffix]);
      else assert.ok(w[key+'Time']>=a.gameTime,'活动出现在前次快照之前');
    }
  }
}
function verify(build,before,work,after){
  const initial=inspect(build,before);
  const trade=initial.tier===1&&initial.name!=='merchant_campsite';
  const out={initial,goal:initial.tier>1?'FILTER':trade?'TRADE':'RESIDENCE',confirmed:[],pending:[],changed:[],runtimeAcceptancePassed:false};
  const done=trade?work:before;
  if(!trade)assert.ok(!work,'非交易样本只需初次和重载快照');
  if(work){
    out.work=inspect(build,work);assert.equal(initial.load,out.work.load);
    assert.ok(work.gameTime>before.gameTime);compare(before,work);
    const prev=events(before);
    for(const [id,c] of events(work)){
      const old=prev.get(id);
      if(!old||!out.work.roster.find(p=>p.id===id)?.bound)continue;
      if(c.trades>old.trades&&c.refills>old.refills&&c.tradesTime>before.gameTime&&c.refillsTime>c.tradesTime
          &&c.tradesProfession===c.profession&&c.refillsProfession===c.profession&&c.available>0&&c.used===0
          &&[c.tradesAt,c.refillsAt].every(x=>x&&xyz(x).join(',')===xyz(c.jobAt).join(',')))out.confirmed.push(id);
    }
  }
  if(trade&&!out.confirmed.length)out.pending.push('需要同一原居民在本体工作站成交后补货');
  if(after){
    out.reload=inspect(build,after);
    assert.notEqual(initial.load,out.reload.load,'需实际退出存档并重进');
    compare(before,after);if(done&&done!==before)compare(done,after);
    const next=events(after);
    for(const id of out.confirmed){
      const v=next.get(id),w=events(work).get(id);
      if(!v||!out.reload.roster.find(x=>x.id===id)?.bound||v.profession!==w.profession||
          xyz(v.jobAt).join(',')!==xyz(w.jobAt).join(','))out.pending.push(id+' 重载后未确认原岗位');
    }
  }else out.pending.push('缺少重载样本');
  for(const stage of ['initial','work','reload'])if(out[stage])for(const key of ['pending','changed'])
    out[key].push(...out[stage][key].map(s=>stage+' '+s));
  return out;
}
// Compare only the original structure. The optional outer plots and absolute DD origin vary by gate.
function layout(build){
  const {minX:x,minY:y,minZ:z,maxX:X,maxY:Y,maxZ:Z}=build.buildingBounds;
  const size=[X-x+1,Y-y+1,Z-z+1];
  assert.ok([x,y,z,X,Y,Z].every(Number.isSafeInteger));
  assert.ok([build.plannedPieceCount,...size].every(n=>Number.isSafeInteger(n)&&n>0));
  const bounds=[x,y,z,X,Y,Z];
  const landmarks=build.residents.sites.map(({at,block})=>{
    pos(at,bounds);
    return [block,at.x-x,at.y-y,at.z-z].join(',');
  }).sort();
  return {pieces:build.plannedPieceCount,size,landmarks};
}
function pair(one,a,two,b){
  const left=inspect(one,a),right=inspect(two,b);
  assert.equal(left.tier,1);assert.equal(right.tier,2);
  assert.equal(left.name,right.name);assert.equal(left.load,right.load,'取同一次加载的两扇门');
  assert.equal(one.seed,two.seed,'需要相同生成种子');
  for(const key of ['portal','runId'])assert.notEqual(one[key],two[key]);
  assert.notEqual(one.residents.pocket,two.residents.pocket);
  const comparable=JSON.stringify(layout(one))===JSON.stringify(layout(two));
  const result={name:left.name,original:left.original,filtered:right.filtered,comparable,garrison:right.garrison,
    pending:[],changed:[],runtimeAcceptancePassed:false};
  for(const k of ['pending','changed'])for(const side of [left,right])
    result[k].push(...side[k].map(s=>side.tier+' 级 '+s));
  if(!comparable)result.pending.push('两侧拼图数量、楼体尺寸或设施布局不一致，不推断人数差异');
  else if(left.original!==right.filtered)result.pending.push('两侧人数不同，复查实际拼图和生成记录');
  return result;
}
module.exports={inspect,verify,pair,layout};
if(require.main===module){
  const args=process.argv.slice(2);
  const paired=args[0]==='--pair';
  if(paired)args.shift();
  assert.ok(args.length>=(paired?4:2)&&args.length<=4,'resident-check.cjs build.json initial.json [work.json] [reload.json] | --pair build1 initial1 build2 initial2');
  const [b,a,w,r]=args.map(file=>parse(fs.readFileSync(file,'utf8')));
  const trade=b.residents?.tier===1&&b.structure!=='dungeons_arise:merchant_campsite';
  assert.ok(paired||trade||!r,'营地或过滤组只需初次和重载快照');
  const result=paired?pair(b,a,w,r):verify(b,a,trade?w:undefined,trade?r:w);
  console.log(JSON.stringify(result,null,2));
  if(result.changed.length)process.exitCode=1;
  else if(result.pending.length)process.exitCode=2;
}
