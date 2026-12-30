'use strict';
// Opaque ceramic flasks with a ground-glass neck and raised mineral signs.
// The front silhouette and seal are readable without relying on the colour.
const signs={
  mine:['yellow','orange',['..#..','.###.','##.##','.###.','..#..']],
  dive:['cyan','blue',['..#..','.###.','#.###','#.###','.###.']],
  ruin:['orange','red',['..#..','.#.#.','#####','#...#','#...#']],
  path:['magenta','purple',['..###','...##','..#.#','.#...','#....']]
};
function vial(mode){
  const [colour,base,glyph]=signs[mode],wool=c=>'minecraft:block/'+c+'_wool';
  const textures={cork:'minecraft:block/stripped_oak_log',foot:wool(base),body:wool(colour),
    edge:wool('light_gray'),rim:wool('gray'),ink:wool('white'),particle:'#body'};
  const elements=[];
  const add=(from,to,key,sides=['up','down','north','south','east','west'])=>{
    elements.push({from,to,faces:Object.fromEntries(sides.map(d=>[d,{texture:'#'+key}]))});
  };
  add([5,1,6],[11,3,10],'foot');
  add([3,2,5],[13,10,11],'body');
  add([4,9.5,5.5],[12,11,10.5],'foot');
  add([6,11,6],[10,14,10],'edge');
  add([5,12,5.5],[11,13,10.5],'rim');
  add([6,14,6],[10,15.5,10],'cork');
  add([4,2.5,4.85],[12,9.5,5],'foot',['north']);
  add([3.25,4,4.94],[3.75,9,5],'ink',['north']);
  for(let y=0;y<5;y++)for(let x=0;x<5;x++)if(glyph[y][x]==='#')
    add([5.5+x,7.5-y,4.76],[6.5+x,8.5-y,4.85],'ink',['north']);
  return {parent:'minecraft:block/block',textures,elements,
    display:{gui:{rotation:[12,194,0],scale:[1,1,1]},ground:{translation:[0,2,0],scale:[.55,.55,.55]}}};
}
module.exports={vial};
