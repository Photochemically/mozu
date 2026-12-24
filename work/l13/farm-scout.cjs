'use strict';
// Potential start chunks only. No biome, structure validity, terrain or spawn promises.
const {random}=require('./field-landmarks.cjs');
const assert=require('node:assert/strict');
const sets={farm:[65,6,373118085],village:[34,8,10387312]};
function start(seed,rx,rz,kind){
  const [spacing,separation,salt]=sets[kind],limit=spacing-separation;
  assert.ok(Number.isSafeInteger(rx)&&Number.isSafeInteger(rz));
  const mixed=BigInt(seed)+341873128712n*BigInt(rx)+132897987541n*BigInt(rz)+BigInt(salt);
  const next=random(BigInt.asIntN(64,mixed).toString(),0n);
  return [rx*spacing+next(limit),rz*spacing+next(limit)];
}
function areas(seed,conflicts=false){
  assert.equal(BigInt.asIntN(64,BigInt(seed)).toString(),seed);
  const candidates=[];
  for(let i=-12;i<=12;i++)for(let j=-12;j<=12;j++){
    const [x,z]=start(seed,i,j,'farm');
    const distance=Math.max(Math.abs(x),Math.abs(z));
    if(distance<160)continue;
    for(let u=-1;u<=1;u++)for(let v=-1;v<=1;v++){
      const [a,b]=start(seed,Math.floor(x/34)+u,Math.floor(z/34)+v,'village');
      const gap=Math.max(Math.abs(x-a),Math.abs(z-b));
      if(conflicts?gap>4:gap>12||gap<2)continue;
      const mx=Math.floor((x+a)/2),mz=Math.floor((z+b)/2);
      candidates.push({center:[16*mx+8,16*mz+8],farmChunk:[x,z],villageChunk:[a,b],gap,distance});
    }
  }
  const windows=[];
  for(const c of candidates.sort((a,b)=>a.gap-b.gap||a.distance-b.distance)){
    if(windows.some(w=>Math.max(...w.center.map((v,i)=>Math.abs(v-c.center[i])))<36*16))continue;
    windows.push(c);
    if(windows.length===8)break;
  }
  return {windows,terrainChecked:false,biomesChecked:false,runtimeAcceptancePassed:false};
}
module.exports={areas,start,sets};
if(require.main===module){
  assert.equal(process.argv.length,3,'farm-scout.cjs <signed world seed>');
  console.log(JSON.stringify(areas(process.argv[2]),null,2));
}
