'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {sampler,random}=require('../large/draw.cjs');
const {resource,resolved,results}=require('../exterior/build.cjs');
const {runPolicy}=require('../exterior/run-policy.cjs');
const rules=require(resource),output=path.join(__dirname,'projection.json');
const trials=216; // every rarity triple once per position in the saturation scenario
const repeat=(n,id)=>Array(n).fill(id);
const v='minecraft:chests/',c='expedition:city_wrappers/minecraft/chests/';
const groups={
  village:['village/village_plains_house','village/village_fisher','village/village_toolsmith','village/village_weaponsmith'],
  city_low:[[c+'village/village_plains_house',0],[c+'simple_dungeon',0],[c+'desert_pyramid',1],[c+'end_city_treasure',2]],
  city_tall:[['lostcities:chests/lostcitychest',-2],[c+'stronghold_library',-1],[c+'simple_dungeon',0],
    ...Array.from({length:10},(_,i)=>[c+['village/village_armorer','woodland_mansion','end_city_treasure'][i%3],i+1])],
  rail:repeat(4,['lostcities:chests/raildungeonchest',-3]),
  mine:repeat(7,'abandoned_mineshaft'),
  pyramid:repeat(4,'desert_pyramid'),
  stronghold:['stronghold_library','stronghold_library',...repeat(6,'stronghold_corridor'),'stronghold_crossing'],
  fortress:repeat(6,'nether_bridge'),
  bastion:['bastion_bridge','bastion_other','bastion_other','bastion_other','bastion_treasure'],
  mansion:repeat(12,'woodland_mansion'),
  ancient:[...repeat(14,'ancient_city'),...repeat(2,'ancient_city_ice_box')],
  end:repeat(8,'end_city_treasure')
};
const round=n=>+n.toFixed(3);
function calculate(experiments) {
  const model=sampler(resolved().tables);
  const ids=Object.keys(rules.unit36),index=new Map(ids.map((id,i)=>[id,i]));
  const lines=ids.map(id=>'+'+id),labels=[];
  if(experiments)for(const [id,{players,protect=0,stress=false,caps,other=caps,opener=0}] of Object.entries(experiments)){
    assert(/^[a-z0-9_]+$/.test(id)&&[1,2].includes(players));
    assert([0,1,2,3].includes(protect)&&caps.length===5&&other.length===5
      &&caps.concat(other).every(n=>Number.isSafeInteger(n)&&n>=0&&n<=864));
    assert(opener===0||protect===3&&[1,2,4].includes(opener));
    lines.push('~'+[id,players,protect,+stress,...caps,...other,opener].join(' '));
  }
  for(const [name,members] of Object.entries(groups)){
    const sites=members.map(m=>Array.isArray(m)?m:[v+m,0]);
    labels.push({name,sites});lines.push(trials+' '+sites.length);
    const drawers=sites.map(([id,floor],i)=>{
      assert.equal(require(results).rows.find(row=>row.id===id)?.scenarios.length,1,id);
      lines.push(rules.roots[id].hosts[0]+' '+id+' '+floor);
      const draw=model(id),rng=random('buildings-v1',name+' '+id,i);
      return ()=>draw(rng).map(({id,count})=>{
        assert(index.has(id)&&count>0&&count<=64,id);
        return index.get(id)+' '+count;
      }).join(' ');
    });
    for(let i=0;i<trials;i++)for(const draw of drawers)lines.push(draw());
  }
  const data=runPolicy(path.join(__dirname,'Projection.java'),lines).map(r=>JSON.parse(r));
  assert.equal(data.length,labels.length);
  const mean=n=>round(n/(trials*36));
  function pair(p){
    const f=p.forward,r=p.reverse;
    assert.equal(f.asked,r.asked);
    return {forward:mean(f.spend),reverse:mean(r.spend),maxRoll:round(Math.max(r.peak,f.peak)/36),
      orderChanges:p.changed,meanOrderGap:mean(p.sumDelta),maxOrderGap:round(p.maxDelta/36),
      protectedOver:mean(f.over),emptyAfterCut:f.wiped,reverseEmptyAfterCut:r.wiped,emptyWithoutBase:f.emptySource,adjustedBoxes:f.skipped,
      ...(f.asked?{asked:mean(f.asked),approved:mean(f.bonus),restored:f.restored,blocked:f.blocked}:{})};
  }
  const result={version:1,kind:'offline_fixed_sites_full_delivery',trials,draws:labels.reduce((a,g)=>a+g.sites.length,0)*trials,
    rows:data.map((row,i)=>({...labels[i],limit:round(row.budget/36),dynamic:round(row.dynamic/36),
      raw:mean(row.raw),single:mean(row.single),baseline:pair(row.baseline),stress:pair(row.stress),fullCarry:pair(row.full)}))};
  if(!experiments)return result;
  assert.deepEqual(result,require(output),'原始整栋对照已改变，需先复核');
  return Object.fromEntries(data.map((r,i)=>[labels[i].name,Object.fromEntries(Object.entries(experiments).map(([k,band])=>{
    const x=r.experiments[k],control=band.stress?r.stress:r.baseline;
    function impact(direction){
      const z=x[direction],delta=z.spend-control[direction].spend;
      return {...(z.verified?{verified:z.verified}:{}),...(z.fronted?{advance:mean(z.fronted),excess:mean(z.overCap),peakExcess:z.maxOver/36}:{}),issued:mean(z.issued),net:mean(delta),baseDisplaced:mean(z.issued-delta),
        paidSites:z.paidSites,firstPaid:z.firstPaid,zeroBuildings:z.zeroBuildings,emptyAfterCut:z.wiped};
    }
    return [k,{forward:impact('forward'),reverse:impact('reverse'),meanGap:mean(x.sumDelta),maxGap:round(x.maxDelta/36)}];
  }))]));
}
if(require.main===module){
  const result=calculate();
  if(process.argv[2]==='--write')fs.writeFileSync(output,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,require(output));
  console.log('draws',result.draws);
  for(const g of result.rows)console.log(g.name,g.limit,g.raw,g.single,g.baseline.forward,g.baseline.meanOrderGap,
    g.baseline.emptyAfterCut,g.stress.asked,g.stress.approved);
}
module.exports={calculate,output};
