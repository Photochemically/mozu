'use strict';
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs');
const {types,predict}=require('./verify.cjs');
const review=require('../../loot-building-block-review/results.json');
const catalog=require('../../bridge/src/main/resources/b4/tiers-v1.json');
const read=name=>JSON.parse(fs.readFileSync(path.resolve(__dirname,'../../bridge/build/reports/b4-harvest-'+name+'.json')));
const output=path.join(__dirname,'results.json');
const {pinnedJar}=require('../../loot-static-sources-review/audit.cjs');
const {readNbt}=require('../../audit-lib.cjs');
function stepsFor(template,rotation) {
  const all=new Set(),work=new Map();
  for(const b of template.blocks) {
    const kind=types.get(template.palette[b.state].Name);
    if(!kind)continue;
    const [x,,z]=b.pos;
    const [rx,rz]=({NONE:[x,z],CLOCKWISE_90:[-z,x],CLOCKWISE_180:[-x,-z],COUNTERCLOCKWISE_90:[z,-x]})[rotation];
    const chunk=[(rx-17)>>4,(rz+15)>>4].join(',');
    all.add(chunk);
    if(kind.family)work.set(chunk,(work.get(chunk)||0)+1);
  }
  return {chunks:all.size,steps:[...work.values()].reduce((s,n)=>s+Math.ceil(n/128),0)};
}
function matrixSummary() {
  const data=read('matrix');
  assert.equal(data.length,540);
  const scope=new Set(),bands=new Map();
  for(const r of data) {
    const id=r.target+'/'+r.tier+'/'+r.sites;
    assert(!scope.has(id)&&[1,7,17,41].includes(r.sites)&&r.tier>=1&&r.tier<=5);
    scope.add(id);
    const target=catalog.targets[r.target];
    const band=target?(target.size??({1:'S',7:'M',17:'L',41:'X'})[r.sites]):
      ({'dungeons_arise:bandit_towers':'M','dungeons_arise:shiraz_palace':'X'})[r.target];
    assert.equal(r.cap36,catalog.capacities[band][r.tier-1]);
    assert(r.structure36>=r.harvest36&&r.structure36<=r.cap36*0.30&&r.harvest36<=r.cap36*0.15);
    for(const n of [r.forward36,r.reverse36])assert(n>=0&&n+r.structure36<=r.cap36);
    assert(r.survey36>=0&&r.survey36<=r.cap36);
    const key=band+r.tier;
    const row=bands.get(key)??{band,tier:r.tier,cap36:r.cap36,comparisons:0,structure36:r.structure36,
      harvest36:r.harvest36,orderSensitive:0,maxOrderDelta36:0};
    assert.equal(row.structure36,r.structure36);
    assert.equal(row.harvest36,r.harvest36);
    row.comparisons++;
    const delta=Math.abs(r.forward36-r.reverse36);
    if(delta) {
      row.orderSensitive++;
      assert(['dungeons_arise:mechanical_nest','dungeons_arise:scorched_mines'].includes(r.target));
      assert.equal(r.first_gemDebits,r.last_gemDebits);
      const goldDelta=(r.first_deliveredGoldNuggets-r.last_deliveredGoldNuggets)*24;
      assert.equal(r.first_goods36-r.last_goods36,goldDelta);
      assert.equal(r.reverse36-r.forward36,goldDelta);
      assert(delta<=72);
    }
    row.maxOrderDelta36=Math.max(row.maxOrderDelta36,delta);bands.set(key,row);
  }
  assert.equal(bands.size,20);
  return {scopes:new Set(data.map(r=>r.target)).size,comparisons:data.length,accounts:data.length*3,
    openings:data.reduce((s,r)=>s+3*r.sites,0),orderSensitive:data.filter(r=>r.forward36!==r.reverse36).length,
    maxOrderDelta36:Math.max(...data.map(r=>Math.abs(r.forward36-r.reverse36))),
    differences:data.filter(r=>r.forward36!==r.reverse36),
    byBand:[...bands.values()].sort((a,b)=>a.tier-b.tier||a.cap36-b.cap36)};
}
function summarize() {
  const wda=pinnedJar('wda'),templates=new Map();
  const stress=read('pressure'),cases=read('layouts');
  let pieces=0,positions=0,watched=0;
  const physical=new Map();
  for(const piece of review.pieces) {
    const groups=new Map();
    let total=0;
    for(const [id,n] of Object.entries(piece.blocks))if(types.has(id)){
      groups.set(id,{sourceCount:n});total+=n;
      if(!types.get(id).family)watched+=n;
    }
    if(total>0){
      assert(!physical.has(piece.template));
      physical.set(piece.template,{groups,total});positions+=total;pieces++;
    }
  }
  assert.deepEqual([pieces,positions,watched],[159,5456,625]);
  assert.deepEqual([stress.pieces,stress.positions,stress.cases],[pieces,positions,60*pieces]);
  assert.equal(cases.length,100);
  const seen=new Set(),examples={};
  for(const r of cases) {
    const key=[r.piece,r.tier,r.rotation].join('/');
    assert(!seen.has(key)&&['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'].includes(r.rotation));
    seen.add(key);
    const {groups,total}=physical.get(r.piece);
    const target=catalog.targets[r.piece.split('/')[0]];
    const cap=catalog.capacities[target.size??'L'][r.tier-1];
    assert.equal(r.cap36,cap);assert.equal(r.positions,total);
    const ceiling=Math.floor(cap*15/100);
    const winners=predict(groups,ceiling);
    let debit36=0,kept=0,observed=0;
    for(const [id,n] of winners){debit36+=n*types.get(id).unit36;kept+=n;}
    for(const [id,row] of groups)if(!types.get(id).family)observed+=row.sourceCount;
    assert.equal(r.replaced,total-kept-observed);assert.equal(r.debit36,debit36);
    if(!templates.has(r.piece))
      templates.set(r.piece,readNbt(wda.read('data/dungeons_arise/structures/'+r.piece.split(':')[1]+'.nbt')));
    assert.deepEqual(stepsFor(templates.get(r.piece),r.rotation),{chunks:r.chunks,steps:r.steps});
    const record=examples[r.piece]??={positions:total,observed,steps:[],tiers:{}};
    if(r.tier===1)record.steps.push(r.steps);
    const tier={cap36:cap,debit36,kept,replaced:r.replaced,items:Object.fromEntries(winners)};
    if(record.tiers[r.tier])assert.deepEqual(tier,record.tiers[r.tier]);
    record.tiers[r.tier]=tier;
  }
  assert.equal(Object.keys(examples).length,5);
  for(const row of Object.values(examples)) {
    assert.equal(row.steps.length,4);assert.equal(Object.keys(row.tiers).length,5);
  }
  return {schema:1,wda:review.sha256.wda,matrix:matrixSummary(),portfolio:{pieces,positions,watched,priced:positions-watched,
    cases:stress.cases,singleKindCeilings:stress.singleKindCeilings},layouts:{cases:cases.length,
    positions:cases.reduce((s,c)=>s+c.positions,0),assumedSignedSites:17,prior36:0,sharePercent:15,
    maxChecksPerStep:128,examples}};
}
if(require.main===module) {
  const data=summarize();
  if(process.argv.includes('--write'))fs.writeFileSync(output,JSON.stringify(data,null,2)+'\n');
  else assert.deepStrictEqual(data,JSON.parse(fs.readFileSync(output)));
  console.log(JSON.stringify({pressure:data.portfolio.cases,layouts:data.layouts.cases,positions:data.layouts.positions}));
}
module.exports={summarize};
