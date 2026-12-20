'use strict';
// Compare the same offers in reverse order using the Java allocator built by compileJava.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {inputs}=require('../stages.cjs');
const {random,sampler}=require('../large/draw.cjs');
const {describe,annotate}=require('../quality/model.cjs');
const {tableLoader}=require('../../loot-valuation/sources.cjs');
const {encode}=require('../analyze.cjs');
const {target}=require('./derive.cjs');
const {tables:rules}=require(target);
const gems=require('../../loot-gem-review/results.json');
const layouts=[...require('../../loot-valuation/building/layouts.json')
    .filter(l=>l.structure==='dungeons_arise:bandit_towers'),require('../palace.json')];
const trials=32;
function gem(rng) {
  if(rng()>0.2)return 0;
  let u=rng();
  for(const row of gems.valuation.rows)if((u-=gems.distributionLuck0[row.rarity])<0)return row.proposedValue;
  throw Error('Unpriced gem');
}
function item(raw,state) {
  const {id,count,state:meta}=annotate(raw,state);
  const enchant=meta?.enchant;
  // Stress proxies only. Neither the enchant request nor treasure eligibility proves a final enchantment.
  const level=!enchant?0:enchant.random?3:Math.ceil(enchant.level/8);
  return {id:id==='minecraft:book' && enchant?'minecraft:enchanted_book':id,count,level,
    treasure:!!enchant?.treasure,rarity:meta?.affix?'apotheosis:'+meta.affix:null};
}
function samples() {
  const input=[],raw=tableLoader();
  for(const map of inputs()) {
    const draw=sampler(map,describe(raw));
    for(const {structure:target,tables} of layouts) {
      const ids=Object.keys(tables).sort();
      const key=JSON.stringify(ids.map(k=>[k,tables[k]]));
      for(let i=0;i<trials;i++) {
        const label=key+'@'+i,rng=random(label,'base'),state=random(label,'quality'),jewel=random(label,'apoGem');
        const sites=ids.flatMap(root=>Array.from({length:tables[root]},()=>({
          root,gem:gem(jewel),items:draw(root)(rng).map(x=>item(x,state))
        })));
        sites.sort((a,b)=>Number(rules[b.root].priority)-Number(rules[a.root].priority));
        input.push(JSON.stringify({target,seed:Math.floor(random(label,'gates')()*2**32),sites}));
      }
    }
  }
  return input.join('\n');
}

function run(gson) {
  assert(gson && fs.existsSync(gson),'Pass the path to the local Gson jar');
  const bridge=path.resolve(__dirname,'../../bridge');
  const cp=[path.join(bridge,'build/classes/java/main'),path.join(bridge,'src/main/resources'),gson].join(path.delimiter);
  const p=spawnSync('java',['-Xmx384m','--class-path',cp,path.join(__dirname,'Replay.java')],
    {input:samples(),encoding:'utf8',maxBuffer:2**24});
  assert.equal(p.status,0,p.stderr||String(p.error));
  const result=JSON.parse(p.stdout);
  assert.equal(Object.keys(result).length,20);
  for(const [key,row] of Object.entries(result)) {
    assert.equal(row.samples,trials*2*(key.startsWith('bandit')?10:1));
    assert(row.units>0 && row.units<=row.capacity && row.withGems>0 && row.nonempty>0);
    assert.equal(row.emptyPriority,0,key);
    assert(row.emptied/row.nonempty<=0.001,key);
    assert.equal(Object.values(row.emptyCauses).reduce((a,b)=>a+b,0),row.emptied,key);
    if(key.startsWith('shiraz'))assert.equal(row.emptied,0,key);
    const opposite=result[key.replace(/priority(First|Last)$/,(_,x)=>x==='First'?'priorityLast':'priorityFirst')];
    for(const metric of ['samples','nonempty','priority','capacity'])assert.equal(row[metric],opposite[metric]);
  }
  return {trials,layouts:layouts.length,scenarios:2,result};
}
if(require.main===module) {
  const [gson,flag,...extra]=process.argv.slice(2);
  assert(!extra.length && (!flag || flag==='--write'));
  const data=run(gson),out=path.join(__dirname,'results.json');
  if(flag)fs.writeFileSync(out,encode(data));
  else assert.deepEqual(data,JSON.parse(fs.readFileSync(out)));
  for(const [key,r] of Object.entries(data.result))if(r.emptied)
    console.log(key,'empty',r.emptied+'/'+r.nonempty,'priority',r.emptyPriority+'/'+r.priority,r.emptyCauses);
  console.log('Verified',data.trials*data.scenarios*data.layouts*5*2,'building runs');
}
module.exports={gem};
