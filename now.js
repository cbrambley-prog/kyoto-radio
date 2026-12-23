// Shows the current track, using the station's own now-playing feed.
{
const HOST='https://server.laradio.online',USER='facundo_arena';
// Tried in order; the first that answers is used from then on.
const SOURCES=[
  ['json',HOST+':2199/rpc/'+USER+'/streaminfo.get'],
  ['jsonp',HOST+':2199/external/rpc.php?m=streaminfo.get&username='+USER+'&rid='+USER],
  ['jsonp',HOST+':2199/rpc/'+USER+'/streaminfo.get?x=1'],
  ['jsonp',HOST+':59009/stats?sid=1&json=1']
];
const app=document.getElementById('app'),status=document.getElementById('status');
const css=document.createElement('style');
css.textContent='#status{margin:0 0 4px;font-size:16px;font-weight:400;min-height:24px}#now{text-align:center;min-height:54px;margin:0 0 18px;overflow-wrap:anywhere}#now p{margin:0}#now .t{font-size:20px;font-weight:600;line-height:1.3}';
document.head.append(css);
const box=document.createElement('div'),title=document.createElement('p'),artist=document.createElement('p');
box.id='now';title.className='t';box.setAttribute('aria-live','polite');box.append(title,artist);status.after(box);

async function json(url){
  const r=await fetch(url,{cache:'no-store',signal:AbortSignal.timeout(8000)});
  if(!r.ok)throw Error(r.status);
  return r.json();
}
// For servers that only allow script requests: run it in a sealed frame, away from this page.
function jsonp(url){
  return new Promise((ok,fail)=>{
    const f=document.createElement('iframe');
    f.hidden=true;f.setAttribute('sandbox','allow-scripts');
    const done=()=>{clearTimeout(t);removeEventListener('message',got);f.remove()};
    const got=e=>{if(e.source===f.contentWindow){done();e.data?ok(e.data):fail(Error('no data'))}};
    const t=setTimeout(()=>{done();fail(Error('timeout'))},8000);
    addEventListener('message',got);
    const src=(url+'&callback=cb&_='+Date.now()).replace(/&/g,'&amp;');
    f.srcdoc='<script>function cb(d){parent.postMessage(d,"*")}<\/script><script src="'+src+'" onerror="cb(null)"><\/script>';
    document.body.append(f);
  });
}
const clean=s=>typeof s==='string'?new DOMParser().parseFromString(s.replace(/</g,'&lt;'),'text/html').documentElement.textContent.trim():'';
function read(d){
  const i=Array.isArray(d?.data)?d.data[0]:d,k=i?.track||{};
  let t=clean(k.title),a=clean(k.artist);
  if(!t||!a){
    const s=clean(i?.song)||clean(i?.songtitle)||t,n=s.indexOf(' - ');
    if(n>0){a=s.slice(0,n).trim();t=s.slice(n+3).trim()}else t=s;
  }
  if(!t)throw Error('no title');
  return{t,a};
}
let at=0,busy=false,last='';
function show(t,a){
  title.textContent=t;artist.textContent=a;
  if(navigator.mediaSession&&self.MediaMetadata&&t+a!==last){
    last=t+a;
    navigator.mediaSession.metadata=new MediaMetadata({title:t||'Live',artist:a||'The Kyoto Connection Radio',album:'The Kyoto Connection Radio',artwork:[{src:new URL('icon.png',location.href).href,sizes:'512x512',type:'image/png'}]});
  }
}
async function update(){
  if(busy||document.hidden&&!app.classList.contains('on'))return;
  busy=true;
  let found=null;
  for(let n=0;n<SOURCES.length&&!found;n++){
    const i=(at+n)%SOURCES.length,[kind,url]=SOURCES[i];
    try{found=read(await(kind==='json'?json:jsonp)(url));at=i}catch{}
  }
  busy=false;
  if(found)show(found.t,found.a);
  else show('',"Track info isn't available right now");
}
update();
setInterval(update,20000);
document.addEventListener('visibilitychange',update);
}
