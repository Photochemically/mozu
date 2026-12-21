'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs');
const {check}=require('./route.cjs');
const {inspect}=require('./arrivals.cjs');

// One source must actually go through the ordered steps within the first
// interval. A reload must preserve that history without giving it out again.
function verify(a,b,c,path='BELT,SWITCH,PROCESS,EJECT,PICKUP'){
  const route=check(a,b,path),later=inspect(b,c);
  const gaps=new Set(route.gaps);
  if(later.newEvents)gaps.add('notQuietAfterReload');
  if(later.physical?.issues?.length||later.gaps.includes('review'))gaps.add('review');
  if(later.arrivals?.review)gaps.add('unresolvedReview');
  return {path,matched:route.amount,source36:route.value36,sources:route.sources,
    deliveries:route.deliveries,stable:!later.newEvents,gaps:[...gaps]};
}
if(require.main===module)try{
  const [x,y,z,path,...extra]=process.argv.slice(2);
  assert(x&&y&&z&&!extra.length,'请输入流转前、收货后、重载后三份快照和可选路径');
  const result=verify(...[x,y,z].map(p=>JSON.parse(fs.readFileSync(p,'utf8').replace(/^﻿/,''))),path);
  console.log(JSON.stringify(result));if(result.gaps.length)process.exitCode=2;
}catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'流转证据无效');process.exitCode=1}
module.exports={verify};
