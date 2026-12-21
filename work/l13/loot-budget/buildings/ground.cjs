'use strict';
const assert=require('node:assert/strict');
const hosts=new Set(['minecraft:overworld','minecraft:the_nether','minecraft:the_end']);
const key=p=>p.sample+'/'+p.slot+(p.branch?'/'+p.branch:'');
const part=(p,n)=>({sample:p.sample,slot:p.slot,...(p.branch?{branch:p.branch}:{}),amount:n});
const pos=n=>Number.isSafeInteger(n)&&n>=0;
function trail(lines,origin,observe){
  assert(hosts.has(origin));
  const handoffs=new Map(),bundles=new Map(),byLine=new Map();
  const report={merges:0,mixed:0,untracked:0,transfers:0,paths:{},hopper:0,dispatched:0,delivered:0,cart:0,funnel:0,engineering:0,belt_funnel:0,belts:0,ejections:0,inTransit:0,device36:0,
    unpricedDevice:0,pickupByDimension:{},deviceByDimension:{},openStacks:0,
    switches:0,processed:0,split:0,products:{},observedUnits:0,ordinaryTaken:0,legacyPickups:0,quarantined:0};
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
  function change(e,id){
    const k=key(e),m=e.motion,b=bundles.get(m.from);
    assert.deepEqual(Object.keys(m).sort(),['base','count','from','host','into']);
    assert(b?.transit&&b.lines[0]===k&&m.host===b.host&&m.into===id&&!bundles.has(id)
      &&pos(m.base)&&pos(m.count)&&m.count>0&&size(b)===m.count+m.base,'换带或加工没有同一在途物堆');
    let next={...b,id};
    if(e.action==='SWITCH'){
      assert.equal(m.base,0);report.switches++;
    }else{
      assert(!b.plain&&typeof e.product==='string'&&e.product.length<=160&&e.product!=='minecraft:air'
        &&/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(e.product),'无效加工凭据');
      if(m.base){
        assert.equal(b.lines.length,1,'不能把混合订单拆给猜测的来源');
        const source=lines.get(k),child={...source,branch:id,item:e.product,remaining:m.count};
        const out=key(child);assert(!lines.has(out));
        source.remaining=m.base;lines.set(out,child);next.lines=[out];report.split++;
      }else for(const line of b.lines)lines.get(line).item=e.product;
      report.processed++;report.products[e.product]=(report.products[e.product]||0)+m.count;
    }
    if(!m.base)unbind(b);
    bind(next);observe?.(e,next.lines,null,m.base?k:null);
  }
  function move(e){
    const m=e.motion;
    assert.deepEqual(Object.keys(m).sort(),['base','count','from','host','into']);
    const {from,into,count,base,host}=m;
    assert(hosts.has(host)&&[from,into,count,base].every(pos)&&from!==into&&count>0&&count+base<=65536);
    const a=bundles.get(from),b=bundles.get(into),g=b||a;
    assert((!from||a&&size(a)===count)&&(!into||b&&size(b)===base)&&g.lines[0]===key(e),'无效实体或数量不守恒');
    if(e.action==='BELT'||e.action==='EJECT'){
      const enter=e.action==='BELT';
      assert(from&&!into&&!base&&g.host===host&&!!g.transit!==enter,'传送带交接次序或维度错误');
      g.transit=enter;g.routed=true;report[enter?'belts':'ejections']++;
      observe?.(e,g.lines);return;
    }
    assert(!a?.transit&&!b?.transit,'传送中的物品不可参与地面合堆或跨维度移动');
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
  function forward(e){
    const m=e.motion,g=handoffs.get(m.from),k=key(e);
    assert(pos(m.from)&&g&&g.lines[0]===k&&!bundles.has(g.id)&&!byLine.has(k),'缺失或重复使用漏斗收据');
    assert.deepEqual(m,{from:m.from,into:0,count:1,base:0,host:g.host});
    assert.deepEqual(e.intake,{host:g.host,before:1,left:0,increase:1});
    handoffs.delete(m.from);
    report.hopper--;
    if(e.action==='DISPATCH'){
      const line=lines.get(k);
      line.remaining++;bind({...g,transit:true,routed:true});
      report.dispatched++;report.deviceByDimension[g.host]--;
      if(line.unit)report.device36-=line.unit;else report.unpricedDevice--;
      observe?.(e,g.lines);
    }else{
      report.delivered++;
      observe?.(e,g.lines,[part(e,1)]);
    }
  }
  function release(e,eventId){
    const g=byLine.get(key(e)),review=e.action==='REVIEW';
    if(!g){assert(review&&!Object.hasOwn(e,'parts'));return [e]}
    assert(g.lines[0]===key(e)&&(review||!!g.transit===(e.action==='BELT_FUNNEL')));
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
      if(review||n)parts.push(part(l,n));
      if(!review&&n<l.remaining)rest.push(k);
      left-=n;
    }
    if(parts.length>1)assert.deepEqual(e.parts,parts,'实体拆分凭据不符');
    else assert(!Object.hasOwn(e,'parts'));
    if(e.action==='HOPPER'&&!g.plain&&tracked===1&&g.lines.length===1)handoffs.set(eventId,g);
    if(!review&&e.intake)observe?.(e,parts.map(key),parts);
    if(e.action==='PICKUP')report.pickupByDimension[g.host]=(report.pickupByDimension[g.host]||0)+e.amount;
    if(!review&&e.action!=='PICKUP')
      report.deviceByDimension[g.host]=(report.deviceByDimension[g.host]||0)+e.amount;
    unbind(g);if(rest.length)bind({...g,lines:rest,plain:0,routed:g.routed||!!e.intake});
    return parts;
  }
  function finish(){
    report.inTransit=[...bundles.values()].filter(g=>g.transit).length;
    report.openStacks=bundles.size-report.inTransit;return report;
  }
  return {drop,move,change,release,forward,finish,report};
}
module.exports={trail,key};
