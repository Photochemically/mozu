'use strict';
// Isolated test startup script only. No identities, coordinates, NBT or persistent state.
const fs=require('node:fs'),assert=require('node:assert/strict');
const eventName='net.minecraftforge.event.entity.player.TradeWithVillagerEvent';
const token='[MOZU_QUOTE_013] ';
const ie='immersiveengineering:',em='minecraft:emerald';
const sale=['steel_scaffolding_standard','alu_scaffolding_standard','hammer','wirecutter',
  'drillhead_iron','drillhead_steel','sawblade','armor_faraday_helmet','armor_faraday_chestplate','armor_faraday_leggings','armor_faraday_boots'].map(k=>ie+k);
sale.push(...['iron_helmet','iron_chestplate','iron_leggings','iron_boots','iron_axe','iron_pickaxe','cod_bucket'].map(x=>'minecraft:'+x));
const purchase=['minecraft:iron_ingot',ie+'ingot_steel',ie+'wire_aluminum',ie+'stick_iron','silentgear:iron_rod',ie+'wire_copper',ie+'wire_electrum'];
const supplies=['coal_coke','treated_wood_horizontal','treated_wood_vertical','treated_wood_packaged'].map(k=>ie+k);
purchase.push(...supplies);
// No profession, XP or NBT in this log. A price below the floor calls for inspection, not a verdict.
function supplyCheck(row){
  if(!supplies.includes(row.first))return {};
  const [lo,hi]=row.first===ie+'coal_coke'?[8,16]:[4,6];
  if(row.base<lo || row.base>hi || row.count!==1 || row.max!==16 || Math.fround(row.multiplier)!==Math.fround(.05))
    return {supply:'other-listing'};
  const minimum=Math.ceil(row.base/2);
  return {minimum,supply:row.paid<minimum || row.base+row.special<minimum?'review':'within-bound'};
}
const bills={'create:copper_backtank':'minecraft:copper_block','create:brass_sheet':'create:brass_nugget',
  [ie+'wire_electrum']:ie+'nugget_electrum'};

function watch(event,marker,selling,buying,orders,currency){
  var o=event.getMerchantOffer();
  if(!o)return;
  var a=o.getCostA(),b=o.getCostB(),out=o.getResult();
  var first=String(a.id),second=b.isEmpty()?'':String(b.id),result=String(out.id);
  if(!((first===currency && (second===''?selling.indexOf(result)>=0:orders[result]===second))||
        (result===currency && second==='' && buying.indexOf(first)>=0)))return;
  // Only the presence of the opt-in marker is relevant. Never log the tag set or identities.
  var markerState='unknown';
  try {
    var trader=event.getAbstractVillager();
    markerState=trader.getTags().contains('expedition_bridge.field_resident')?'marked':'unmarked';
  }catch(ignored){}
  console.info(marker+JSON.stringify({channel:markerState,first:first,base:o.getBaseCostA().getCount(),paid:a.getCount(),
    second:second,extra:b.getCount(),result:result,count:out.getCount(),used:o.getUses(),max:o.getMaxUses(),
    demand:o.getDemand(),special:o.getSpecialPriceDiff(),multiplier:o.getPriceMultiplier()}));
}
function script(){
  const args=[token,sale,purchase,bills,em].map(x=>JSON.stringify(x)).join(',');
  return '// Isolated test only. Remove after inspection.\nForgeEvents.onEvent("'+eventName+'", event => {\n  ('+
    watch.toString()+')(event,'+args+');\n});\n';
}
function read(text){
  const rows=[];
  for(const line of text.split(/\r?\n/)){
    if(!line.includes(token))continue;
    const r=JSON.parse(line.slice(line.indexOf(token)+token.length));
    assert.deepEqual(Object.keys(r).sort(),['base','channel','count','demand','extra','first','max','multiplier','paid','result','second','special','used']);
    assert(['marked','unmarked','unknown'].includes(r.channel));
    const isSale=r.first===em;
    assert(isSale?(!r.second?sale.includes(r.result):Object.hasOwn(bills,r.result)&&bills[r.result]===r.second):
      r.result===em&&purchase.includes(r.first)&&!r.second);
    for(const k of ['base','paid','extra','count','used','max']){
      assert(Number.isSafeInteger(r[k])&&r[k]<=64&&r[k]>=(k==='extra'&&r.second===''?0:1),k);
    }
    assert(r.used<=r.max && Boolean(r.second)===(r.extra>0));
    const {quote,restocked,caughtUp}=require('./workshop-cost.cjs');
    assert.equal(quote(r.base,r.demand,r.special,r.multiplier),r.paid,'price differs from vanilla quote');
    // Hypotheses only. This event cannot identify earlier restocks or the next player's discount.
    const change=state=>({...state,withoutSpecial:quote(r.base,state.demand,0,r.multiplier)});
    const ordinary=restocked(r);
    rows.push({...r,...supplyCheck(r),firstSlotDelta:r.paid-r.base,remaining:r.max-r.used,ifRestocked:ordinary,
      ordinaryWithoutSpecial:change(ordinary).withoutSpecial,ifCatchUp:[1,2].map(n=>change(caughtUp(r,n)))});
  }
  assert(rows.length,'No matching completed trades');
  return rows;
}
module.exports={script,read};
if(require.main===module){
  const [mode,file,...extra]=process.argv.slice(2);
  assert(file&&!extra.length&&['--emit','--read'].includes(mode),'--emit NEW_STARTUP.js | --read latest.log');
  if(mode==='--emit'){
    assert(file.endsWith('.js'));
    fs.writeFileSync(file,script(),{flag:'wx'});
  }else console.log(JSON.stringify(read(fs.readFileSync(file,'utf8')),null,2));
}
