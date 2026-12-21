'use strict';
const assert=require('node:assert/strict');
const rules=require('../../bridge/src/main/resources/b4/city-rewards-v1.json');
const dust36=require('../../bridge/src/main/resources/b4/exterior-v1.json').unit36['enigmaticlegacy:astral_dust'];
const prefix='expedition:city_wrappers/minecraft/chests/';
const number=(v,max=32768)=>assert(Number.isSafeInteger(v)&&v>=0&&v<=max,'无效来源计数');
const areas=['minecraft:overworld','minecraft:the_nether','minecraft:the_end'];
const amounts=['added','removed','eyesAdded','fruitAdded','bottlesRemoved','personal','gearItems',
  'childRaw36','childLimit36','childKept36','dust','keptDust'];
const fixed=['openedIn','child','observed',...amounts];
function check(r) {
  if(!Object.hasOwn(r,'sources'))return;
  const s=r.sources,b=r.building;
  assert(r.state!=='PENDING'&&s&&typeof s.observed==='boolean','尚未抽取或缺来源状态');
  assert.deepEqual(Object.keys(s).sort(),[...fixed,...(r.state==='FINAL'?['paidPersonal','paidDust']:[])].sort());
  assert(areas.includes(s.openedIn)&&(s.openedIn===r.host||r.kind==='cart'),'不可转移箱位');
  const targeted=!!b&&r.root.startsWith(prefix)&&rules.tables.includes(r.root.slice(prefix.length));
  assert(targeted?['VERIFIED','UNPROVEN'].includes(s.child):s.child==='NONE','子表与来源不符');
  for(const k of amounts)number(s[k],k.endsWith('36')?512*64*720*36:32768);
  if(!s.observed)for(const k of amounts.slice(0,5))assert.equal(s[k],0);
  assert(s.eyesAdded+s.fruitAdded<=s.added&&s.bottlesRemoved<=s.removed,'净变化矛盾');
  if(s.personal)assert(r.access==='player'&&r.root.startsWith('minecraft:chests/'),'个人机会来源不符');
  if(s.child==='VERIFIED'){
    assert(s.observed);
    const [percent,cap]=rules.families[b.family];
    assert(s.childLimit36<=Math.max(r.protected36,Math.floor(b.allowed36*percent/100)));
    assert(s.childRaw36<=r.raw36-b.asked36&&s.childKept36<=Math.min(s.childLimit36,s.childRaw36,r.planned36-b.granted36));
    assert(dust36>0&&s.dust*dust36<=s.childRaw36&&s.keptDust*dust36<=s.childKept36,'星尘估值与子表不符');
    assert(s.keptDust<=Math.min(cap,s.dust));
  } else for(const k of amounts.slice(7))assert.equal(s[k],0,'未确认子表不应产生单独的扣款');
  if(r.state==='FINAL'){
    number(s.paidPersonal,s.personal);number(s.paidDust,r.mode==='SETTLE'?s.keptDust:s.dust);
    if(s.child==='VERIFIED'){
      assert(s.paidDust*dust36<=r.paid36-b.paidBonus36,'星尘实付与普通入槽点数不符');
      const missing=(r.mode==='SETTLE'?s.keptDust:s.dust)-s.paidDust;
      const ordinaryHold=r.held36-(r.mode==='SETTLE'?b.granted36:b.asked36);
      assert(missing*dust36<=ordinaryHold-(r.paid36-b.paidBonus36),'未入槽星尘与普通预留差额不符');
    }
  }
}
function same(prev,next){
  if(prev.state!=='HELD')return;
  assert.equal(!!next.sources,!!prev.sources);
  if(prev.sources)for(const k of fixed)assert.equal(next.sources[k],prev.sources[k],'已预留来源发生改变');
}
function accessTotals(out,r,s){
  // One final site per row. Compare like-for-like sources, never infer the device or the player's identity.
  const key=[r.mode,r.access,r.host,s.openedIn,r.root].join(' ');
  const group=out.byAccess[key]??={sites:0,observed:0,added:0,removed:0,eyesAdded:0,fruitAdded:0,bottlesRemoved:0,
    gearItems:0,personal:0,paidPersonal:0,held36:0,paid36:0};
  group.sites++;
  if(s.observed)group.observed++;
  for(const k of ['added','removed','eyesAdded','fruitAdded','bottlesRemoved','gearItems','personal','paidPersonal'])group[k]+=s[k];
  group.held36+=r.held36;group.paid36+=r.paid36;
}
function summarize(rows) {
  const out={records:0,observed:0,unknown:0,held:0,legacy:0,verified:0,unproven:0,away:0,personalMissing:0,
    playerOffers:0,gearItems:0,added:0,removed:0,eyesAdded:0,fruitAdded:0,bottlesRemoved:0,byChild:{},byAccess:{},dustMissing:0,travelledByMode:{}};
  for(const r of rows) {
    if(r.state==='PENDING')continue;
    const s=r.sources;
    if(!s){out.legacy++;continue}
    if(r.state==='HELD'){out.held++;continue}
    out.records++;
    accessTotals(out,r,s);
    if(s.openedIn!==r.host){
      out.away++;
      const k=[r.mode,r.host,s.openedIn].join(' ');
      out.travelledByMode[k]=(out.travelledByMode[k]||0)+1;
    }
    if(s.observed)out.observed++;else out.unknown++;
    if(s.child==='UNPROVEN')out.unproven++;
    for(const k of ['added','removed','eyesAdded','fruitAdded','bottlesRemoved','gearItems'])out[k]+=s[k];
    out.playerOffers+=s.personal;out.personalMissing+=s.personal-s.paidPersonal-(r.parcel?.count??0);
    if(s.child!=='VERIFIED')continue;
    out.verified++;
    out.dustMissing+=(r.mode==='SETTLE'?s.keptDust:s.dust)-s.paidDust;
    const key=[r.mode,r.building.family,r.root.slice(prefix.length)].join(' ');
    const g=out.byChild[key]??={sites:0,childRaw36:0,childKept36:0,dust:0,keptDust:0,paidDust:0};
    g.sites++;for(const k of Object.keys(g).slice(1))g[k]+=s[k];
  }
  return out;
}
module.exports={check,same,summarize};
