'use strict';
const $=id=>document.getElementById(id), main=document.querySelector('main');
let info,src='',folder='',kind='',items=[],cursor=0,busy=false,revision=0,active=-1,seq=0,timer,filterTimer;
const volume=x=>info.roots.find(r=>r.id===x);
const size=n=>n<1e6?(n/1e3).toFixed(0)+' KB':n<1e9?(n/1e6).toFixed(1)+' MB':(n/1e9).toFixed(2)+' GB';
function toast(s){$('toast').textContent=s;$('toast').hidden=false;clearTimeout(timer);timer=setTimeout(()=>$('toast').hidden=true,3500)}
function clearToast(){clearTimeout(timer);$('toast').hidden=true}
function login(){
  revision++;clearTimeout(filterTimer);
  hideViewer();$('shade').hidden=true;main.hidden=true;$('pair').hidden=false;
  $('pin').value='';document.body.style.overflow='';
}
async function api(path,body){
  const r=await fetch(path,body===undefined?{}:{method:'POST',headers:{'X-HomeLens':'1'},body});
  if(r.status===401){login();throw Error('请重新配对')}
  if(!r.ok)throw Error('请求失败，请检查电脑端');
  return r.json()
}
$('pairForm').onsubmit=async e=>{
  e.preventDefault();$('err').textContent='';
  try{
    const r=await fetch('/pair',{method:'POST',headers:{'X-HomeLens':'1'},body:$('pin').value});
    if(!r.ok){$('err').textContent=r.status===429?'请在一分钟后再试':'密码或配对码不正确，请核对电脑端';return}
    await start()
  }catch{$('err').textContent='无法连接，请检查家庭网络'}
};
$('logout').onclick=async()=>{try{await fetch('/logout',{method:'POST',headers:{'X-HomeLens':'1'}})}finally{login()}};
const number = n => n.toLocaleString('zh-CN');
const home = '共享文件夹';
let sort='name', query='', dirCount=0, listVersion='', pendingRefresh=false;
const searching=()=>!$('search').hidden;
const parts=()=>folder.split('\\').filter(Boolean);
const folderPath=names=>names.length?names.join('\\')+'\\':'';
if('scrollRestoration' in history)history.scrollRestoration='manual';
function locationState(y=0){
  return {files:true,src,folder,kind,sort,query,search:searching(),y}
}
function remember(){
  if(!main.hidden && active<0)history.replaceState(locationState(scrollY),'')
}
function applyState(state){
  clearTimeout(filterTimer);
  src=volume(state.src)?state.src:'';
  folder=src?state.folder||'':'';
  sort=state.sort||'name';kind=state.kind||'';query=state.query||'';
  $('search').hidden=!state.search;$('term').value=query;
  $('sort').value=sort;$('filter').value=kind;
  reset(state.y||0)
}
function enter(id,dir=''){
  remember();dismiss();
  const state={files:true,src:id,folder:dir,sort,kind:src===id?kind:''};
  if(searching())history.replaceState(state,'');else history.pushState(state,'');
  applyState(state)
}
function parentLevel(){
  if(searching()){history.back();return}
  if(!src)return;
  history.back()
}
$('up').onclick=parentLevel;
function jump(depth){
  const levels=parts().length+1-depth;
  if(levels>0)history.go(-levels)
}
function header(){
  const names=parts(), title=names.at(-1)||volume(src)?.name||home;
  $('title').textContent=title;document.title=title+' · 拾景';
  $('up').hidden=!src;$('brand').hidden=!!src;
  $('term').placeholder=src?'搜索此文件夹及子文件夹':'搜索所有共享中的文件';
  $('find').hidden=searching();
  $('filterBox').hidden=!src&&!searching();
  $('sortBox').hidden=!src||!!query;
  const nav=$('crumbs');nav.replaceChildren();nav.hidden=!src||searching();
  if(!nav.hidden){
    const trail=['共享',volume(src).name,...names];
    trail.forEach((label,i)=>{
      const here=i===trail.length-1;
      const el=document.createElement(here?'span':'button');
      el.textContent=label;
      if(here)el.setAttribute('aria-current','page');else el.onclick=()=>jump(i);
      nav.append(el)
    });
    nav.scrollLeft=nav.scrollWidth
  }
}
async function refresh(){
  const old=info, fresh=await api('/info');
  if(old&&main.hidden)return;
  info=fresh;
  $('usage').textContent='预览缓存   '+size(info.bytes)+'  /  200 GB';
  $('bar').value=info.bytes/info.limit;$('phase').textContent=info.status;
  if(!old)return;
  if(src&&!volume(src)){
    if(active>=0){pendingRefresh=true;return}
    applyState({});history.replaceState(locationState(),'');return
  }
  const changed=old.revision!==info.revision||old.busy!==info.busy||
    JSON.stringify(old.roots)!==JSON.stringify(info.roots);
  if(changed||$('count').textContent==='连接断开'){
    if(active>=0)pendingRefresh=true;else reset(scrollY)
  }
}
async function start(){
  try{
    info=null;await refresh();$('pair').hidden=true;main.hidden=false;
    applyState({});history.replaceState(locationState(),'')
  }catch(e){if($('pair').hidden){login();$('err').textContent='请确认电脑端已开启共享'}}
}
function span(cls,text){
  const e=document.createElement('span');e.className=cls;e.textContent=text;return e
}
function row(name,detail,icon,action){
  const b=document.createElement('button');b.className='entry';
  const copy=span('entryInfo','');
  copy.append(span('entryName',name),span('entryDetail',detail));
  b.append(icon,copy);b.onclick=action;
  $('wall').append(b);return b
}
const folderIcon='<svg viewBox="0 0 52 46" aria-hidden="true"><path fill="#e5a039" d="M2 11q0-5 5-5h12q2 0 4 2l3 3h19q5 0 5 5v21q0 5-5 5H7q-5 0-5-5Z"/><rect fill="#fff4d9" x="5" y="14" width="42" height="17" rx="3"/><path fill="#ffcb61" d="M2 21q0-4 4-4h40q4 0 4 4v16q0 5-5 5H7q-5 0-5-5Z"/><path fill="#ffbf4d" d="M2 32q26 3 48-8v13q0 5-5 5H7q-5 0-5-5Z"/></svg>';
function directory(x,root){
  const icon=span('folderIcon','');icon.innerHTML=folderIcon;
  const detail=x.count?number(x.count)+' 个媒体文件':info.busy?'扫描中…':'暂无媒体文件';
  const b=row(x.name,detail,icon,()=>root?enter(x.id):enter(src,folder+x.name+'\\'));
  b.classList.add('directory');
  if(root)b.append(span('presence'+(x.online?' online':''),x.online?'在线':'离线'));
  const arrow=span('arrow','');arrow.setAttribute('aria-hidden','true');b.append(arrow)
}
function fileRow(x,i){
  const thumb=span('thumb',''),img=new Image(),root=volume(x.src);
  const ext=x.name.split('.').pop().toUpperCase();
  thumb.append(span('fallback',ext));
  img.alt='';img.loading='lazy';img.decoding='async';
  img.onerror=()=>img.remove();img.src='/img/'+x.id+'/s';thumb.append(img);
  if(x.video)thumb.classList.add('withPlay');
  const meta=[x.date+' '+x.time,size(x.size),root?.online?'':'离线'].filter(Boolean).join('  ·  ');
  const b=row(x.name,meta,thumb,()=>{
    remember();
    history.pushState({...locationState(scrollY),viewer:true,index:i},'');show(i)
  });
  if(query)b.querySelector('.entryInfo').append(span('origin',[root?.name,x.dir].filter(Boolean).join(' / ')))
}
let targetY=0;
function restoreScroll(){
  if(targetY>0){
    window.scrollTo(0,targetY);
    if(scrollY+1>=targetY||cursor<0)targetY=0
  }
}
function reset(y=0){
  revision++;cursor=0;items=[];busy=false;dirCount=0;listVersion='';targetY=y;pendingRefresh=false;
  $('wall').replaceChildren();$('more').textContent='';$('count').textContent='';
  header();window.scrollTo(0,0);
  if(!src&&!query){
    cursor=-1;
    for(const r of info.roots)directory(r,true);
    $('count').textContent=number(info.roots.length)+' 个共享  ·  '+number(info.total)+' 个媒体文件';
    $('more').textContent=info.roots.length?'':'还没有共享文件夹\n请在电脑端添加照片或视频所在的文件夹';
    restoreScroll();return
  }
  load()
}
async function load(){
  if(busy||cursor<0||main.hidden)return;
  const ver=revision;busy=true;$('more').textContent='正在读取…';
  try{
    const r=await api((query?'/items?':'/browse?')+new URLSearchParams({src,folder,kind,sort,start:cursor,q:query}));
    if(ver!==revision)return;
    if(listVersion&&r.revision!==listVersion){
      if(active>=0){pendingRefresh=true;cursor=-1;return}
      reset(scrollY);return
    }
    listVersion=r.revision;cursor=r.next;
    for(const d of r.folders||[]){directory(d,false);dirCount++}
    for(const x of r.items){fileRow(x,items.length);items.push(x)}
    const shown=number(items.length)+(cursor>=0?'+':'');
    $('count').textContent=query?'搜索结果 · '+shown+' 项':
      number(r.dirCount)+' 个文件夹 · '+number(r.fileCount)+' 个文件';
    $('more').textContent=cursor>=0?'继续下滑加载':items.length||dirCount?'':query||kind?'没有匹配的文件':
      info.busy?'电脑正在扫描，请稍候…':volume(src)?.online?'此文件夹暂无照片或视频':'硬盘离线，暂无可用的索引';
    restoreScroll();
    if(cursor>=0&&(targetY>0||document.body.scrollHeight<innerHeight+scrollY+400))
      requestAnimationFrame(()=>{if(ver===revision)load()})
  }catch{if(ver===revision)$('more').textContent='读取失败，点此重试'}
  finally{
    if(ver===revision){
      busy=false;
      if(active>=0&&!isVideo()){
        $('next').disabled=active===items.length-1;
        $('pos').textContent=(active+1)+' / '+items.length+(cursor>=0?'+':'');
        renderStrip()
      }
    }
  }
}
$('more').onclick=()=>cursor<0?refresh().catch(()=>toast('请检查电脑连接')):load();
window.addEventListener('scroll',()=>{if(active<0&&innerHeight+scrollY>document.body.scrollHeight-700)load()},{passive:true});
$('sort').onchange=()=>{sort=$('sort').value;reset();remember()};
$('filter').onchange=()=>{kind=$('filter').value;reset();remember()};
$('find').onclick=()=>{
  remember();$('search').hidden=false;
  history.pushState(locationState(scrollY),'');header();$('term').focus()
};
$('term').oninput=()=>{
  clearTimeout(filterTimer);
  filterTimer=setTimeout(()=>{query=$('term').value.trim();reset();remember()},240)
};
$('cancel').onclick=()=>{clearTimeout(filterTimer);history.back()};
function dismiss(){$('shade').hidden=true;document.body.style.overflow=''}
$('done').onclick=dismiss;$('shade').onclick=e=>{if(e.target===$('shade'))dismiss()};
$('drive').onclick=async()=>{
  try{await refresh()}catch{toast('连接已断开');return}
  $('selector').textContent='电脑连接';
  $('vols').replaceChildren();
  for(const r of info.roots){
    const b=document.createElement('div'),s=span('',r.name),t=document.createElement('small');
    b.className='disk';t.textContent=r.online?'● 在线':'离线';
    if(r.online)t.className='on';
    b.append(s,t);$('vols').append(b)
  }
  document.body.style.overflow='hidden';$('shade').hidden=false
};

const pic=$('picture'),player=$('player'),full=$('full'),stage=$('stage'),viewer=$('viewer'),seek=$('seek');
let zoom=1,dx=0,dy=0,gesture,clickAt=0,preloads=[],hideTimer,tapTimer,hintTimer,conversion,compat=false,scrubbing=false;
// Keep the active gallery position independent from the same-directory playback queue.
let currentItem=null,episodes=[],episode=-1,queuePending=false;
const isVideo=()=>!!currentItem?.video;
// Automatic framing is per clip. An explicit choice lasts for this playlist.
let preferredWide=null,clipWide=false,quarterTurn=0;
const rotationButton=$('rotateScreen');
function frameVideo(){
  if(!isVideo()||viewer.hidden)return;
  const physicalWide=innerWidth>innerHeight;
  const touch=navigator.maxTouchPoints>0||matchMedia('(pointer:coarse)').matches;
  const wide=preferredWide??(physicalWide||(touch&&clipWide));
  const turn=wide===physicalWide?0:wide?1:-1;
  if(turn!==quarterTurn&&gesture)endSeek(false);
  quarterTurn=turn;
  viewer.style.setProperty('--turn',(turn*90)+'deg');
  viewer.classList.toggle('turned',turn!==0);
  viewer.classList.toggle('wide',wide);
  viewer.classList.toggle('narrow',(turn?innerHeight:innerWidth)<380);
  const label=wide?'竖屏':'横屏';
  rotationButton.querySelector('span').textContent=label;
  rotationButton.setAttribute('aria-label','切换到'+label);
}
function videoDimensions(){
  if(!isVideo()||!player.videoWidth||!player.videoHeight)return;
  clipWide=player.videoWidth>player.videoHeight;
  frameVideo()
}
function resetFrame(){
  preferredWide=null;clipWide=false;quarterTurn=0;
  viewer.classList.remove('turned','wide','narrow');
  rotationButton.hidden=true;
  if($('toast').parentNode===viewer)document.body.append($('toast'))
}
rotationButton.onclick=()=>{
  preferredWide=!viewer.classList.contains('wide');
  clearTimeout(tapTimer);clickAt=0;frameVideo();chromeVisible()
};
player.addEventListener('loadedmetadata',videoDimensions);
player.addEventListener('resize',videoDimensions);
window.addEventListener('resize',frameVideo);
let continuous=!document.cookie.split('; ').includes('HomeLensAutoplay=off');
function setContinuous(value){
  continuous=value;
  $('continuous').setAttribute('aria-checked',String(value))
}
setContinuous(continuous);
$('continuous').onclick=()=>{
  setContinuous(!continuous);
  document.cookie='HomeLensAutoplay='+(continuous?'on':'off')+'; Path=/; Max-Age=31536000; SameSite=Strict'
};
function queueState(){
  $('queueButton').disabled=queuePending;
  $('prevEpisode').disabled=episode<=0;
  $('nextEpisode').disabled=episode<0||episode+1>=episodes.length;
  $('pos').hidden=episode<0;
  $('pos').textContent=episode<0?'':(episode+1)+' / '+episodes.length;
  $('subtitle').textContent=(currentItem.dir||'').split('\\').pop()||volume(currentItem.src)?.name||'视频'
}
async function loadQueue(){
  const ticket=seq,x=currentItem;
  queuePending=true;episodes=[];episode=-1;queueState();
  try{
    const list=await api('/episodes/'+x.id);
    if(ticket!==seq)return;
    const index=list.findIndex(row=>row.id===x.id);
    if(index<0)throw Error('视频已移出目录');
    list[index]=x;episodes=list;episode=index;
  }catch{if(seq===ticket)toast('选集读取失败，点击选集可重试')}
  finally{
    if(seq===ticket){
      queuePending=false;queueState();
      if(continuous&&player.ended&&episode>=0&&episode<episodes.length-1)goEpisode(episode+1)
    }
  }
}
function goEpisode(index){
  if(!isVideo()||index<0||index>=episodes.length)return;
  closePanel();
  if(index===episode)return;
  episode=index;
  show(active,episodes[index])
}
function step(delta){
  if(isVideo())goEpisode(episode+delta);
  else show(active+delta)
}
$('prevEpisode').onclick=()=>step(-1);
$('nextEpisode').onclick=()=>step(1);
function drawEpisodes(first,last){
  const list=$('episodeList'),content=document.createDocumentFragment();
  function more(text,run){
    const btn=document.createElement('button');btn.className='moreEpisodes';
    btn.textContent=text;btn.onclick=run;content.append(btn)
  }
  if(first>0)more('查看前面的集数',()=>drawEpisodes(Math.max(0,first-40),first));
  for(let i=first;i<last;i++){
    const x=episodes[i],b=document.createElement('button'),cover=document.createElement('span'),img=new Image();
    const info=document.createElement('span'),title=document.createElement('b'),desc=document.createElement('small');
    b.className='episodeRow';b.setAttribute('aria-current',String(i===episode));
    cover.className='cover';img.loading='lazy';img.alt='';img.src='/img/'+x.id+'/s';img.onerror=()=>img.remove();
    cover.append(img);info.className='epBody';title.textContent=x.name.replace(/\.[^.]+$/,'');
    desc.textContent=(i===episode?'当前播放  ·  ':'')+x.name.split('.').pop().toUpperCase()+'  ·  '+size(x.size);
    info.append(title,desc);b.append(cover,info);b.onclick=()=>goEpisode(i);
    content.append(b)
  }
  if(last<episodes.length)more('查看后面的集数',()=>drawEpisodes(last,Math.min(episodes.length,last+40)));
  list.replaceChildren(content);
  const current=list.querySelector('[aria-current=true]');
  list.scrollTop=current?current.offsetTop-list.offsetTop-(list.clientHeight-current.offsetHeight)/2:0
}
$('queueButton').onclick=async()=>{
  if(episode<0)await loadQueue();
  if(!isVideo()||episode<0)return;
  panel('选集 · '+episodes.length,[],false,true);
  const first=Math.max(0,Math.min(episode-18,episodes.length-40));
  drawEpisodes(first,Math.min(first+40,episodes.length))
};
function chromeVisible(visible=true){
  clearTimeout(hideTimer);
  viewer.classList.toggle('immersive',!visible);
  if(visible&&isVideo()&&!player.paused&&$('panel').hidden&&!scrubbing)
    hideTimer=setTimeout(()=>chromeVisible(false),3200)
}
function transform(z,x,y){
  zoom=Math.max(1,Math.min(6,z));
  const ratio=pic.naturalWidth/Math.max(1,pic.naturalHeight);
  const w=stage.clientWidth,h=stage.clientHeight;
  const a=Math.max(0,(Math.min(w,h*ratio)*zoom-w)/2),b=Math.max(0,(Math.min(h,w/ratio)*zoom-h)/2);
  dx=Math.min(a,Math.max(-a,x));dy=Math.min(b,Math.max(-b,y));
  pic.style.transform='translate('+dx+'px,'+dy+'px) scale('+zoom+')'
}
function hint(s,delay=0){
  clearTimeout(hintTimer);$('hint').hidden=true;
  if(!s)return;
  const showHint=()=>{$('hint').textContent=s;$('hint').hidden=false};
  if(delay)hintTimer=setTimeout(showHint,delay);else showHint()
}
function renderStrip(){
  const strip=$('strip');
  const start=Math.max(0,active-10),end=Math.min(items.length,active+11);
  const frag=document.createDocumentFragment();
  let current;
  for(let i=start;i<end;i++){
    const x=items[i],btn=document.createElement('button'),thumb=new Image();
    btn.setAttribute('aria-label','切换到 '+x.name);
    if(i===active){current=btn;btn.setAttribute('aria-current','true')}
    if(x.video)btn.className='clip';
    thumb.alt='';thumb.src='/img/'+x.id+'/s';thumb.onerror=()=>thumb.remove();
    btn.append(thumb);btn.onclick=()=>{if(i!==active)show(i)};frag.append(btn)
  }
  strip.replaceChildren(frag);
  if(current)strip.scrollLeft=current.offsetLeft-strip.offsetLeft-(strip.clientWidth-current.offsetWidth)/2
}
function closePanel(){$('panel').hidden=true;$('episodeList').replaceChildren();chromeVisible()}
function panel(title,options=[],details=false,playlist=false){
  $('continuous').hidden=$('episodeList').hidden=!playlist;
  $('drawer').classList.toggle('playlist',playlist);
  $('panel').classList.toggle('playlist-open',playlist);
  $('details').hidden=!details;$('sheetTitle').textContent=title;$('options').replaceChildren();
  for(const [label,action,selected] of options){
    let btn=document.createElement('button');btn.textContent=label;
    if(selected)btn.className='selected';
    btn.onclick=()=>{closePanel();action()};$('options').append(btn)
  }
  $('panel').hidden=false;chromeVisible()
}
$('closeSheet').onclick=closePanel;$('panel').onclick=e=>{if(e.target===$('panel'))closePanel()};
function showDetails(){
  const x=currentItem,disk=volume(x.src);
  $('file').textContent=x.name;
  $('meta').textContent=x.name.split('.').pop().toUpperCase()+'  ·  '+size(x.size)+(x.video&&Number.isFinite(player.duration)?'  ·  '+clock(player.duration):'');
  $('mount').textContent=(disk?.name||'')+(disk?.online?'   ·   在线':'   ·   离线');
  $('path').textContent=x.dir||'根目录';$('modified').textContent=x.date+'   '+x.time;
  panel('文件详情',[],true)
}
$('about').onclick=showDetails;
$('headings').onclick=()=>{if(isVideo())showDetails()};
let tsLibrary,disposeOriginal=null;
function loadTsLibrary(){
  if(!tsLibrary)tsLibrary=new Promise((resolve,reject)=>{
    const script=document.createElement('script');
    script.src='/hls.min.js';
    script.onload=()=>resolve(window.Hls);
    script.onerror=()=>{tsLibrary=null;reject(Error('播放器加载失败'))};
    document.head.append(script)
  });
  return tsLibrary
}
function releaseOriginal(){
  if(disposeOriginal){const end=disposeOriginal;disposeOriginal=null;end()}
}
function clearPlayer(){
  releaseOriginal();
  gesture=null;$('scrub').hidden=true;
  clearToast();player.onerror=null;player.pause();player.removeAttribute('src');
  player.removeAttribute('poster');player.load();player.hidden=true;compat=false;scrubbing=false
}
function hideViewer(){
  resetFrame();
  episodes=[];episode=-1;currentItem=null;$('episodeList').replaceChildren();
  seq++;active=-1;clearPlayer();clearTimeout(tapTimer);clearTimeout(hideTimer);hint('');
  pic.onload=pic.onerror=null;pic.removeAttribute('src');$('strip').replaceChildren();$('ambience').style.backgroundImage='';
  preloads=[];$('panel').hidden=true;viewer.hidden=true;document.body.style.overflow='';
  document.querySelector('meta[name=theme-color]').content='#f8f9f6'
}
function back(){if(history.state?.viewer)history.back();else hideViewer()}
window.onpopstate=e=>{
  const wasViewing=active>=0;
  hideViewer();dismiss();
  if(main.hidden)return;
  const state=e.state?.files?e.state:{};
  if(wasViewing&&!state.viewer&&!pendingRefresh){restoreScroll();return}
  if(state.viewer&&items[state.index]&&state.src===src&&state.folder===folder){
    show(state.index);return
  }
  applyState(state)
};
window.galleryBack=()=>{
  if(!$('shade').hidden)dismiss();else if(!$('panel').hidden)closePanel();
  else if(active>=0)back();else if(searching()||src)parentLevel();else return false;
  return true
};
$('back').onclick=back;$('prev').onclick=()=>show(active-1);$('next').onclick=()=>show(active+1);
function show(i,queued=null){
  if(i<0||i>=items.length)return;
  if(!queued)resetFrame();
  const keepFit=!!queued&&viewer.classList.contains('fill');
  clearTimeout(filterTimer);clearTimeout(tapTimer);clearPlayer();active=i;clickAt=0;gesture=null;
  const ticket=++seq,x=queued||items[i],disk=volume(x.src),online=disk?.online;
  currentItem=x;
  const offline='请接回「'+(disk?.name||'原硬盘')+'」';
  if(i>=items.length-4&&cursor>=0)load();
  viewer.hidden=false;viewer.className=x.video?'movie':'';document.body.style.overflow='hidden';
  if(x.video){
    rotationButton.hidden=false;
    viewer.append($('toast'));
    frameVideo()
  }
  $('photos').hidden=x.video;$('transport').hidden=!x.video;$('panel').hidden=true;
  $('about').hidden=x.video;$('queueButton').hidden=!x.video;$('pos').hidden=false;
  document.querySelector('meta[name=theme-color]').content='#0c0e10';
  $('ambience').style.backgroundImage='url(/img/'+x.id+'/s)';
  $('prev').disabled=i===0;$('next').disabled=i===items.length-1;
  const [year,month,day]=x.date.split('-');
  $('headline').textContent=x.video?x.name.replace(/\.[^.]+$/,''):year+'年'+Number(month)+'月'+Number(day)+'日';
  $('pos').textContent=(i+1)+' / '+items.length+(cursor>=0?'+':'');
  $('subtitle').textContent=(x.video?x.date.replace(/-/g,'.')+'  ': '')+x.time+(online?'':'  ·  离线');
  pic.hidden=x.video;pic.onload=pic.onerror=null;pic.removeAttribute('src');transform(1,0,0);hint('');chromeVisible();
  if(!x.video){
    let orig=false;
    const native=/\.(jpe?g|jfif|webp|gif|bmp|png)$/i.test(x.name);
    const preview='/img/'+x.id+'/l';
    function loadPhoto(){
      transform(1,0,0);hint(orig?(native?'正在读取原图…':'电脑正在生成高清图…'):'正在读取预览…',350);
      $('quality').textContent=orig?'返回预览':(native?'查看原图':'查看高清图');
      $('originalSize').textContent=orig||!native?'':size(x.size);
      $('originalSize').hidden=orig||!native;
      pic.onload=()=>{if(seq===ticket)hint('')};
      pic.onerror=()=>{
        if(seq!==ticket)return;
        if(orig){orig=false;loadPhoto();toast('手机无法显示此格式或原盘已断开');return}
        hint(online?'暂无预览，请检查图片格式或硬盘连接':'预览已清理，'+offline)
      };
      pic.src=orig?(native?'/file/':'/detail/')+x.id:preview
    }
    full.onclick=()=>{if(!online&&!orig){toast(offline);return}orig=!orig;loadPhoto()};
    loadPhoto();renderStrip();
    preloads=[items[i-1],items[i+1]].filter(a=>a&&!a.video&&a.cached).map(a=>{let img=new Image();img.src='/img/'+a.id+'/l';return img});
    return
  }
  preloads=[];$('strip').replaceChildren();$('source').textContent='原视频';conversion=null;
  setFit(keepFit);
  if(queued)queueState();else loadQueue();
  const ts=/\.(?:ts|m2ts|mts)$/i.test(x.name);
  let sourceNo=0,startedLive=false,liveFailed=false,forced=false,regenerated=false;
  const valid=()=>seq===ticket&&active>=0;
  const job='/convert/'+x.id;
  async function originalTs(position=0){
    const turn=++sourceNo;
    releaseOriginal();
    let hls,timeout,failed=false;
    const here=()=>valid()&&turn===sourceNo&&!failed;
    const clear=()=>clearTimeout(timeout);
    function fail(){
      if(!here())return;
      failed=true;
      const resume=player.currentTime||position;
      releaseOriginal();
      player.pause();player.removeAttribute('src');player.load();
      if(x.converted)play(true,true,'',resume);
      else convert('auto',resume);
      toast('当前视频无法原画直放，已切换到兼容模式')
    }
    function guard(){
      clear();
      timeout=setTimeout(()=>{if(here()&&player.readyState<2)fail()},20000)
    }
    function startPlay(){
      if(!here())return;
      player.playbackRate=rate;
      player.play().catch(e=>{
        if(!here())return;
        if(e.name==='NotAllowedError')toast('请轻点播放继续');
        else if(e.name!=='AbortError')fail()
      })
    }
    player.onerror=null;player.pause();player.removeAttribute('src');player.load();
    compat=false;pic.hidden=true;player.hidden=false;$('source').textContent='原视频';
    hint('正在读取 TS 原视频…',350);updatePlay();updateTime();
    player.addEventListener('canplay',clear);
    player.addEventListener('waiting',guard);
    player.addEventListener('error',fail);
    disposeOriginal=()=>{
      failed=true;clear();
      player.removeEventListener('canplay',clear);
      player.removeEventListener('waiting',guard);
      player.removeEventListener('error',fail);
      hls?.destroy()
    };
    guard();
    try{
      const Hls=await loadTsLibrary();
      if(!here())return;
      if(!Hls?.isSupported()){
        if(!player.canPlayType('video/mp2t'))return fail();
        player.src='/file/'+x.id;
        if(position>0)player.currentTime=position;
        startPlay();return
      }
      hls=new Hls({enableWorker:false,startPosition:position,maxBufferLength:30,
        backBufferLength:20,maxBufferSize:32*1024*1024,manifestLoadingMaxRetry:0});
      hls.on(Hls.Events.ERROR,(_,err)=>{if(err.fatal)fail()});
      hls.on(Hls.Events.MANIFEST_PARSED,()=>{guard();startPlay()});
      hls.attachMedia(player);
      hls.loadSource('/ts/'+x.id+'.m3u8')
    }catch{fail()}
  }
  function play(compatible,autoplay=!!queued,stream='',resume=0){
    if(ts&&!compatible){originalTs(resume);return}
    releaseOriginal();
    const turn=++sourceNo;
    pic.hidden=true;player.hidden=false;hint('');compat=compatible;
    $('source').textContent=stream?'边转边播':compat?'兼容版':'原视频';
    player.onerror=()=>{
      if(!valid()||turn!==sourceNo)return;
      chromeVisible();
      if(stream){
        liveFailed=true;
        hint('兼容视频准备中，完成后自动播放');
        return
      }
      if(compatible&&online&&ts&&!forced){
        const copy=x.remux;
        x.converted=false;
        // A cached remux may use a video profile the phone cannot decode.
        if(copy||!regenerated){
          regenerated=true;
          convert(copy?'full':'auto');
          return
        }
      }
      if(compatible&&online&&!ts){x.converted=false;play(false);return}
      hint(!online?offline+'后播放':ts?'此视频无法播放，请检查源文件或重试':'无法直接播放，点「原视频」生成兼容版')
    };
    player.src=stream?'/watch/'+x.id+'?type='+stream:(compat?'/play/':'/file/')+x.id;
    player.playbackRate=rate;
    if(resume>0)player.currentTime=resume;
    updateTime();updatePlay();
    if(autoplay)player.play().catch(e=>{
      if(valid()&&turn===sourceNo&&e.name==='NotAllowedError')toast('请轻点播放继续')
    })
  }
  async function convert(mode='manual',position=0){
    if(conversion||!valid())return;
    const automatic=mode!=='manual',run=conversion={},url=job+'?mode='+mode;
    if(mode==='full')forced=true;
    startedLive=false;liveFailed=false;
    $('source').textContent='准备中';
    if(automatic){
      player.hidden=false;pic.hidden=true;player.onerror=null;
      hint(mode==='full'?'正在切换为 H.264，完成后自动播放':'正在准备兼容视频…');
      updatePlay();updateTime()
    }else toast('正在生成兼容版，可以继续浏览');
    try{
      let result=await api(url,'');
      while(valid()&&(result.state==='busy'||result.state==='waiting')){
        const waiting=result.state==='waiting';
        if(!startedLive){
          $('source').textContent=waiting?'等待中':'转换中';
          if(automatic)hint(waiting?'电脑正在处理其他视频，稍后自动播放':'正在准备兼容视频…')
        }
        if(result.streaming&&automatic&&!startedLive&&!position){
          startedLive=true;play(true,true,result.type)
        }
        await new Promise(ok=>setTimeout(ok,waiting?1800:startedLive?1500:650));
        if(!valid())return;
        result=await api(url,waiting?'':undefined)
      }
      if(!valid())return;
      if(result.state!=='ready')throw Error(result.state==='idle'?'缓存已清理，请重试':result.state);
      x.converted=true;x.remux=result.type==='copy';
      const continuing=(startedLive&&!liveFailed)||(!automatic&&!!disposeOriginal);
      const resume=continuing?player.currentTime:position;
      const keepPlaying=continuing?!player.paused:automatic||!!queued;
      conversion=null;
      play(true,keepPlaying,'',resume);
      if(!automatic)toast('兼容版已就绪')
    }catch(e){
      if(!valid())return;
      const msg=e instanceof TypeError?'连接失败，请检查网络':e.message;
      if(automatic){
        player.onerror=null;player.pause();player.removeAttribute('src');player.load();
        pic.hidden=false;pic.src=player.poster;player.hidden=true;
        hint(msg+'，点播放重试');$('source').textContent='重试';chromeVisible()
      }else{toast(msg);$('source').textContent='原视频'}
    }finally{if(conversion===run)conversion=null}
  }
  $('source').onclick=()=>{
    if(conversion){toast(startedLive?'正在边转边播，完成后可自由拖动':'正在处理，准备好后自动切换');return}
    if(ts&&online&&player.hidden){convert(forced?'full':'auto');return}
    const rows=[['原视频',()=>{if(!online)toast(offline);else if(compat)play(false,true,'',player.currentTime)},!compat],
      [x.converted?'兼容版':'生成兼容版 · H.264',()=>{if(x.converted){if(!compat)play(true,true,'',player.currentTime)}else if(online)convert('manual',player.currentTime);else toast(offline)},compat]];
    rows.push(['查看文件详情',showDetails,false]);panel('播放版本',rows)
  };
  player.poster='/img/'+x.id+'/l';player.defaultPlaybackRate=rate;
  if(ts&&online&&/\.ts$/i.test(x.name)){
    originalTs();return
  }else if(!online&&!x.converted){
    pic.hidden=false;pic.src=player.poster;hint(offline+'后播放');$('source').textContent='离线';updatePlay();updateTime()
  }else if(ts&&!x.converted){
    convert('auto');return
  }else play(x.converted,ts||!!queued);
  if(!x.converted)api(job).then(r=>{
    if(!valid()||conversion||compat)return;
    if(r.state==='ready'){x.converted=true;if(player.paused)play(true)}
    if(r.state==='busy')convert()
  }).catch(()=>{})
}

function clock(seconds){
  if(!Number.isFinite(seconds))return '--:--';
  const n=Math.max(0,Math.floor(seconds)),pad=k=>String(k).padStart(2,'0');
  return (n>=3600?Math.floor(n/3600)+':':'')+pad(Math.floor(n%3600/60))+':'+pad(n%60)
}
function updateTime(){
  if(!isVideo())return;
  let d=player.duration,t=player.currentTime;
  if(!scrubbing)seek.value=d>0?t/d*1000:0;
  seek.style.setProperty('--at',seek.value/10+'%');
  $('elapsed').textContent=clock(scrubbing&&d>0?seek.value*d/1000:t);
  $('duration').textContent=clock(d)
}
function updatePlay(){
  const paused=player.paused||player.ended;
  $('playShape').setAttribute('d',paused?'M7 4.5 20 12 7 19.5Z':'M6 5h3v14H6zM15 5h3v14h-3z');
  $('play').setAttribute('aria-label',paused?'播放':'暂停');
  if(!gesture?.seeking&&!viewer.classList.contains('immersive'))chromeVisible()
}
function togglePlay(){
  if(conversion&&!player.hasAttribute('src')){toast('正在准备兼容视频，就绪后会自动播放');return}
  if(player.hidden||player.error){$('source').click();return}
  if(player.paused)player.play().catch(()=>{if(!player.hidden)toast('无法播放，请尝试兼容版')});else player.pause()
}
$('play').onclick=togglePlay;
player.onplay=player.onpause=updatePlay;
player.onended=()=>{
  updatePlay();
  if(!isVideo()||!player.ended||episode<0||!continuous)return;
  if(episode+1<episodes.length)goEpisode(episode+1);
  else if(episodes.length>1)toast('已播完本文件夹的最后一集')
};
player.onloadedmetadata=player.ondurationchange=player.ontimeupdate=updateTime;
player.onwaiting=()=>{if(!player.paused&&!player.hidden)hint('正在缓冲…',500)};
player.onplaying=()=>{if(!player.hidden)hint('')};
seek.oninput=()=>{scrubbing=true;clearTimeout(hideTimer);updateTime()};
seek.onchange=()=>{
  scrubbing=false;
  if(Number.isFinite(player.duration))player.currentTime=seek.value*player.duration/1000;
  updateTime();chromeVisible()
};
seek.onpointerdown=()=>{scrubbing=true;clearTimeout(hideTimer)};
seek.onpointerup=seek.onpointercancel=()=>{scrubbing=false;chromeVisible()};
function skip(n){
  if(Number.isFinite(player.duration))player.currentTime=Math.min(player.duration,Math.max(0,player.currentTime+n));
  chromeVisible()
}
$('rewind').onclick=()=>skip(-10);$('forward').onclick=()=>skip(10);
$('sound').onclick=()=>{
  player.muted=!player.muted;$('sound').setAttribute('aria-label',player.muted?'开启声音':'静音');
  $('wave').setAttribute('d',player.muted?'M16 9l6 6m0-6-6 6':'M15.5 8.5q3 3.5 0 7M18.5 5q6.5 7 0 14');chromeVisible()
};
let rate=1;
const rateLabel=v=>(Number.isInteger(v)?v.toFixed(1):v)+'×';
$('rate').onclick=()=>panel('播放速度',[0.5,0.75,1,1.25,1.5,2].map(v=>[rateLabel(v),()=>{
  player.playbackRate=rate=v;$('rate').textContent=rateLabel(v)
},rate===v]));
function setFit(filled){
  viewer.classList.toggle('fill',filled);
  $('expand').setAttribute('aria-label',filled?'适应屏幕':'填满屏幕');
  $('expand').querySelector('path').setAttribute('d',filled?'M9 4v5H4m16 0h-5V4M4 15h5v5m6 0v-5h5':'M4 9V4h5m6 0h5v5m0 6v5h-5m-6 0H4v-5');
}
$('expand').onclick=()=>{
  const filled=!viewer.classList.contains('fill');
  setFit(filled);toast(filled?'填满屏幕':'适应屏幕');chromeVisible()
};
function tap(x,y){
  if(active<0)return;
  const now=Date.now();
  clearTimeout(tapTimer);
  if(now-clickAt<285){
    if(isVideo())togglePlay();
    else {
      const box=stage.getBoundingClientRect();
      if(zoom>1)transform(1,0,0);
      else transform(2.5,(box.left+box.width/2-x)*1.5,(box.top+box.height/2-y)*1.5)
    }
    clickAt=0;return
  }
  clickAt=now;
  tapTimer=setTimeout(()=>{chromeVisible(viewer.classList.contains('immersive'))},285)
}
const dist=t=>Math.hypot(t[0].clientX-t[1].clientX,t[0].clientY-t[1].clientY);
let avoidClick=0;
function previewSeek(g,x,y){
  if(g.blocked||player.hidden||player.error||!Number.isFinite(player.duration)||player.duration<=0)return;
  // Touch coordinates are reported in screen space even for a rotated video.
  const a=quarterTurn?quarterTurn*(y-g.y):x-g.x;
  const b=quarterTurn?-quarterTurn*(x-g.x):y-g.y;
  if(!g.seeking){
    if(Math.max(Math.abs(a),Math.abs(b))<13)return;
    if(Math.abs(a)<Math.abs(b)*1.35){g.blocked=true;return}
    g.seeking=true;g.resume=!player.paused;g.base=player.currentTime;
    clearTimeout(hideTimer);clearTimeout(tapTimer);clickAt=0;
    if(g.resume)player.pause();
    hint('');$('scrub').hidden=false
  }
  const d=player.duration,span=Math.min(d,Math.max(30,Math.min(180,d*.2)));
  const fraction=Math.min(1,Math.abs(a)/stage.clientWidth);
  const delta=Math.sign(a)*span*fraction*(.55+.45*fraction);
  g.target=Math.max(0,Math.min(d-.001,g.base+delta));
  const diff=g.target-g.base;
  $('offset').textContent=(diff<0?'快退  −':'快进  +')+clock(Math.round(Math.abs(diff)));
  $('targetTime').textContent=clock(g.target);$('totalTime').textContent='  /  '+clock(d);
  $('played').style.width=(100*g.target/d)+'%'
}
function endSeek(commit){
  const g=gesture;gesture=null;avoidClick=Date.now()+500;
  if(!g?.seeking)return;
  $('scrub').hidden=true;
  if(commit&&Number.isFinite(g.target))player.currentTime=g.target;
  updateTime();
  if(g.resume)player.play().catch(()=>{if(isVideo())chromeVisible()});
  if(!viewer.classList.contains('immersive'))chromeVisible()
}
stage.addEventListener('touchcancel',()=>endSeek(false),{passive:true});
stage.addEventListener('touchstart',e=>{
  let t=e.touches;
  if(isVideo()&&t.length>1){endSeek(false);return}
  gesture={x:t[0].clientX,y:t[0].clientY,dx,dy,zoom,d:t.length>1?dist(t):0}
},{passive:true});
stage.addEventListener('touchmove',e=>{
  if(!gesture)return;
  const t=e.touches,g=gesture;
  if(isVideo()){previewSeek(g,t[0].clientX,t[0].clientY);return}
  if(g.d&&t.length===2)transform(g.zoom*dist(t)/g.d,g.dx,g.dy);
  else if(!g.d&&zoom>1)transform(zoom,g.dx+t[0].clientX-g.x,g.dy+t[0].clientY-g.y)
},{passive:true});
stage.addEventListener('touchend',e=>{
  avoidClick=Date.now()+500;
  if(isVideo()&&gesture){
    const p=e.changedTouches[0],g=gesture;
    previewSeek(g,p.clientX,p.clientY);endSeek(true);
    if(!g.seeking&&!g.blocked&&Math.hypot(p.clientX-g.x,p.clientY-g.y)<12)tap(p.clientX,p.clientY);
    return
  }
  let g=gesture;gesture=null;
  if(!g||g.d)return;
  let t=e.changedTouches[0],a=t.clientX-g.x,b=t.clientY-g.y;
  if(zoom===1&&Math.abs(a)>54&&Math.abs(a)>Math.abs(b)*1.4)step(a<0?1:-1);
  else if(Math.abs(a)+Math.abs(b)<14)tap(t.clientX,t.clientY)
},{passive:true});
stage.onclick=e=>{if(Date.now()>avoidClick)tap(e.clientX,e.clientY)};
window.onkeydown=e=>{
  if(e.key==='Escape')window.galleryBack();
  else if(active>=0&&$('panel').hidden&&e.target!==seek){
    if(e.key==='ArrowRight')step(1);
    else if(e.key==='ArrowLeft')step(-1);
    else if(e.code==='Space'&&isVideo()&&e.target.tagName!=='BUTTON'){e.preventDefault();togglePlay()}
  }
};
setInterval(()=>{if(!main.hidden&&!document.hidden&&active<0)refresh().catch(()=>{$('count').textContent='连接断开'})},8000);
start();
