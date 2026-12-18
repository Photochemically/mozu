'use strict';
const assert=require('node:assert/strict');
const {analyzeTable}=require('../loot-valuation/loot-table.cjs');
const {inspect,readDefaultChestLoot,choices}=require('../external-loot-review/hooks.cjs');
const {shipScenario}=require('../external-loot-review/sources.cjs');
const {inputs}=require('../loot-budget/stages.cjs');
const expected=require('../external-loot-review/results.json');
const prior=require('../loot-budget/results.json').stageEvidence;
const end='minecraft:chests/end_city_treasure',dust='enigmaticlegacy:astral_dust';
const watch=[dust,'enigmaticlegacy:astral_block','kubejs:expedition_astral_fiber','kubejs:expedition_steelwoven_fiber'];
const round=x=>Number(x.toFixed(9));
function evidence(tables,id) {
  const result=analyzeTable(tables,id,{traceOrigins:true});
  assert(result.complete,id+' '+result.warnings.join(', '));
  return Object.fromEntries(watch.filter(k=>result.items.has(k)).map(k=>{
    const x=result.items.get(k);
    return [k,{expected:x.expected,atLeastOnce:x.atLeastOnce,paths:[...x.sources.keys()].sort()}];
  }));
}
function scan(tables,keys) {
  const hits={};
  for(const id of new Set(keys)) {
    const row=evidence(tables,id);
    if(Object.keys(row).length)hits[id]=row;
  }
  return hits;
}
function cityRows(built) {
  const original=readDefaultChestLoot();
  const active=built.modules.find(m=>m.id==='city_supplies');
  if(!active) {
    // Lost Cities still selects original vanilla roots when the bonus module is disabled.
    return {enabled:false,wrappers:0,rows:original.values.map(({value,...row})=>({...row,target:value,wrapper:value}))};
  }
  const resources=Object.fromEntries(Object.keys(active.resources).map(k=>[k,JSON.parse(built.files.get(k).content)]));
  return {...inspect(original,resources),enabled:true};
}

function cityProfile(hook,tables,floor,part) {
  const {rows,total}=choices(hook,floor,part);
  const matches=rows.filter(r=>r.target===end);
  assert.equal(matches.length,1,'End City selection must have a single row');
  const [row]=matches;
  const options=scan(tables,rows.map(r=>r.wrapper));
  assert.deepEqual(Object.keys(options),[row.wrapper],'Unexpected city source');
  assert.deepEqual(Object.keys(options[row.wrapper]),[dust]);
  const chosen=options[row.wrapper][dust],base=evidence(tables,end)[dust];
  assert.deepEqual(chosen.paths,[row.wrapper===end?end+' > enigmaticlegacy':row.wrapper+' > '+end+' > enigmaticlegacy']);
  assert.equal(chosen.expected,base.expected);
  assert.equal(chosen.atLeastOnce,base.atLeastOnce);
  const selection=row.factor/total;
  return {floor,part,total,selection:round(selection),expected:round(selection*chosen.expected),
    atLeastOnce:round(selection*chosen.atLeastOnce)};
}

function supply(built) {
  const raw=inputs(),hook=cityRows(built);
  const variants=raw.map(tables=>{
    // Check the two ship literature outcomes independently. Neither is a second loot roll.
    const base=shipScenario(tables,false),withBook=shipScenario(tables,true);
    const roots=[...tables.keys()].filter(id=>id.startsWith('dungeons_arise:chests/'));
    assert.equal(roots.length,130);
    const dirs=prior.groups.flatMap(g=>g.roots);
    const checked=[...new Set([...roots,...dirs,...prior.repairs.map(r=>r.to)])].sort();
    const chestHits=scan(base,checked);
    assert.deepEqual(scan(withBook,checked),chestHits);
    const profiles=expected.cityProfiles.weighted.map(row=>{
      const out=cityProfile(hook,base,row.floor,row.part);
      assert.deepEqual(cityProfile(hook,withBook,row.floor,row.part),out);
      assert.equal(out.total,row.totalWeight);
      for(const v of row.scenarios)assert(Math.abs(v.watch[dust]-out.atLeastOnce)<1e-6);
      return {scenario:row.scenario,...out};
    });
    const direct=evidence(tables,end)[dust];
    assert.deepEqual(direct.paths,[end+' > enigmaticlegacy']);
    return {endCity:{table:end,expected:round(direct.expected),atLeastOnce:round(direct.atLeastOnce)},
      city:{wrapped:hook.enabled,rows:hook.rows.length,wrappers:hook.wrappers,profiles},
      wda:{roots:roots.length,checkedWithTemplateAndRepairTargets:checked.length,chestHits}};
  });
  assert.deepEqual(variants[0],variants[1],'Review optional tag effects on progression');
  return variants[0];
}
module.exports={evidence,scan,cityRows,cityProfile,supply};
