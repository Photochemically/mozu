'use strict';
// Replay the Java survey from its compact pre-draw bitmap. No world reads or voxel data needed.
const assert=require('node:assert/strict');
const {reference,random}=require('./field-landmarks.cjs');

function replay(window,tier,seed,unfunded,ground){
  const {width:w,depth:d,open}=window,n=w*d;
  assert.ok([w,d,window.x,window.y,window.z].every(Number.isSafeInteger)&&w>0&&d>0&&n<=1048576);
  assert.ok(typeof open==='string'&&open.length<=4*Math.ceil(n/24));
  const bytes=Buffer.from(open,'base64');
  assert.ok(bytes.toString('base64')===open&&bytes.length<=Math.ceil(n/8)&&bytes.at(-1)!==0);
  if(n%8&&bytes.length===Math.ceil(n/8))assert.equal(bytes.at(-1)>>(n%8),0);
  const bits=Uint8Array.from({length:n},(_,i)=>(bytes[i>>3]>>(i&7))&1);
  const available=bits.reduce((s,x)=>s+x,0);
  let credit=[0,1,2,4,6,8][tier];
  assert.ok(credit);
  const pool=[];
  for(const [id,r] of reference()){
    if(!r.tier||r.tier>tier||r.cost>credit)continue;
    if(tier!==1&&(id==='grave_nino_4416'||tier<3&&['grave_mike_and_rory','grave_the_gentleman_frog'].includes(id)))continue;
    pool.push(id);
  }
  assert.ok(unfunded.every(id=>pool.includes(id)));
  const choices=pool.filter(id=>!unfunded.includes(id)).sort();
  const stride=w+1,area=(d+1)*stride,prefix=new Int32Array(area);
  function update(){
    for(let z=0;z<d;z++){
      let row=0;
      for(let x=0;x<w;x++){
        row+=bits[z*w+x];
        prefix[(z+1)*stride+x+1]=prefix[z*stride+x+1]+row;
      }
    }
  }
  function fits(x,z,u,v){
    const lo=z*stride+x,hi=lo+v*stride;
    return prefix[hi+u]-prefix[lo+u]-prefix[hi]+prefix[lo]===u*v;
  }
  // Use a difference grid to count each covered column once even when rectangles overlap.
  update();
  const diff=new Int32Array(area),seen=new Set();
  for(const id of choices){
    const [u,,v]=reference().get(id).size,k=u+','+v;
    if(seen.has(k))continue;
    seen.add(k);
    for(let z=0;z<=d-v;z++)for(let x=0;x<=w-u;x++)if(fits(x,z,u,v)){
      const a=z*stride+x,b=a+stride*v;
      diff[a]++;diff[a+u]--;diff[b]--;diff[b+u]++;
    }
  }
  let usable=0;
  for(let z=0;z<d;z++){
    let row=0;
    for(let x=0;x<w;x++){
      const p=z*stride+x;
      row+=diff[p];
      diff[p]=row+(z?diff[p-stride]:0);
      if(diff[p]>0)usable++;
    }
  }
  const rng=random(seed,0x47524156454cn);
  function plan(){
    assert.ok(Number.isSafeInteger(ground)&&ground>=available&&ground<=n);
    const chance=ground?Math.min(9000,Math.floor(usable*10000/ground)):0;
    const draws=[],plots=[];
    for(let attempt=0;attempt<3&&credit>0;attempt++){
      const roll=rng(10000),threshold=chance>>attempt;
      draws.push({roll,threshold});
      if(roll>=threshold)break;
      for(let i=choices.length;i>1;i--){
        const j=rng(i);
        [choices[j],choices[i-1]]=[choices[i-1],choices[j]];
      }
      if(attempt)update();
      let chosen=false;
      search:for(const id of choices){
        const {cost,size:[u,,v],buried}=reference().get(id);
        if(cost>credit||w<u||d<v)continue;
        const cols=w-u+1,total=cols*(d-v+1),start=rng(total);
        for(let i=0;i<total;i++){
          const index=(start+i)%total,x=index%cols,z=Math.floor(index/cols);
          if(!fits(x,z,u,v))continue;
          plots.push({id,origin:{x:window.x+x,y:window.y-buried,z:window.z+z}});
          chosen=true;
          choices.splice(choices.indexOf(id),1);credit-=cost;
          for(let row=Math.max(0,z-3);row<Math.min(d,z+v+3);row++)
            bits.fill(0,row*w+Math.max(0,x-3),row*w+Math.min(w,x+u+3));
          break search;
        }
      }
      if(!chosen)break;
    }
    return {available,usable,plots,draws,chance};
  }
  return plan();
}
module.exports={replay};
