'use strict';
// A fixed two-cycle protocol, not a generic declaration of runtime coverage.
const {readFileSync}=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {verify}=require('./transit.cjs'),{inspect}=require('./arrivals.cjs');
const root='minecraft:archaeology/trail_ruins_common';
const product='minecraft:light_blue_dye',dyes=['minecraft:blue_dye','minecraft:white_dye'];
function trial(a,b,c,d){
  const start=inspect(a,b),paid=inspect(b,c),quiet=inspect(c,d);
  const [first,paused,last,reload]=[a,b,c,d].map(x=>x.buildingDiscovery);
  const count=x=>x.sideRewards?.receipts?.length||0;
  const rows=last.sideRewards?.receipts||[],samples=last.sideRewards?.samples||[];
  const pre=rows.slice(count(first),count(paused)),post=rows.slice(count(paused));
  const gaps=new Set();
  if(!paused.batch?.paused||last.batch?.resumes!==paused.batch.resumes+1||!reload.batch?.paused)
    gaps.add('needPauseResumeAndReload');
  if(Object.keys(start.newGains).length||quiet.newEvents||count(last)!==count(reload)
     ||paid.arrivals?.outstanding||quiet.arrivals?.outstanding||paid.arrivals?.review||start.arrivals?.review)
    gaps.add('unstableOrUnresolved');
  const origins=new Map();
  const rounds=pre.filter(e=>e.action==='MIX');
  if(rounds.length!==2||pre.length!==10||pre.filter(e=>e.action==='BASIN').length!==4
     ||pre.filter(e=>e.action==='DROP').length!==4)gaps.add('needTwoCycles');
  let prior=0;
  for(const e of rounds){
    const seen=[];
    for(const {bundle,units} of e.inputs){
      const drop=rows[bundle-1],sample=samples[drop?.sample-1],item=sample?.items[drop.slot];
      const key=drop?.sample+'/'+drop?.slot;
      if(bundle<=count(first)||drop?.action!=='DROP'||sample?.stage!=='SPAWNED'||sample.root!==root
        ||item?.count!==1||item.unit36!==18||units!==1||origins.has(key)||
        !pre.some(x=>x.action==='BASIN'&&x.motion.from===bundle))gaps.add('unprovenIngredient');
      origins.set(key,item?.item);seen.push(item?.item);
    }
    const p=e.products[0];
    if(seen.sort().join()!==dyes.join()||e.products.length!==1||p.item!==product||p.prior!==prior||p.count!==2)
      gaps.add('notMergedDyes');
    prior=e.motion.into;
  }
  const [resume,pull,collect]=post;
  if(post.length!==3||resume?.action!=='RESUME_BASIN'||resume.motion.from!==prior||resume.motion.count!==4
      ||pull?.action!=='PULL'||pull.intake?.left!==3||collect?.action!=='COLLECT'||collect.amount!==3
      ||post.some(e=>e.branch!==prior||e.sample!==rounds.at(-1)?.sample||e.slot!==rounds.at(-1)?.slot))
    gaps.add('incorrectWithdrawal');
  function receive(action,amount){
    const result=verify(a,c,d,'BASIN,MIX,RESUME_BASIN,'+action);
    for(const gap of result.gaps)gaps.add(gap);
    const [line]=result.deliveries;
    if(result.deliveries.length!==1||result.matched!==amount||result.source36!==18*amount
       ||line?.to!==product||line.unknown||line.root!=='mixed'||Object.keys(line.byOrigin||{}).length!==4
       ||(action==='PULL'?line.recipient!=='PULL':!line.recipient.startsWith('player-')))gaps.add('wrongRecipient:'+action);
    return line;
  }
  const device=receive('PULL',1),player=receive('COLLECT',3);
  const gain=paid.newGains.mixed;
  if(Object.keys(paid.newGains).length!==1||gain?.known36!==54||gain.pickup!==3||gain.unknown)gaps.add('playerGain');
  for(const [key,item] of origins){
    const x=device?.byOrigin?.[key],y=player?.byOrigin?.[key];
    if(x?.root!==root||y?.root!==root||x.item!==item||y.item!==item||x.value36+y.value36!==18
       ||gain?.byOrigin?.[key]!==y.value36)gaps.add('wrongOrigin:'+key);
  }
  return {ingredients:origins.size,merged:prior,device,player,gaps:[...gaps]};
}
const read=p=>JSON.parse(readFileSync(p,'utf8').replace(/^\uFEFF/,''));
function fixture(dir){
  const [a,b,c,d]=['split-reloaded','basin-paused','basin-paid','basin-reloaded'].map(x=>read(path.join(dir,x+'.json')));
  const result=trial(a,b,c,d);
  assert.deepEqual(result.gaps,[]);assert.equal(result.ingredients,4);
  const other=structuredClone(b);other.buildingDiscovery.batch.paused=false;
  assert(trial(a,other,c,d).gaps.includes('needPauseResumeAndReload'));
  const swapped=[c,d].map(x=>structuredClone(x));
  for(const frame of swapped)frame.buildingDiscovery.sideRewards.receipts.at(-3).action='RESUME_MILL';
  assert(trial(a,b,...swapped).gaps.includes('incorrectWithdrawal'));
  for(const frame of swapped)frame.buildingDiscovery.sideRewards.receipts.at(-4).products[0].prior=0;
  assert.throws(()=>trial(a,b,...swapped));
  return result;
}
if(require.main===module)try{
  const args=process.argv.slice(2);
  assert([1,4].includes(args.length),'请输入离线样本目录或开始、合堆暂停、抽取实收、重载四份快照');
  const result=args.length===1?fixture(args[0]):trial(...args.map(read));
  console.log(JSON.stringify(result));if(result.gaps.length)process.exitCode=2;
}catch(error){console.error(error.message);process.exitCode=1}
module.exports={fixture,trial};
