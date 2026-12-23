'use strict';
// Audit one explicit /expedition audit snapshot <uuid> at a time. No world access or writes.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {checkAccess,account}=require('../automation/access.cjs');
const catalog=require('../../bridge/src/main/resources/b4/tiers-v1.json');
const types=new Map();
function add(name,family,points,replacement) {
  const id='minecraft:'+name;
  types.set(id,{id,family,unit36:points==null?null:36*points,
    replacement:replacement==null?null:replacement.includes(':')?replacement:'minecraft:'+replacement});
}
for(const stage of ['','exposed_','weathered_','oxidized_'])
  for(const wax of ['','waxed_'])add(wax+(stage?stage+'copper':'copper_block'),'copper',27,'waxed_'+stage+'cut_copper');
add('raw_copper_block','copper',54,'waxed_cut_copper');
for(const family of ['copper','coal']) {
  if(family==='coal')add('coal_block','coal',18,'blackstone');
  for(const deep of [false,true])add((deep?'deepslate_':'')+family+'_ore',family,
    family==='coal'?8:120,deep?'deepslate':'stone');
}
add('bookshelf','library',3,'expedition_bridge:archive_shelf');
for(const id of ['quartz_block','nether_quartz_ore','lapis_block','lapis_ore','deepslate_lapis_ore',
    'amethyst_block','amethyst_cluster','budding_amethyst','small_amethyst_bud','medium_amethyst_bud',
    'large_amethyst_bud','glowstone','sea_lantern','hay_block'])add(id,null,null,null);

const eq=(a,b,label)=>assert.equal(a,b,label);
function number(obj,key,max=Number.MAX_SAFE_INTEGER,min=0) {
  const n=obj[key];
  assert(Number.isSafeInteger(n)&&n>=min&&n<=max,'非法计数 '+key);
  return n;
}
function coord(p) {
  return ['x','y','z'].map(k=>number(p,k,k==='y'?2047:33554431,k==='y'?-2048:-33554432)).join(',');
}
function addPos(set,p) {
  const key=coord(p);
  assert(!set.has(key),'重复位置 '+key);
  set.add(key);
}
const {fieldFixed,careerRoot}=require('../../field-check.cjs');
function readCapacity(loot) {
  const t=number(loot,'tier',5,1)-1,n=number(loot,'signedSites')-(loot.field?.crates??0);
  if(loot.target==='dungeons_arise:bandit_towers'||loot.target==='dungeons_arise:shiraz_palace') {
    eq(loot.mode,'settlement','两图账本模式');
    return [30,55,90,150,240][t]*(loot.target.endsWith(':bandit_towers')?3:6)*18;
  }
  const target=catalog.targets[loot.target];
  assert(target&&Array.isArray(target.roots),'不是当前试点建筑');
  eq(loot.mode,'tiers','扩展账本模式');
  return catalog.capacities[target.size??(n<=6?'S':n<=16?'M':n<=40?'L':'X')][t];
}
function checkFunds(loot,occupied) {
  const cap=readCapacity(loot);
  eq(loot.cap36,cap,'整栋上限');
  const paid=['goods36','structure36','supply36','remaining36'].reduce((s,k)=>s+number(loot,k,cap),0);
  eq(paid+36*number(loot,'gemDebits',number(loot,'gemCap',Math.floor(cap/36))),cap,'整栋收支');
  assert(number(loot,'usedSites')<=loot.signedSites,'使用箱位超过登记数量');
  eq(loot.truncated,false,'快照箱位被截断，无法精确核验');
  assert(Array.isArray(loot.used)&&loot.used.length===loot.usedSites,'缺少已用箱位');
  let goods=fieldFixed(loot),gems=0,pending=0,paidSupply=0,blocked=0;
  for(const site of loot.used) {
    addPos(occupied,site);
    goods+=number(site,'goods36',cap);gems+=number(site,'gemPoints',loot.gemCap);
    if(loot.mode==='tiers') {
      assert(catalog.targets[loot.target].roots.includes(site.table)||(loot.field?.crates===2&&site.table===careerRoot),'非本图箱表');
      eq(typeof site.finalized,'boolean','缺首开状态');eq(typeof site.supplyPaid,'boolean','缺预留状态');
      if(!site.finalized||(site.supply36&&!site.supplyPaid))pending++;
      if(site.supplyPaid)paidSupply+=number(site,'supply36',cap,1);
      blocked+=number(site,'blockedLow');
    }
  }
  eq(loot.goods36,goods,'物资合计');eq(loot.gemDebits,gems,'宝石合计');
  if(loot.mode==='tiers') {
    eq(loot.pendingSites,pending,'首开在途');eq(loot.supplyPaid36,paidSupply,'补给实付');
    eq(loot.blockedLow,blocked,'低级拦截');
    assert(paidSupply<=loot.supply36,'补给超支');
  }
  return cap;
}
function checkPrior(m,occupied) {
  const survey=m.mode==='survey';
  let prior=0,display=0,kept=0,changed=0,blocks=0,slots=0,readOnly=0,empty=0,swaps=0;
  assert(Array.isArray(m.sources),'缺少原有结构行');
  for(const row of m.sources) {
    coord(row);
    if(row.origin==='block') {
      addPos(occupied,row);blocks++;
      const cost=number(row,'debit36',m.debit36);
      prior+=cost;
      if(survey)eq(row.decision,'observed','调查修改方块');
      else if(row.decision==='keep')kept++;
      else {
        assert(['limit','tier','budget'].includes(row.decision)&&row.replacement,'无效方块结果');
        changed++;
      }
      eq(cost>0,row.decision==='keep','原方块收费');
    } else if(row.decision==='observed') {
      assert(survey||row.origin==='hopper','未结算展示槽');
      if(row.origin==='hopper')occupied.add(coord(row));
      readOnly++;
    } else {
      assert(!survey&&row.delivered,'调查修改展示物');
      display+=number(row,'debit36',m.debit36);slots++;
      if(row.id!==row.delivered)swaps++;
      if(row.delivered==='minecraft:air')empty++;
    }
  }
  for(const [key,n] of Object.entries({blockCount:blocks,kept,replaced:changed,readOnlyCount:readOnly,display36:display,
      settledSlots:slots,changedSlots:swaps,emptySlots:empty}))eq(m[key],n,key);
  return prior;
}

// Allocate one retained block at a time. The ordering is fixed by the reviewed family and type list.
function predict(rows,ceiling) {
  const spent=new Map(),kept=new Map();
  let left=ceiling;
  while(left>0) {
    const choices=[...types.values()].filter(t=>t.family&&t.unit36<=left&&
      (rows.get(t.id)?.sourceCount||0)>(kept.get(t.id)||0));
    if(!choices.length)break;
    const score=t=>spent.get(t.family)||0;
    choices.sort((a,b)=>score(a)-score(b)||b.unit36-a.unit36);
    const chosen=choices[0];
    spent.set(chosen.family,score(chosen)+chosen.unit36);
    kept.set(chosen.id,(kept.get(chosen.id)||0)+1);
    left-=chosen.unit36;
  }
  return kept;
}

function checkGroups(h,settle,occupied) {
  assert(Array.isArray(h.groups)&&h.groups.length<=types.size,'异常分组数');
  const rows=new Map(),samples=new Map();
  for(const row of h.groups) {
    assert(types.has(row.id)&&!rows.has(row.id),'物资类型未知或重复');
    rows.set(row.id,row);number(row,'sourceCount',65536,1);
  }
  const counts=predict(rows,settle?h.ceiling36:0);
  let positions=0,debit=0,kept=0,replaced=0,observed=0,watched=0;
  for(const [id,row] of rows) {
    const t=types.get(id),n=row.sourceCount,keep=counts.get(id)||0,readOnly=!t.family||!settle;
    const changes=readOnly?0:n-keep;
    eq(row.surveyOnly,!t.family,id+' 用途');
    eq(row.unit36,t.unit36??undefined,id+' 单价');eq(row.kept,keep,id+' 分配');
    eq(row.debit36,keep*(t.unit36||0),id+' 扣减');eq(row.replaced,changes,id+' 替换');
    eq(row.observed,readOnly?n:0,id+' 只读');eq(row.replacement,changes?t.replacement:undefined,id+' 替代物');
    const want=new Set(readOnly?['observed']:[...(keep?['keep']:[]),...(changes?['replace']:[])]);
    assert(Array.isArray(row.examples)&&row.examples.length===want.size,'缺少代表位置');
    for(const p of row.examples) {
      assert(want.delete(p.decision),'重复样本或错误结果');
      addPos(occupied,p);
      samples.set(coord(p),{source:id,expected:p.decision==='replace'?t.replacement:id,decision:p.decision});
    }
    positions+=n;debit+=row.debit36;kept+=keep;replaced+=changes;observed+=row.observed;
    if(!t.family)watched+=n;
  }
  assert(positions<=65536&&debit<=h.ceiling36,'回收超上限');
  for(const [k,n] of Object.entries({positions,debit36:debit,kept,replaced,observed}))eq(h[k],n,k);
  return {samples,watched};
}

function checkInspection(inspection,expected) {
  assert(inspection&&Array.isArray(inspection.samples),'缺少现场抽查');
  const tally={matches:0,changed:0,outside:0,unloaded:0};
  for(const sample of inspection.samples) {
    const key=coord(sample),want=expected.get(key);
    assert(want,'现场样本与回执位置不符');
    for(const k of ['source','expected','decision'])eq(sample[k],want[k],'现场样本 '+k);
    expected.delete(key);
    if(sample.status==='unloaded'||sample.status==='outside') {
      eq(sample.actual,undefined,'未读取的位置却有结果');tally[sample.status]++;
    } else {
      assert(typeof sample.actual==='string'&&sample.actual.includes(':'),'缺少现场方块');
      const same=sample.actual===sample.expected;
      eq(sample.status,same?'match':'changed','现场状态');
      tally[same?'matches':'changed']++;
    }
  }
  eq(expected.size,0,'部分样本未报告');
  for(const [k,n] of Object.entries(tally))eq(inspection[k],n,'样本合计 '+k);
  eq(tally.outside,0,'样本越过口袋边界');
  return tally;
}
function verify(report) {
  assert(report&&report.portalCount===1&&report.portals?.length===1,'需要指定一扇门导出的快照');
  const p=report.portals[0],l=report.buildingLoot;
  assert(/^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i.test(p.id)&&p.id===report.scope,'实例标识不匹配');
  assert(p.phase==='READY'&&l?.status==='registered','目标未就绪或没有登记');
  eq(p.effectiveTier,l.tier,'门等级');eq(p.structure,l.target,'目标');
  const m=l.structureMaterials,h=m?.harvest;
  assert(h&&m.receiptSchema===4&&['survey','settle'].includes(m.mode),'不是本轮调查或结算实例');
  const occupied=new Set(),cap=checkFunds(l,occupied),prior=checkPrior(m,occupied);
  const reserved=number(m,'reserved36',cap);
  assert(reserved>=l.supply36+(l.field?.house36??0),'预留少于当前补给和职业房');
  eq(m.ceiling36,Math.min(cap-reserved,Math.floor(cap*number(m,'maxPercent',50,1)/100)),'结构上限');
  const left=m.ceiling36-prior-m.display36;
  eq(h.ceiling36,Math.min(left,Math.floor(cap*number(h,'maxPercent',m.maxPercent,1)/100)),'回收上限');
  number(h,'sitesCRC32',0xffffffff);
  const {samples,watched}=checkGroups(h,m.mode==='settle',occupied);
  eq(m.block36,prior+h.debit36,'实物分项');eq(m.debit36,m.block36+m.display36,'结构合计');
  eq(l.structure36,m.debit36,'整栋结构支出');
  eq(m.allBlockCount,m.blockCount+h.positions,'所有方块');eq(m.allKept,m.kept+h.kept,'所有保留');
  eq(m.allReplaced,m.replaced+h.replaced,'所有替换');
  checkAccess(l);
  const check=checkInspection(l.harvestInspection,samples);
  const state=!h.positions?'no_sources':watched===h.positions?'observation_only':
    check.changed?'changed':check.unloaded?'partial':'sampled';
  return {target:l.target,tier:l.tier,mode:m.mode,ledger:'balanced',state,positions:h.positions,
    watched,kept:h.kept,replaced:h.replaced,harvest36:h.debit36,structure36:l.structure36,
    goods36:l.goods36,gemPoints:l.gemDebits,supply36:l.supply36,remaining36:l.remaining36,
    usedSites:l.usedSites,pendingSites:l.pendingSites??null,...check};
}
function same(a,b) {
  return require('node:util').isDeepStrictEqual(a,b);
}
function compare(before,after) {
  const a=verify(before),b=verify(after);
  const first=before.buildingLoot,last=after.buildingLoot;
  if(before.scope===after.scope) {
    assert(a.target===b.target&&a.tier===b.tier&&a.mode===b.mode&&first.cap36===last.cap36
      &&first.signedSites===last.signedSites,'同一实例的目标、等级、签发或上限改变');
    assert(same(first.structureMaterials,last.structureMaterials),'同一实例的结构回执已改变');
    for(const key of ['house','crates','house36','graves','terrain36','fixed36','credits'])
      assert(same(first.field?.[key],last.field?.[key]),'同一实例的附属物资已改变');
    const used=new Map(last.used.map(r=>[coord(r),r]));
    for(const row of first.used) {
      const now=used.get(coord(row));
      assert(now&&now.table===row.table,'已用箱位消失或被改写');
      if(row.finalized&&(!row.supply36||row.supplyPaid))
        assert(same(row,now),'已结算箱位改变');
    }
    return {comparison:'same_instance',newSites:b.usedSites-a.usedSites,
      sameAccount:same(account(first),account(last)),before:a,after:b};
  }
  assert(a.mode==='survey'&&b.mode==='settle','不同实例只对照调查组与结算组');
  const shape=l=>{
    const m=l.structureMaterials;
    return [l.target,l.tier,l.signedSites,l.cap36,m.reserved36,m.maxPercent,m.harvest.maxPercent,
      m.harvest.groups.map(r=>[r.id,r.sourceCount]).sort(),
      m.sources.map(r=>[r.origin,r.id,r.potion??'',r.count]).sort()];
  };
  // Different origins make absolute coordinates and their CRC unsuitable for comparing separate instances.
  return {comparison:same(shape(first),shape(last))?'same_counts':'different_counts',before:a,after:b};
}

if(require.main===module) {
  try {
    const files=process.argv.slice(2);
    assert(files.length===1||files.length===2,'用法 node verify.cjs 快照.json [第二份快照.json]');
    const input=files.map(f=>JSON.parse(fs.readFileSync(f,'utf8').replace(/^\uFEFF/,'')));
    console.log(JSON.stringify(input.length===1?verify(input[0]):compare(...input),null,2));
  } catch(e) {
    console.error(e.code==='ERR_ASSERTION'?e.message:'快照读取失败或字段格式错误');
    process.exitCode=1;
  }
}
module.exports={types,predict,verify,compare};
