'use strict';
// Exact rolled stacks without quality and a qualitative stress contrast. No player inventory or world input.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {file}=require('./derive.cjs');
const {targets,tables}=require(file);
const {random,sampler}=require('../large/draw.cjs');
const {inputs}=require('../stages.cjs');
const {encode}=require('../analyze.cjs');
const {gem}=require('../settlement/replay.cjs');
const {equipmentHint}=require('../../loot-injection-review/audit-loot-injection.cjs');
const cfg=require('../../loot-injection-review/loot-injection-review.json').bytecode.defaultLists;
const overrides=Object.fromEntries(cfg['Equipment Type Overrides'].map(s=>s.split('|')));
const {selectRarity}=require('../quality/model.cjs');
const rate=require('../../loot-gear-review/results.json').apotheosis.conversionPerEligibleStack;
const layouts=[...require('../../loot-valuation/building/layouts.json'),
  ...require('../../loot-valuation/building/observed.json').layouts].filter(x=>targets[x.structure]);
const trials=32;

function cases() {
  const result=[];
  for(const [target,{roots}] of Object.entries(targets)) {
    const known=layouts.filter(l=>l.structure===target);
    const seen=new Set(known.flatMap(l=>Object.keys(l.tables)));
    for(const {tables:counts} of known) {
      for(const [key,n] of Object.entries(counts))assert(roots.includes(key)&&Number.isInteger(n)&&n>0,key);
      result.push({target,counts,kind:'layout'});
    }
    // Missing roots get a separate synthetic sample, never appended to a known layout.
    if(roots.some(root=>!seen.has(root)))result.push({target,kind:'probe',
      counts:Object.fromEntries(roots.map(root=>[root,1]))});
  }
  return result;
}
function hints(e) {
  const functions=e.functions??[];
  const enchant=functions.filter(f=>f.function.includes('enchant'));
  const request=enchant.length || e.flags?.some(k=>k.includes('enchant'));
  const isBook=e.name==='minecraft:book';
  const resets=isBook && functions.findIndex(f=>f.function==='minecraft:set_count')>=0
    && functions.findIndex(f=>f.function==='minecraft:set_count')<functions.findIndex(f=>f.function==='minecraft:enchant_with_levels');
  return {equipment:equipmentHint(e.name,overrides),request:!!request,treasure:enchant.some(f=>f.treasure===true),isBook,resets};
}
// Conditional requests are deliberately forced, with level III as a proxy, not a reconstructed native roll.
function offer({id,count,meta:m},stress,rng) {
  const enabled=stress && m.request;
  const affix=stress && m.equipment && rng()<rate?'apotheosis:'+selectRarity(rng()):null;
  return {id:enabled && m.isBook?'minecraft:enchanted_book':id,count:m.resets?1:count,
    level:enabled?3:0,treasure:enabled && m.treasure,rarity:affix};
}
function execute(gson,lines) {
  const bridge=path.resolve(__dirname,'../../bridge');
  const cp=[path.join(bridge,'build/classes/java/main'),path.join(bridge,'src/main/resources'),gson].join(path.delimiter);
  const output=spawnSync('java',['-Xmx384m','--class-path',cp,path.join(__dirname,'../settlement/Replay.java')],
    {input:lines.join('\n'),encoding:'utf8',maxBuffer:2**24});
  assert.equal(output.status,0,output.stderr||String(output.error));
  return JSON.parse(output.stdout);
}
function summarize(rows) {
  const totals={runs:0,nonempty:0,emptied:0,priority:0,emptyPriority:0,restrictedOffered:0,restrictedKept:0,
    nuggetBoxes:0,nuggets:0,residualEmpty:0,residualPriority:0};
  const issues={};
  for(const [name,r] of Object.entries(rows)) {
    const [,target,tier,order]=name.match(/^([a-z_]+)-([1-5])-priority(First|Last)$/);
    assert(targets['dungeons_arise:'+target]);
    const opposite=rows[target+'-'+tier+'-priority'+(order==='First'?'Last':'First')];
    for(const k of ['nonempty','priority','samples','capacity','restrictedOffered'])assert.equal(r[k],opposite[k]);
    assert(r.units>=0 && r.units<=r.capacity && r.capacity>0);
    if(+tier<=2)assert.equal(r.restrictedKept,0);
    for(const k in totals)totals[k]+=k==='runs'?r.samples:r[k];
    assert.equal(r.emptied,r.nuggetBoxes+r.residualEmpty);
    if(r.emptied)issues[name]=[r.emptied,r.nonempty,r.emptyPriority,r.priority,r.residualEmpty,r.residualPriority];
  }
  return {totals,issues};
}
function run(gson) {
  assert(gson && fs.existsSync(gson),'Pass the path to the local Gson jar');
  const maps=inputs(),list=cases(),results={};
  for(const kind of ['layout','probe'])for(const stress of [false,true]) {
    const lines=[];
    for(const map of maps) {
      const draw=sampler(map,hints);
      for(const {target,counts} of list.filter(x=>x.kind===kind)) {
        const ids=Object.keys(counts).sort(),key=JSON.stringify(ids.map(k=>[k,counts[k]]));
        for(let i=0;i<trials;i++) {
          const label=key+'@'+i,rng=random(label,'base'),state=random(label,'quality'),jewel=random(label,'apoGem');
          const sites=ids.flatMap(root=>Array.from({length:counts[root]},()=>({
            root,gem:stress?gem(jewel):0,items:draw(root)(rng).map(row=>offer(row,stress,state))})));
          sites.sort((a,b)=>Number(tables[b.root].priority)-Number(tables[a.root].priority));
          lines.push(JSON.stringify({target,seed:Math.floor(random(label,'gates')()*2**32),sites}));
        }
      }
    }
    const data=Object.entries(execute(gson,lines));
    const summary=summarize(Object.fromEntries(data.filter(([k])=>!k.startsWith('control/'))));
    const baseline=summarize(Object.fromEntries(data.filter(([k])=>k.startsWith('control/')).map(([k,v])=>[k.slice(8),v])));
    for(const k of ['runs','nonempty','priority','restrictedOffered'])assert.equal(summary.totals[k],baseline.totals[k]);
    summary.control=baseline.totals;
    assert.equal(summary.totals.runs,lines.length*10);
    assert(summary.totals.restrictedOffered>0 && summary.totals.restrictedKept>0);
    results[kind+(stress?'Stress':'Raw')]=summary;
  }
  return {trials,scenarios:maps.length,layouts:layouts.length,probes:list.length-layouts.length,results};
}
if(require.main===module) {
  const [gson,flag,...extra]=process.argv.slice(2);
  assert(!extra.length && (!flag || flag==='--write'));
  const data=run(gson),out=path.join(__dirname,'results.json');
  if(flag)fs.writeFileSync(out,encode(data));else assert.deepEqual(data,JSON.parse(fs.readFileSync(out)));
  for(const [key,r] of Object.entries(data.results))console.log(key,r.totals);
}
module.exports={cases,hints,offer,run};
