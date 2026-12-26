'use strict';
// The second pass is for settlements only. A short original list must not
// allow a wilderness ticket to borrow even one position from the new grid.
const sparse=new Set([2,3,5,7,9,11,12,13]);
function infill(code,x,z){
  if(!sparse.has(code>>4)||!sparse.has(code&15))return 2;
  return ((code>>4)-(x&15))**2+((code&15)-(z&15))**2>64?1:0;
}
function prefix(pads,x,z,radius=8,limit=32){
  return pads.filter(p=>!infill(p,x,z)&&((p>>4)-(x&15))**2+((p&15)-(z&15))**2<=radius*radius).slice(0,limit);
}
module.exports={infill,prefix};
