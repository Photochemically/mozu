'use strict';

// BookViewScreen uses one-based page numbers. Derive them after resolving module switches.
function link(text,page) {
  return {text,color:'dark_blue',underlined:true,clickEvent:{action:'change_page',value:String(page)}};
}
function pages(guide,modules,version) {
  const contents=[...modules.flatMap(m=>m.guidePages||[]),guide.closing];
  const headings=new Map();
  const body=contents.map((page,i)=>{
    const title=page.split('\n',1)[0];
    if(!title||headings.has(title))throw Error('Missing or duplicate guide heading: '+title);
    headings.set(title,i+2);
    return {text:'',extra:[link(title,1),{text:page.slice(title.length)}]};
  });
  for(const page of body) {
    const title=page.extra[0].text;
    for(const destination of guide.related?.[title]||[]) {
      if(destination!==title && headings.has(destination))
        page.extra.push(link('\n› '+destination,headings.get(destination)));
    }
  }
  const extra=guide.shortcuts.filter(([,title])=>headings.has(title))
    .map(([label,title])=>link('\n'+label,headings.get(title)));
  const front={text:guide.intro.replace('{version}',version)};
  if(extra.length)front.extra=extra;
  return [front,...body].map(page=>JSON.stringify(page));
}
function plain(json) {
  const {text,extra=[]}=JSON.parse(json);
  return text+extra.map(row=>row.text).join('');
}
function content(json) {
  const page=JSON.parse(json);
  if(page.extra?.[0]?.clickEvent?.value==='1')page.extra=page.extra.slice(0,2);
  return plain(JSON.stringify(page));
}
module.exports={pages,plain,content};
