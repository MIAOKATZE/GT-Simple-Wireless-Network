"use strict";
const byId=id=>document.getElementById(id);
const board=byId("board"), state=byId("state"), fit=byId("fit"), count=byId("count");
const exit=byId("exit"),form=document.querySelector("form"),input=byId("key");
const session="gtswn.view";
let key=location.hash.slice(1),etag="",busy=false,layout,revision=0;
history.replaceState(null,"",location.pathname);
try{if(!key)key=sessionStorage.getItem(session)||""}catch{}
function lock(message){
  revision++;
  key=etag=input.value=count.textContent="";
  layout=null;
  try{sessionStorage.removeItem(session)}catch{}
  board.replaceChildren();
  state.textContent=message;
  fit.hidden=exit.hidden=true;
  form.hidden=false;
}
function openKey(value){
  if(!/^[A-Za-z0-9_-]{43}$/.test(value)){lock("请打开完整分享链接");return}
  key=value;
  input.value="";
  form.hidden=true;
  exit.hidden=false;
  state.textContent="正在读取仪表盘…";
  refresh();
}
byId("full").onclick=async()=>{
  try{if(document.fullscreenElement)await document.exitFullscreen();else await document.documentElement.requestFullscreen()}catch{}
};
exit.onclick=()=>lock("已退出");
form.onsubmit=e=>{e.preventDefault();openKey(input.value.trim().split("#").pop())};
window.onhashchange=()=>{
  const next=location.hash.slice(1);
  history.replaceState(null,"",location.pathname);
  lock("");
  openKey(next);
};
function mode(list){
  board.classList.toggle("list",list);
  fit.textContent=list?"原布局":"列表";
}
mode(innerWidth<760);
fit.onclick=()=>mode(!board.classList.contains("list"));
const svg=(tag,props)=>{
  const el=document.createElementNS("http://www.w3.org/2000/svg",tag);
  for(const [name,value] of Object.entries(props))el.setAttribute(name,value);
  return el;
};
function instrument(c){
  const face=svg("svg",{viewBox:"0 0 120 120",class:"face"});
  const clock=c.form===8;
  function ring(r,stroke,width,dash="none"){
    const circle=svg("circle",{cx:60,cy:60,r,fill:"none",stroke,"stroke-width":width,
      "stroke-dasharray":dash,pathLength:120,transform:"rotate(-90 60 60)"});
    face.append(circle);
    return circle;
  }
  ring(55,"var(--edge)",2.6,".5 1.5");
  ring(44,"var(--edge)",.65);
  if(clock){
    ring(52,"var(--accent)",5,".6 9.4");
    if(c.seconds>=0){
      [43200,3600,60].forEach((period,i)=>{
        face.append(svg("line",{x1:60,y1:64,x2:60,y2:[35,20,14][i],stroke:["var(--text)","var(--accent)","var(--warn)"][i],
          "stroke-linecap":"round","stroke-width":[4,2.5,1.2][i],transform:"rotate("+360*c.seconds/period+" 60 60)"}));
      });
      face.append(svg("circle",{cx:60,cy:60,r:3,fill:"var(--accent)"}));
    }
  }else if(c.stock){
    ring(50,c.value==="—"?"var(--track)":"var(--accent)",3,"27 13").classList.add("orbit");
    ring(41,"var(--edge)",1,"27 13");
  }else{
    ring(50,"var(--track)",4,"1.85 .65");
    if(c.fraction>0){
      const n=Math.round(c.fraction*48);
      if(n)ring(50,"var(--accent)",4,"1.85 .65 ".repeat(n)+"0 120");
    }
  }
  return face;
}
function trend(c){
  const v=c.trend;
  const graph=svg("svg",{class:"graph",viewBox:"0 0 400 100",preserveAspectRatio:"none"});
  const lo=Math.min(...v),hi=Math.max(...v),dx=400/v.length;
  const points=v.map((n,i)=>[dx*(i+.5),lo===hi?50:96-92*(n-lo)/(hi-lo)]);
  if(c.form===5||c.form===6)for(const [x,y] of points)
    graph.append(svg("rect",{x:x-.36*dx,y,width:dx*.72,height:100-y,fill:"var(--accent)",opacity:c.form===5?.8:.29}));
  if(c.form!==5)graph.append(svg("polyline",{points:points.join(" "),fill:"none",stroke:"var(--accent)","stroke-width":2,"vector-effect":"non-scaling-stroke"}));
  return graph;
}
function color(n){return "#"+(n&0xffffff).toString(16).padStart(6,"0")}
function paint({cards,theme}){
  const x=Math.min(...cards.map(c=>c.x)),y=Math.min(...cards.map(c=>c.y));
  const w=Math.max(...cards.map(c=>c.x+c.w))-x,h=Math.max(...cards.map(c=>c.y+c.h))-y;
  document.body.dataset.theme=theme;
  board.style.aspectRatio=w+"/"+h;
  board.style.maxWidth=Math.max(65,85*w/h)+"vh";
  const current=JSON.stringify(cards.map(c=>[c.x,c.y,c.w,c.h]));
  if(current!==layout){board.replaceChildren();layout=current;if(w>36||h>28)mode(true)}
  cards.forEach((c,i)=>{
    const el=board.children[i]||document.createElement("article");
    if(!el.parentNode){
      board.append(el);
      Object.assign(el.style,{left:100*(c.x-x)/w+"%",top:100*(c.y-y)/h+"%",width:100*c.w/w+"%",height:100*c.h/h+"%"});
    }
    const signature=JSON.stringify(c);
    if(el.lastCard===signature)return;
    el.lastCard=signature;
    const box=document.createElement("section"),title=document.createElement("h2"),body=document.createElement("div");
    box.dataset.style=c.style;
    box.dataset.form=c.form;
    box.classList.toggle("cached",c.cached);
    for(const [name,value] of Object.entries({accent:color(c.accent),border:color(c.color),period:c.speed?5/c.speed+"s":"0s",
      strength:c.intensity,glow:c.glow*3+"px",cols:Math.min(8,c.columns)}))box.style.setProperty("--"+name,value);
    title.textContent=c.title+(c.cached?" · 上次读数":"");
    body.className="body";
    let lines=c.value.split(String.fromCharCode(10));
    if(c.form===3||c.form===8){
      const dial=document.createElement("div");
      dial.className="dial";
      dial.append(instrument(c));
      if(c.form===3){
        const text=document.createElement("b");
        text.textContent=lines.shift();
        dial.append(text);
        if(c.caption){
          const cap=document.createElement("small");
          cap.textContent=c.caption;
          dial.append(cap);
        }
      }
      body.append(dial);
    }
    if(lines.length){
      const values=document.createElement("div");
      values.className="values";
      for(const line of lines){
        const text=document.createElement("p");
        text.textContent=line;
        values.append(text);
      }
      body.append(values);
    }
    if(c.caption&&c.form!==3){
      const caption=document.createElement("small");
      caption.textContent=c.caption;
      body.append(caption);
    }
    if(c.detail){
      const detail=document.createElement("small");
      detail.textContent=c.detail;
      detail.className="detail";
      body.append(detail);
    }
    if(c.foot){
      const foot=document.createElement("small");
      foot.className="foot";
      foot.textContent=c.foot;
      body.append(foot);
    }
    if(c.form===2){
      const meter=document.createElement("div"),fill=document.createElement("i");
      meter.className="meter";
      fill.style.width=100*Math.max(0,c.fraction)+"%";
      meter.append(fill);
      body.append(meter);
    }
    if(c.target>0){
      const target=document.createElement("small");
      target.textContent="目标  "+c.target.toLocaleString();
      body.append(target);
    }
    if(c.trend.length>1)body.append(trend(c));
    box.append(title,body);
    el.replaceChildren(box);
  });
  count.textContent=cards.length+" 个组件";
  fit.hidden=false;
}
async function refresh(){
  if(!key||busy||document.hidden)return;
  busy=true;
  const active=revision;
  try{
    const headers={Authorization:"Bearer "+key};
    if(etag)headers["If-None-Match"]=etag;
    const r=await fetch("/api/view",{headers,cache:"no-store",credentials:"omit",redirect:"error",signal:AbortSignal.timeout(5000)});
    if(active!==revision)return;
    if(r.status===401||r.status===403){lock("密钥无效或分享已关闭");return}
    if(r.status===503){state.textContent=layout?"读数暂停 · 保留上次值":"等待读数…";return}
    if(r.status!==304){
      if(!r.ok)throw Error();
      const data=await r.json();
      if(active!==revision)return;
      paint(data);
      etag=r.headers.get("ETag");
      try{sessionStorage.setItem(session,key)}catch{}
    }
    state.textContent="已同步  "+new Date().toLocaleTimeString();
  }catch{if(active===revision)state.textContent="连接中断 · 正在重试"}
  finally{busy=false}
}
openKey(key);
setInterval(refresh,2500);
document.addEventListener("visibilitychange",refresh);
