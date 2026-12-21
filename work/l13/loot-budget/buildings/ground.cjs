'use strict';
const assert=require('node:assert/strict');
const hosts=new Set(['minecraft:overworld','minecraft:the_nether','minecraft:the_end']);
const key=p=>p.sample+'/'+p.slot;
const pos=n=>Number.isSafeInteger(n)&&n>=0;
function trail(lines,origin,observe){
  assert(hosts.has(origin));
  const bundles=new Map(),byLine=new Map();
  const report={merges:0,mixed:0,untracked:0,transfers:0,paths:{},hopper:0,cart:0,device36:0,
    unpricedDevice:0,pickupByDimension:{},deviceByDimension:{},openStacks:0,
    observedUnits:0,ordinaryTaken:0,legacyPickups:0,quarantined:0};
  const bind=g=>{
    bundles.set(g.id,g);for(const l of g.lines)byLine.set(l,g);
  };
  const unbind=g=>{
    bundles.delete(g.id);for(const l of g.lines)byLine.delete(l);
  };
  const size=g=>g.lines.reduce((n,x)=>n+lines.get(x).remaining,g.plain);
  function drop(e,id){
    assert(!byLine.has(key(e))&&!bundles.has(id));
    bind({id,host:origin,lines:[key(e)],plain:0,routed:false});
  }
  function move(e){
    const m=e.motion;
    assert.deepEqual(Object.keys(m).sort(),['base','count','from','host','into']);
    const {from,into,count,base,host}=m;
    assert(hosts.has(host)&&[from,into,count,base].every(pos)&&from!==into&&count>0&&count+base<=65536);
    const a=bundles.get(from),b=bundles.get(into),g=b||a;
    assert((!from||a&&size(a)===count)&&(!into||b&&size(b)===base)&&g.lines[0]===key(e),'无效实体或数量不守恒');
    if(e.action==='TRAVEL'){
      assert(from&&!into&&!base&&g.host!==host);
      const route=g.host+'>'+host;
      report.paths[route]=(report.paths[route]||0)+1;
      observe?.(e,g.lines);report.transfers++;g.routed=true;g.host=host;return;
    }
    assert(base>0&&count+base<=64&&g.host===host&&(!a||a.host===host));
    const refs=[...(b?.lines||[]),...(a?.lines||[])];
    assert(refs.every(k=>lines.get(k).item===lines.get(key(e)).item),'不同物品不能合堆');
    if(a)unbind(a);
    if(b)unbind(b);
    const plain=(a?a.plain:count)+(b?b.plain:base);
    if(plain)report.mixed++;
    report.untracked+=!a?count:!b?base:0;
    observe?.(e,refs);
    bind({id:g.id,host,lines:refs,plain,routed:true});report.merges++;
  }
  function release(e){
    const g=byLine.get(key(e)),review=e.action==='REVIEW';
    if(!g){assert(review&&!Object.hasOwn(e,'parts'));return [e]}
    assert(g.lines[0]===key(e));
    const tracked=size(g)-g.plain,head=lines.get(key(e));
    assert(review||e.amount<=tracked&&(e.amount===tracked||!g.plain&&g.lines.every(k=>
      lines.get(k).root===head.root&&lines.get(k).unit===head.unit)),'混合来源不能猜测部分归属');
    if(review)report.quarantined+=tracked;
    else if(Object.hasOwn(e,'intake')){
      const m=e.intake;
      assert.deepEqual(Object.keys(m).sort(),['before','host','increase','left']);
      assert(m.host===g.host&&m.before===size(g)&&pos(m.left)&&m.increase===m.before-m.left
        &&m.increase===g.plain+e.amount&&(!g.plain||!m.left),'实物减少、库存增量或维度不符');
      report.observedUnits+=m.increase;report.ordinaryTaken+=g.plain;
    }else{
      assert(!g.routed&&e.action==='PICKUP','转移后缺少库存差额');
      report.legacyPickups++;
    }
    let left=e.amount;
    const rest=[],parts=[];
    for(const k of g.lines){
      const l=lines.get(k),n=Math.min(l.remaining,left);
      if(review||n)parts.push({sample:l.sample,slot:l.slot,amount:n});
      if(!review&&n<l.remaining)rest.push(k);
      left-=n;
    }
    if(parts.length>1)assert.deepEqual(e.parts,parts,'实体拆分凭据不符');
    else assert(!Object.hasOwn(e,'parts'));
    if(!review&&e.intake)observe?.(e,parts.map(key),parts);
    if(e.action==='PICKUP')report.pickupByDimension[g.host]=(report.pickupByDimension[g.host]||0)+e.amount;
    if(e.action==='HOPPER'||e.action==='CART')
      report.deviceByDimension[g.host]=(report.deviceByDimension[g.host]||0)+e.amount;
    unbind(g);if(rest.length)bind({...g,lines:rest,plain:0,routed:g.routed||!!e.intake});
    return parts;
  }
  function finish(){report.openStacks=bundles.size;return report}
  return {drop,move,release,finish,report};
}
module.exports={trail};
