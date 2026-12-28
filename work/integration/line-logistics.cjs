'use strict';
// Closed, finite lines only. Compare four independently saved checkpoints. No world writes.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {isDeepStrictEqual:equal}=require('node:util');
const {read,snapshot,compare}=require('./line-snapshot.cjs');
const ie='immersiveengineering:',mc='minecraft:';
const iron=mc+'iron_ingot',coke=ie+'dust_coke',steel=ie+'ingot_steel',slag=ie+'slag';
const sand=mc+'sand',gravel=ie+'slag_gravel',clay=mc+'clay_ball',water=mc+'water',concrete=ie+'concrete';
const valid=(n,limit)=>Number.isInteger(n)&&n>0&&n<=limit;
const empty=tag=>tag===undefined||(tag!==null&&typeof tag==='object'&&!Array.isArray(tag)&&!Object.keys(tag).length);
const groups=['feed','output','water','concrete'];

function layout(plan) {
  const pos=p=>Array.isArray(p)&&p.length===3&&p.every(x=>Number.isInteger(x)&&Math.abs(x)<30000000);
  assert(plan&&pos(plan.master)&&Object.keys(plan).every(k=>k==='master'||groups.includes(k)),'invalid plan');
  const seen=new Set([plan.master.join()]),chunk=p=>[Math.floor(p[0]/16),Math.floor(p[2]/16)].join();
  for(const role of groups){
    const list=plan[role]??[];
    assert(Array.isArray(list)&&list.length<=64&&list.every(pos),'invalid endpoint');
    for(const p of list){
      assert(!seen.has(p.join()),'repeated endpoint');
      seen.add(p.join());
    }
  }
  assert(plan.feed?.length,'missing feed');
  const across=role=>plan[role]?.some(p=>chunk(p)!==chunk(plan.master))||false;
  return {feed:across('feed')||across('water'),output:across('output')||across('concrete')};
}

function load(plan,reader){
  layout(plan);
  const state={master:reader(...plan.master)};
  for(const role of groups)state[role]=(plan[role]||[]).map(p=>reader(...p));
  return state;
}

function inventory(state){
  const s=snapshot(state.master),arc=s.kind==='arc',totals=new Map(),tools=[];
  assert(s.id===ie+(arc?'arc_furnace_master':'mixer_master'),'unexpected master');
  assert(state.feed.length>0&&(arc?state.output.length&&!state.water.length&&!state.concrete.length:
    !state.output.length&&state.water.length&&state.concrete.length),'missing line endpoint');
  const feed=arc?[iron,coke]:[sand,gravel,clay];
  const outputs=arc?[steel,slag]:[concrete];
  let delivered=0,retained=0;
  const put=(id,n)=>totals.set(id,(totals.get(id)||0)+n);
  const count=id=>totals.get(id)||0;
  function item(stack,allowed){
    assert(allowed.includes(stack.id)&&valid(stack.Count,64)&&empty(stack.tag)&&empty(stack.ForgeCaps),
      'wrong material, stack or lane');
    put(stack.id,stack.Count);
  }
  function liquid(f,allowed,limit){
    assert(f&&allowed.includes(f.FluidName)&&valid(f.Amount,limit)&&empty(f.Tag),'unexpected fluid');
    put(f.FluidName,f.Amount);
  }
  for(const [slot,stack] of s.inventory.entries()){
    if(!stack)continue;
    if(arc&&slot>=23){
      const wear=stack.tag?.graphDmg??0;
      assert(stack.id===ie+'graphite_electrode'&&stack.Count===1&&Number.isInteger(wear)&&wear>=0&&wear<96000,
        'unsupported electrode');
      tools.push(wear);
    }else{
      item(stack,!arc?feed:slot<12?[iron]:slot<16?[coke]:slot<22?[steel]:[slag]);
      if(arc&&slot>=16)retained+=stack.Count;
    }
  }
  if(arc)assert(tools.length===3,'missing electrode');
  for(const f of s.fluids){
    liquid(f,[water,concrete],8000);
    if(f.FluidName===concrete)retained+=f.Amount;
  }
  for(const role of ['feed','output'])for(const box of state[role]){
    const limit=new Map([[mc+'hopper',5],[mc+'barrel',27],[mc+'chest',27],[mc+'trapped_chest',27]]).get(box.id);
    assert(limit&&Array.isArray(box.Items)&&!Object.hasOwn(box,'LootTable'),'unsupported inventory');
    const seen=new Set();
    for(const stack of box.Items){
      assert(Number.isInteger(stack.Slot)&&stack.Slot>=0&&stack.Slot<limit&&!seen.has(stack.Slot),'bad slot');
      seen.add(stack.Slot);
      const blocker=role==='output'&&stack.id===mc+'stone';
      item(stack,blocker?[mc+'stone']:role==='feed'?feed:outputs);
      if(role==='output'&&!blocker)delivered+=stack.Count;
    }
  }
  for(const role of ['water','concrete'])for(const barrel of state[role]){
    assert([ie+'woodenbarrel',ie+'metalbarrel'].includes(barrel.id)&&barrel.tank,'unsupported tank');
    const f=barrel.tank;
    if(empty(f)||(f.Amount===0&&f.FluidName===mc+'empty'))continue;
    liquid(f,[role==='water'?water:concrete],12000);
    if(role==='concrete')delivered+=f.Amount;
  }
  let partial=0;
  for(const job of s.queue){
    assert(job.recipe===ie+(arc?'arcfurnace/steel':'mixer/concrete')&&job.process_processTick<(arc?400:500),
      'unexpected recipe or progress');
    if(arc){
      const a=job.process_inputAmounts;
      assert(a[0]===1&&a.slice(1).reduce((x,y)=>x+y,0)===1,'incorrect steel reservation');
    }else{
      const used=job.process_inputSlots.map(i=>s.inventory[i]);
      assert((!Object.hasOwn(job,'process_inputAmounts')||equal(job.process_inputAmounts,[]))&&
        equal(job.process_inputTanks,[0])&&used.length===3&&[...feed].every((id,i)=>used.some(st=>st.id===id&&st.Count>=(i===0?2:1))),
        'incorrect concrete reservation');
      partial+=job.process_processTick;
    }
  }
  const complete=arc?count(steel):(count(concrete)-partial)/500;
  assert(Number.isSafeInteger(complete)&&complete>=0,'conversion imbalance');
  const runs=complete+count(arc?iron:clay);
  assert(valid(runs,4096)&&s.queue.length<=runs-complete,'invalid lot size');
  if(arc)assert(count(slag)===complete&&count(coke)===runs-complete,'steel imbalance');
  else assert(count(sand)===2*(runs-complete)&&count(gravel)===runs-complete&&
    count(water)+count(concrete)===500*runs,'concrete imbalance');
  return {machine:s.kind,runs,complete,jobs:s.queue.length,delivered,retained,tools};
}

function check(initial,halted,reloaded,finished){
  const frames=[initial,halted,reloaded,finished];
  const [a,b,,c]=frames.map(inventory);
  assert(!compare(halted.master,reloaded.master).changed.length,'machine changed while halted');
  for(const role of groups){
    const stock=s=>s[role].map(be=>[be.Items,be.tank,be.sideConfig]);
    assert(equal(stock(halted),stock(reloaded)),'endpoint changed while halted');
    const identity=s=>s[role].map(be=>be.id);
    assert(frames.every(s=>equal(identity(s),identity(initial))),'endpoint changed');
  }
  assert([b,c].every(s=>s.machine===a.machine&&s.runs===a.runs),'lot size changed');
  assert(!a.jobs&&!a.complete&&!a.delivered&&!a.retained,'line not empty at start');
  const start=snapshot(initial.master);
  assert(!start.inventory.slice(0,23).some(Boolean)&&!start.fluids.length,'feed must start outside');
  assert((b.jobs||b.retained||b.delivered)&&b.delivered<c.delivered,'no intermediate work');
  assert(c.complete===a.runs&&!c.jobs&&!c.retained&&c.delivered===(a.machine==='arc'?2:500)*a.runs,
    'undelivered output');
  if(a.machine==='arc'){
    const delta=(now,then)=>now.tools.map((n,i)=>n-then.tools[i]);
    for(const [to,from] of [[b,a],[c,b]]){
      const d=delta(to,from);
      assert(d[0]>=0&&d.every(n=>n===d[0]),'inconsistent wear');
    }
    const wear=c.tools[0]-a.tools[0];
    assert(wear>=400*Math.ceil(a.runs/12)&&wear<=400*a.runs,'implausible wear');
  }
  return {machine:a.machine,runs:a.runs,haltedJobs:b.jobs,retainedAtStop:b.retained,
    deliveredAtStop:b.delivered,delivered:c.delivered,unit:a.machine==='arc'?'items':'mB',
    recipeFE:a.runs*(a.machine==='arc'?204800:3000),...(a.machine==='arc'?{wear:c.tools[0]-a.tools[0]}:{})};
}

module.exports={layout,load,check};
if(require.main===module){
  try{
    const [file,...worlds]=process.argv.slice(2);
    const plan=JSON.parse(fs.readFileSync(file,'utf8')),across=layout(plan);
    assert(across.feed&&across.output,'both lanes must cross a chunk boundary');
    assert(worlds.length===4&&new Set(worlds.map(w=>fs.realpathSync(path.join(w,'region')))).size===4);
    const result=check(...worlds.map(w=>load(plan,(...p)=>read(w,...p))));
    console.log(JSON.stringify({...result,across}));
  }catch{
    console.error('Line unverified. Check layout, four distinct closed copies, reserved feed, blocked lanes and output totals.');
    process.exitCode=1;
  }
}
