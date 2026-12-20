'use strict';
// Read only the explicitly chosen report folder. Do not print player data, absolute paths, seeds or UUIDs.
const fs=require('node:fs'),path=require('node:path');
const {verify,compare}=require('./verify.cjs');
const filename=/^state-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\.json$/i;
const limits={files:512,bytes:16*1024*1024};
function batch(directory,since) {
  const start=Date.parse(since);
  if(!Number.isFinite(start)||!/^\d{4}-\d\d-\d\dT.*(?:Z|[+-]\d\d:\d\d)$/.test(since))
    throw Error('需要含时区的起始时间');
  const issues=[],sessions=new Map();
  let skipped=0,seen=0,bytes=0;
  const files=fs.readdirSync(directory,{withFileTypes:true})
    .filter(e=>e.isFile()&&filename.test(e.name))
    .map(e=>({file:path.join(directory,e.name),stat:fs.statSync(path.join(directory,e.name))}))
    .filter(x=>x.stat.mtimeMs>=start).sort((a,b)=>a.stat.mtimeMs-b.stat.mtimeMs);
  if(files.length>limits.files)throw Error('时间范围内文件太多，请缩小范围');
  for(const {file,stat} of files) {
    seen++;
    if(stat.size>limits.bytes){issues.push({fileIndex:seen,problem:'oversize'});continue;}
    bytes+=stat.size;
    if(bytes>64*1024*1024)throw Error('批量报告超过 64 MiB');
    let data;
    try {data=JSON.parse(fs.readFileSync(file,'utf8').replace(/^\uFEFF/,''));}
    catch {issues.push({fileIndex:seen,problem:'invalid_json'});continue;}
    const time=Date.parse(data?.capturedAtUtc);
    if(!Number.isFinite(time)){issues.push({fileIndex:seen,problem:'invalid_time'});continue;}
    if(time<start||data.scope==='all_instances'){skipped++;continue;}
    if(!data.buildingLoot?.structureMaterials?.harvest) {
      if(data.buildingLoot?.structureMaterials?.receiptSchema===4)
        issues.push({fileIndex:seen,problem:'missing_harvest'});
      else skipped++;
      continue;
    }
    const {scope,portalCount,portals,buildingLoot}=data;
    const snapshot={scope,portalCount,buildingLoot,portals:Array.isArray(portals)?
      portals.map(p=>({id:p?.id,seed:p?.seed,phase:p?.phase,effectiveTier:p?.effectiveTier,structure:p?.structure})):[]};
    try {
      const result=verify(snapshot);
      if(!sessions.has(scope))sessions.set(scope,[]);
      sessions.get(scope).push({time,snapshot,result,index:seen});
    } catch {issues.push({fileIndex:seen,problem:'invalid_snapshot'});}
  }
  const runs=[],pairs=[],surveys=[];
  const ordered=[...sessions.values()].map(r=>r.sort((a,b)=>a.time-b.time)).sort((a,b)=>a[0].time-b[0].time);
  for(const run of ordered) {
    const first=run[0],last=run.at(-1),n=runs.length+1;
    const input=first.snapshot,group=first.result;
    const summary={run:n,target:group.target,tier:group.tier,mode:group.mode,reports:run.length,
      beforeOpen:first.result.usedSites===0,usedSites:last.result.usedSites,
      firstFillObserved:first.result.usedSites===0&&last.result.usedSites>0,
      repeatAfterFill:false,states:run.map(r=>r.result.state),positions:group.positions,
      watched:group.watched,replaced:group.replaced,kept:group.kept,harvest36:group.harvest36,
      remaining36:last.result.remaining36,unresolved:[]};
    for(let i=1;i<run.length;i++) {
      try {
        const check=compare(run[i-1].snapshot,run[i].snapshot);
        if(check.sameAccount&&check.after.usedSites>0&&check.after.pendingSites===0)summary.repeatAfterFill=true;
      } catch {issues.push({fileIndex:run[i].index,problem:'instance_changed'});}
    }
    if(run.every(r=>r.result.matches===0))summary.unresolved.push('no_live_match');
    if(group.positions===group.watched)summary.unresolved.push('no_priced_source');
    if(last.result.pendingSites>0)summary.unresolved.push('pending_delivery');
    if(run.some(r=>r.result.changed))summary.unresolved.push('inspect_changes');
    if(run.some(r=>r.result.unloaded))summary.unresolved.push('unloaded_samples');
    if(group.mode==='settle'&&!summary.firstFillObserved)summary.unresolved.push('no_first_fill_pair');
    if(group.mode==='settle'&&!summary.repeatAfterFill)summary.unresolved.push('no_stable_repeat');
    runs.push(summary);
    if(group.mode==='survey'){surveys.push({n,input,time:first.time});continue;}
    // Match only earlier survey doors with the same safe integer seed, target and effective tier.
    const p=input.portals[0];
    const candidates=surveys.filter(s=>s.time<first.time&&Number.isSafeInteger(p.seed)
      &&s.input.portals[0].seed===p.seed&&s.input.buildingLoot.target===group.target
      &&s.input.buildingLoot.tier===group.tier);
    if(!candidates.length){summary.unresolved.push('missing_survey');continue;}
    const choices=candidates.map(s=>({survey:s.n,settle:n,comparison:compare(s.input,input).comparison}));
    const match=choices.filter(c=>c.comparison==='same_counts').at(-1)??choices.at(-1);
    pairs.push(match);
    if(match.comparison!=='same_counts')summary.unresolved.push('different_counts');
  }
  return {seen,skipped,issues,runs,pairs};
}
if(require.main===module) {
  try {
    const [directory,since]=process.argv.slice(2);
    const result=batch(directory,since);
    console.log(JSON.stringify(result,null,2));
    if(result.issues.length||!result.runs.length)process.exitCode=1;
  } catch {
    console.error('请指定 expedition_reports 目录和含时区的起始时间，至多读 512 份快照、总计 64 MiB。');
    process.exitCode=1;
  }
}
module.exports={batch};
