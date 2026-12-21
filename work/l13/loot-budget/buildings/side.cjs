'use strict';
const assert=require('node:assert/strict');
const {isDeepStrictEqual}=require('node:util');
const {tables}=require('../../bridge/src/main/resources/b4/side-rewards-v1.json');
const keys=(o,list)=>assert.deepEqual(Object.keys(o).sort(),list.sort(),'非标准来源回执字段错误');
const uint=(v,max,min=0)=>assert(Number.isSafeInteger(v)&&v>=min&&v<=max);
function summary(d){
  const r=d.sideRewards;
  keys(r,['samples','skipped',...(Object.hasOwn(r,'receipts')?['receipts']:[])]);uint(r.skipped,2147483647);
  assert(Array.isArray(r.samples)&&r.samples.length<=256&&(r.samples.length||r.skipped>0));
  const closed=new Set(),byRoot={},unknownItems=new Map();
  let size=0,selected=0,spawned=0,rejected=0,generated=0,altered=0;
  for(const [index,row] of r.samples.entries()){
    const {root,stage,items}=row;assert(Object.hasOwn(tables,root)&&typeof root==='string');
    const table=tables[root],brush=table.kind==='brush',end=stage==='SPAWNED'||stage==='REJECTED';
    keys(row,['root','stage','items','known36','unknown',...(end?['parent']:[])]);
    assert(brush?(stage==='SELECTED'||end):stage==='GENERATED');
    if(brush||table.kind==='trap'){
      const family=brush?(root.includes('ocean_ruin')?'ocean':root.endsWith('desert_pyramid')?'desert':''):'jungle';
      assert(d.host==='minecraft:overworld'&&(d.filter==='all'||family===d.filter));
    }else assert.equal(d.filter,'all');
    assert(Array.isArray(items)&&(brush?items.length===1:items.length<=64));
    size+=items.length;assert(size<=2048);
    if(end){
      uint(row.parent,index,1);
      const prior=r.samples[row.parent-1];
      assert(prior.stage==='SELECTED'&&prior.root===root&&!closed.has(row.parent),'考古掉落不匹配或重复');
      closed.add(row.parent);
      if(!isDeepStrictEqual(prior.items,items))altered++;
      if(stage==='SPAWNED')spawned++;else rejected++;
    }else if(brush)selected++;else generated++;
    let known=0,unknown=0;
    for(const l of items){
      const has=Object.hasOwn(l,'unit36');
      keys(l,['item','count',...(has?['unit36']:[]),...(l.dynamic?['dynamic']:[])]);
      assert(typeof l.item==='string'&&l.item.length<=160&&/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(l.item));
      uint(l.count,65536,1);
      const base=table.entries?.[l.item]?.unit36??0;
      if(has){
        uint(l.unit36,1000000,1);
        assert(l.dynamic?l.dynamic===true&&l.unit36>base:l.unit36===base,'物品单价与估值口径不符');
        known+=l.count*l.unit36;
      }else{
        assert(!base&&!l.dynamic);unknown+=l.count;
        if(stage==='SPAWNED'||stage==='GENERATED')unknownItems.set(l.item,(unknownItems.get(l.item)||0)+l.count);
      }
    }
    assert.equal(known,row.known36);assert.equal(unknown,row.unknown);
    const g=byRoot[root]??={};
    if(table.total&&!table.unknownWeight)g.baseMean36=table.known36/table.total;
    if(table.kind==='starter'){
      g.baseMean36=Object.values(table.entries).reduce((a,l)=>a+l.unit36*l.weight/l.poolWeight,0);
      const pools=Array(table.pools).fill(0);
      for(const l of items){
        const rule=table.entries[l.item];
        if(rule)pools[rule.pool]+=l.count;
      }
      if(pools.some(n=>n!==1)||items.some(l=>!table.entries[l.item]))g.packageChanges=(g.packageChanges||0)+1;
    }
    const t=g[stage]??={events:0,known36:0,unknown:0};
    t.events++;t.known36+=known;t.unknown+=unknown;
  }
  return {selected,spawned,rejected,generated,altered,pending:selected-spawned-rejected,
    skipped:r.skipped,byRoot,unknownItems:Object.fromEntries(unknownItems)};
}
function transition(a,b){
  if(!a.sideRewards)return;
  assert(b.sideRewards&&b.sideRewards.skipped>=a.sideRewards.skipped);
  const before=a.sideRewards.receipts||[];
  assert.deepEqual((b.sideRewards.receipts||[]).slice(0,before.length),before,'历史到账发生回退或改写');
  assert.deepEqual(b.sideRewards.samples.slice(0,a.sideRewards.samples.length),a.sideRewards.samples,
    '原始回执被改写或删除');
}
module.exports={summary,transition};
