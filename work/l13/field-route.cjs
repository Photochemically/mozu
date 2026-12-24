'use strict';
// Join pre-entry natural candidates to the build receipt and an independent, loaded-world observation.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {compare}=require('./routing-pair.cjs');
const {check,parse,careerRoot}=require('./field-check.cjs');
const {reference,houseFor,cherry}=require('./field-landmarks.cjs');
const {replay}=require('./field-survey.cjs');

const uuid=v=>assert.match(v,/^(?![0-]+$)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/);
const nat=v=>assert.ok(Number.isSafeInteger(v)&&v>=0);
const xyz=({x,y,z})=>[x,y,z];
const key=p=>xyz(p).join(',');
const offset=(p,d)=>xyz(p).map((v,i)=>v+d[i]);
const within=(p,b)=>p.length===3&&p.every((v,i)=>Number.isSafeInteger(v)&&v>=b[i]&&v<=b[i+3]);
function sites(a,summary){
  const {trace:t,sites:rows}=a.fieldInspection, bounds=a.portals[0].destination.bounds;
  assert.ok(bounds.length===6&&bounds.every(Number.isSafeInteger));
  assert.equal(rows.length,t.plots.length);
  const boxes=[],refs=reference();
  let surface;
  summary.sites=[];
  for(const [i,{origin,id}] of t.plots.entries()){
    const ref=refs.get(id),r=rows[i];
    assert.equal(r.id,id);
    const lo=xyz(origin),hi=offset(origin,ref.size.map(x=>x-1));
    assert.ok(within(lo,bounds)&&within(hi,bounds),'附属建筑越界');
    assert.ok(boxes.every(b=>lo.some((v,k)=>v>b[k+3]||hi[k]<b[k])),'附属建筑重叠');
    boxes.push([...lo,...hi]);
    surface??=origin.y+ref.buried;
    assert.equal(origin.y+ref.buried,surface,'埋深错位');
    assert.equal(r.stone,ref.stone);
    assert.deepEqual(Object.keys(r.markers).sort(),Object.keys(ref.counts).sort());
    let matched=0,unloaded=0,changed=0;
    for(const [role,n] of Object.entries(ref.counts)){
      const x=r.markers[role];
      assert.equal(x.expected,n,role);
      [x.matched,x.unloaded,x.changed].forEach(nat);
      assert.equal(x.matched+x.changed+x.unloaded,n,role);
      if(x.changed)summary.changed.push(id+'/'+role);
      if(x.unloaded)summary.pending.push(id+'/'+role+' 未加载');
      matched+=x.matched;unloaded+=x.unloaded;changed+=x.changed;
    }
    summary.sites.push({id,origin:lo,stone:r.stone,matched,unloaded,changed});
  }
  return boxes;
}
function career(a,summary,houseBox){
  const {career:c,trace:t}=a.fieldInspection,ledger=a.buildingLoot;
  const plot=t.plots[0],ref=reference().get(plot.id);
  uuid(t.resident);
  assert.ok(ref.station.some(d=>offset(plot.origin,d).join(',')===key(t.station)),'认领点不在本房工作站');
  const expected=ref.crates.map(d=>offset(plot.origin,d).join(',')).sort();
  assert.deepEqual(ledger.careerSites.map(key).sort(),expected,'签名箱位与房屋不符');
  for(const s of ledger.careerSites)assert.equal(typeof s.used,'boolean');
  const opened=ledger.careerSites.filter(x=>x.used).map(key).sort();
  assert.equal(opened.length,ledger.field.opened);
  if(!ledger.truncated)assert.deepEqual(ledger.used.filter(x=>x.table===careerRoot).map(key).sort(),opened);
  summary.career={job:ref.job,station:xyz(t.station),crates:ledger.careerSites,poi:c.poi,status:c.status};
  assert.ok(['UNLOADED','OCCUPIED','WRONG_OR_MISSING','UNCLAIMED'].includes(c.poi));
  if(c.poi==='UNLOADED')summary.pending.push('工作站区块未加载');
  else if(c.poi!=='OCCUPIED')summary.changed.push(c.poi);
  else {
    nat(c.free);nat(c.capacity);
    assert.ok(c.free<c.capacity);
  }
  if(c.status==='NOT_SEEN'){summary.pending.push('尚未找到原村民');return;}
  if(c.status==='NOT_LIVING_VILLAGER'){summary.changed.push(c.status);return;}
  assert.equal(c.status,'SEEN');
  assert.equal(c.insideHouse,within(c.position,houseBox));
  assert.equal(c.insidePocket,within(c.position,a.portals[0].destination.bounds));
  for(const k of ['bound','persistent','tagged','insidePocket'])if(c[k]!==true)summary.changed.push(k);
  if(c.profession!=='immersiveengineering:'+ref.job)summary.changed.push('profession');
  Object.assign(summary.career,{position:c.position,home:c.insideHouse,offers:c.offers,used:c.used,refills:c.refills});
  if(!c.tagged)return;
  nat(c.refills);
  if(c.trades!==undefined){
    nat(c.trades);
    summary.career.trades=c.trades;
    if(c.trades){nat(c.lastTrade);assert.ok(c.lastTrade<=a.gameTime);}
    else {assert.equal(c.lastTrade,undefined);summary.pending.push('未记录到实际成交');}
  }
  if(c.offers===-1)assert.equal(c.used,-1);
  else {nat(c.offers);nat(c.used);}
  if(c.offers<1)summary.pending.push(c.offers===-1?'交易尚未初始化':'没有可用交易');
  if(!c.refills){
    assert.equal(c.lastRefill,undefined);
    summary.pending.push('未观测到消耗后补货');
  }else{
    nat(c.lastRefill);
    assert.ok(c.lastRefill<=a.gameTime&&c.offers>0);
  }
}
function survey(build,p,summary){
  const f=build.field,b=build.buildingBounds,r=build.reservedBounds,w=f.window;
  const coords=box=>[box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ];
  assert.deepEqual(coords(r),p.destination.bounds,'口袋预留边界不一致');
  assert.ok(within(coords(b).slice(0,3),coords(r))&&within(coords(b).slice(3),coords(r)));
  const edge=b.minX-w.x;
  assert.ok(edge>=0&&edge===b.minZ-w.z&&b.maxX+edge===w.x+w.width-1&&b.maxZ+edge===w.z+w.depth-1);
  const {usable,chance,plots,draws}=replay(w,p.effectiveTier,build.seed,f.unfunded,f.ground);
  assert.equal(usable,f.usable,'有效空地不是可容纳整墓的面积');
  assert.equal(chance,f.chancePerTenThousand);
  assert.deepEqual(plots.map(x=>x.id),f.planned,'墓地抽签不一致');
  const expected=plots.filter(row=>f.placed.includes(row.id));
  if(f.house)expected.unshift({id:f.house,origin:{x:b.maxX+4,y:w.y-reference().get(f.house).buried,z:b.minZ-11}});
  assert.deepEqual(f.trace.plots,expected,'实落位置偏离原始选址');
  summary.draws=draws;
  summary.ground=f.ground;summary.usable=usable;
}
function inspect(build,a){
  const f=build.field,summary=check(build,a,{annexOnly:true}),p=a.portals[0],o=a.fieldInspection;
  summary.changed=[];
  assert.equal(p.selection.provider,'WDA');
  assert.equal(p.selection.field,f.job??'grass_v1');
  if(f.job)assert.equal(f.house,houseFor(f.job,p.seedExact));
  assert.equal(f.budgeted,true,'需使用带整栋结算的分流包');
  assert.deepEqual(f.obstructed,f.planned.filter(id=>!f.placed.includes(id)&&!f.exhausted.includes(id)));
  Object.assign(summary,{obstructed:f.obstructed,unfunded:f.unfunded,exhausted:f.exhausted});
  uuid(build.portal);uuid(build.runId);uuid(a.ledgerLoadId);nat(a.gameTime);
  assert.ok(p.participants.some(x=>x.presence==='ACTIVE'&&x.temporarilyInLivingSpace===false&&
    a.onlinePlayers.some(y=>y.id===x.player&&y.alive&&y.position.dimension===p.destination.dimension
      &&within(xyz(y.position),p.destination.bounds))),'请在口袋内导出');
  assert.equal(o.schema,1);
  assert.equal(o.runtimeAcceptancePassed,false);
  assert.equal(o.status,'OBSERVED','现场不可核验 '+o.status);
  const t=o.trace;
  assert.deepEqual(t,f.trace,'建造回执和当前账本不一致');
  assert.equal(t.run,build.runId);assert.equal(t.seed,p.seedExact);
  nat(t.pocket);assert.equal(t.pocket,p.destination.nativePocketId);
  assert.equal(t.portal,p.id);
  assert.deepEqual(t.plots.map(x=>x.id),[...(f.house?[f.house]:[]),...f.placed]);
  survey(build,p,summary);
  const boxes=sites(a,summary);
  if(f.house)career(a,summary,boxes[0]);
  else assert.ok(!('career' in o)&&!('resident' in t)&&!('station' in t)&&!(a.buildingLoot?.careerSites?.length));
  if(!f.placed.length)summary.pending.push('本次无实落墓地，另取有墓地样本');
  return summary;
}
function natural(routed,build,a){
  const q=routed.towerRouting.comparison,s=a.fieldInspection.source,p=a.portals[0];
  uuid(s.session);
  for(const k of ['pair','seedGroup','side','schema'])assert.equal(s[k],q[k],k);
  assert.equal(s.attempted,true);
  assert.equal(s.session===q.session,a.ledgerLoadId===routed.ledgerLoadId,'读档与会话不一致');
  assert.equal(s.slot.phase,'READY');
  assert.equal(s.slot.matches,true);
  assert.equal(s.slot.predictedMap,build.structure);
  assert.equal(s.slot.predictedTier,p.effectiveTier);
  assert.equal(s.slot.job,build.field.job);
  if(s.slot.door==='CHERRY')assert.deepEqual(cherry(build.seed),
    {job:s.slot.job,map:build.structure,house:build.field.house},'职业、房屋或主图与自然种子不符');
  assert.equal(s.slot.door,p.doorType);
  assert.equal(s.slot.id,build.portal);
  assert.equal(a.catalogEnabled,false);assert.equal(a.naturalEntrancesEnabled,false);
  assert.deepEqual(p.entrance,{dimension:'minecraft:overworld',x:s.slot.placedX,y:s.slot.placedY,z:s.slot.placedZ});
}
function verify(control,routed,build,a,after,layout,before){
  const pair=compare(control,routed,undefined,layout),q=routed.towerRouting.comparison;
  const cell=q.chunks.find(c=>c.slots.some(s=>s.id===build.portal));
  assert.ok(cell?.fresh&&control.towerRouting.comparison.chunks.some(c=>c.fresh&&c.x===cell.x&&c.z===cell.z),'缺少同区块新生成对照');
  const slot=cell.slots.find(s=>s.id===build.portal);
  assert.ok(slot.spaced&&slot.attempted&&slot.matches&&slot.physical==='INTACT'&&slot.phase==='NEW'
    &&['PLACED','SHIFTED'].includes(slot.decision),'必须是入门前真实落地的自然入口');
  const rows=routed.portals.filter(x=>x.id===build.portal);
  assert.equal(rows.length,1);
  assert.equal(rows[0].phase,'NEW');
  assert.equal(rows[0].seedExact,build.seed);
  assert.equal(rows[0].doorType,slot.door);
  assert.deepEqual(rows[0].entrance,a.portals[0].entrance);
  function sample(report){
    const result=inspect(build,report);
    natural(routed,build,report);
    const source=report.fieldInspection.source;
    assert.notEqual(source.session,control.towerRouting.comparison.session);
    assert.notEqual(report.ledgerLoadId,control.ledgerLoadId);
    for(const k of ['id','x','z','door','spaced','alternates','predictedTier','predictedMap','job','matches','placedX','placedY','placedZ'])
      assert.equal(source.slot[k],slot[k],k);
    return result;
  }
  const result=sample(a);
  if(before){
    const first=sample(before);
    assert.ok(first.career&&before.gameTime<a.gameTime,'需使用首次入门且职业房尚未开箱的早期快照');
    assert.equal(before.ledgerLoadId,a.ledgerLoadId);
    assert.equal(before.fieldInspection.source.session,a.fieldInspection.source.session);
    assert.deepEqual(before.portals[0].destination,a.portals[0].destination);
    assert.ok(first.opened===0&&before.buildingLoot.field.crate36===0);
    const zero={...a.buildingLoot.field,opened:0,crate36:0,total36:a.buildingLoot.field.total36-a.buildingLoot.field.crate36};
    assert.deepEqual(before.buildingLoot.field,zero,'附属建筑的固定成本改变');
    result.initial={sites:first.sites,career:first.career};
    result.changed.push(...first.changed.map(x=>'首次入门 '+x));
    for(const x of first.pending)if(!['尚有职业房木箱未开','交易尚未初始化','未观测到消耗后补货','未记录到实际成交'].includes(x))
      result.pending.push('首次入门 '+x);
    if(first.career.trades!==undefined&&!(first.career.trades===0&&result.career.trades>0
        &&a.fieldInspection.career.lastTrade>before.gameTime))
      result.pending.push('未观察到首次入门后的新交易');
    if(!(first.career.refills===0&&first.career.used<=0&&result.career.refills>0
        &&a.fieldInspection.career.lastRefill>before.gameTime
        &&(result.career.trades===undefined||a.fieldInspection.career.lastRefill>a.fieldInspection.career.lastTrade)))
      result.pending.push('未观察到首次入门后的新补货');
  }
  if(layout&&build.field.house){
    const w=layout.windows.find(w=>w.centerX===q.centerX&&w.centerZ===q.centerZ);
    if(w.careers){
      const h=w.careers.find(x=>x.id===build.portal);
      assert.equal(h.house,result.house);
      assert.equal(h.roll,result.draws[0].roll);
    }
  }
  result.entry={position:xyz(rows[0].entrance),decision:slot.decision,layout:pair.comparedOfflineLayout};
  result.otherPairGaps=pair.missing;
  if(!after){result.pending.push('待重载复核');return result;}
  assert.notEqual(a.ledgerLoadId,after.ledgerLoadId);
  assert.notEqual(a.fieldInspection.source.session,after.fieldInspection.source.session);
  assert.ok(after.gameTime>=a.gameTime);
  const again=sample(after);
  assert.deepEqual(a.portals[0].destination,after.portals[0].destination);
  assert.deepEqual(a.buildingLoot?.field,after.buildingLoot?.field,'重载前后附属扣账改变');
  const crates=x=>(x.buildingLoot?.careerSites??[]).filter(s=>s.used).map(key).sort();
  assert.deepEqual(crates(a),crates(after));
  if(!a.buildingLoot?.truncated&&!after.buildingLoot?.truncated){
    const cost=x=>(x.buildingLoot?.used??[]).filter(s=>s.table===careerRoot)
      .map(s=>[key(s),s.goods36,s.gemPoints]).sort();
    assert.deepEqual(cost(a),cost(after),'重载前后两箱扣款发生转移');
  }
  const c=a.fieldInspection.career,d=after.fieldInspection.career;
  if(c?.trades!==undefined&&d?.status==='SEEN'){
    assert.ok(d.trades>=c.trades,'成交记录回退');
    if(d.trades===c.trades)assert.equal(d.lastTrade,c.lastTrade);
    else assert.ok(d.lastTrade>=a.gameTime);
  }
  if(c?.refills&&d?.status==='SEEN'){
    assert.ok(d.refills>=c.refills&&d.lastRefill>=c.lastRefill,'补货记录回退');
    if(c.refills===d.refills)assert.equal(c.lastRefill,d.lastRefill);
  }
  result.pending.push(...again.pending.map(x=>'重载后 '+x));
  result.changed.push(...again.changed.map(x=>'重载后 '+x));
  result.reload={sites:again.sites,career:again.career};
  return result;
}
module.exports={inspect,verify};
if(require.main===module){
  const args=process.argv.slice(2);
  let layout,before;
  if(args[0]==='--layout'){args.shift();layout=JSON.parse(fs.readFileSync(args.shift(),'utf8'));assert.equal(layout.schema,1);}
  if(args[0]==='--before'){args.shift();before=parse(fs.readFileSync(args.shift(),'utf8'));}
  const pocket=args[0]==='--pocket';
  if(pocket)args.shift();
  assert.ok(pocket?!layout&&!before&&args.length===2:[4,5].includes(args.length),
    'field-route.cjs [--layout layout.json] [--before initial.json] control.json routed.json build.json pocket.json [reload.json] | --pocket build.json pocket.json');
  const [a,b,c,d,e]=args.map(file=>parse(fs.readFileSync(file,'utf8')));
  const out=pocket?inspect(a,b):verify(a,b,c,d,e,layout,before);
  out.scope=pocket?'pocket_only':'natural_entry';
  console.log(JSON.stringify(out,null,2));
  if(out.changed.length)process.exitCode=1;
  else if(out.pending.length)process.exitCode=2;
}
