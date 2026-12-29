'use strict';
// Orthographic software renderer for the offline turntable. +Z is the near side.
function paint(pixels,depth,width,height,parts,yaw,pitch,cy,zoom){
  pixels.fill(0);
  depth.fill(-Infinity);
  const sx=Math.cos(yaw),sz=Math.sin(yaw),cp=Math.cos(pitch),sp=Math.sin(pitch);
  const scale=Math.min(width,height)/zoom;
  const vertices=new Float64Array(24);
  function triangle(i,j,k,r,g,b){
    const x=vertices[i],y=vertices[i+1],z=vertices[i+2],
      ux=vertices[j]-x,uy=vertices[j+1]-y,uz=vertices[j+2]-z,
      vx=vertices[k]-x,vy=vertices[k+1]-y,vz=vertices[k+2]-z;
    const area=ux*vy-uy*vx;
    if(area>=-0.00001)return;
    const x0=Math.max(0,Math.ceil(x+Math.min(0,ux,vx))),x1=Math.min(width-1,Math.floor(x+Math.max(0,ux,vx)));
    const y0=Math.max(0,Math.ceil(y+Math.min(0,uy,vy))),y1=Math.min(height-1,Math.floor(y+Math.max(0,uy,vy)));
    const nx=uz*vy-uy*vz,ny=ux*vz-uz*vx,nz=-area;
    const diffuse=(nx*(-.54)+ny*(-.63)+nz*.56)/Math.hypot(nx,ny,nz);
    const shade=.69+.34*Math.max(0,diffuse)+.12*Math.pow(1-nz/Math.hypot(nx,ny,nz),3);
    r=Math.round(r*shade+3);g=Math.round(g*shade+3);b=Math.round(b*shade+6);
    for(let py=y0;py<=y1;py++)for(let px=x0;px<=x1;px++){
      const u=((px-x)*vy-(py-y)*vx)/area, v=((py-y)*ux-(px-x)*uy)/area;
      if(u<-.00001||v<-.00001||u+v>1.00001)continue;
      const index=py*width+px, d=z+u*uz+v*vz;
      if(d<depth[index])continue;
      depth[index]=d;
      const n=index*4; pixels[n]=r;pixels[n+1]=g;pixels[n+2]=b;pixels[n+3]=255;
    }
  }
  const faces=[[1,3,7,5],[4,6,2,0],[2,6,7,3],[0,1,5,4],[4,5,7,6],[0,2,3,1]];
  for(const part of parts){
    const [rgb,x,y,z,ax,ay,az,bx,by,bz,cx,cyz,cz]=part;
    for(let i=0;i<8;i++){
      const a=(i&1)?1:-1, b=(i&2)?1:-1, c=(i&4)?1:-1;
      const X=x+a*ax+b*bx+c*cx,Y=y+a*ay+b*by+c*cyz-cy,Z=z+a*az+b*bz+c*cz;
      const d=-X*sz+Z*sx;
      vertices[i*3]=width*.5+(X*sx+Z*sz)*scale;
      vertices[i*3+1]=height*.5+(d*sp-Y*cp)*scale;
      vertices[i*3+2]=d*cp+Y*sp;
    }
    for(const [a,b,c,d] of faces){
      triangle(3*a,3*b,3*c,rgb>>16,(rgb>>8)&255,rgb&255);
      triangle(3*a,3*c,3*d,rgb>>16,(rgb>>8)&255,rgb&255);
    }
  }
}
if(typeof module==='object')module.exports={paint};
