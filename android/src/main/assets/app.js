// Runs the shared web page inside the Android app. Android calls update() and insets().
{
const $=i=>document.getElementById(i),app=$('app');
const css=document.createElement('style');
css.textContent='#status{margin:0 0 4px;min-height:24px}#now{text-align:center;min-height:54px;margin:0 0 18px;overflow-wrap:anywhere}#now p{margin:0}#now .t{font-size:20px;font-weight:600;line-height:1.3}';
document.head.append(css);
const box=document.createElement('div'),title=document.createElement('p'),artist=document.createElement('p');
box.id='now';title.className='t';box.append(title,artist);$('status').after(box);
$('bars').innerHTML=[196,172,184,150,128,138,96,62].map((w,i)=>`<i style="width:${w}px;height:${9-i*.6}px;animation-delay:${-i*.9}s"></i>`).join('');
$('sleep').innerHTML=[0,30,60,90].map(m=>`<button data-m="${m}">${m?m+' min':'Off'}</button>`).join('');

window.update=s=>{
  const c=(s.on?'on ':'')+(s.live?'playing':s.on?'connecting':'');
  if(app.className!==c)app.className=c;
  if($('status').textContent!==s.status)$('status').textContent=s.status;
  $('play').setAttribute('aria-label',s.on?'Pause':'Play');
  title.textContent=s.title;artist.textContent=s.artist;
  $('sl').textContent=s.sleep?`Sleep timer: ${s.left} min left`:'Sleep timer';
  for(const b of $('sleep').children)b.setAttribute('aria-pressed',+b.dataset.m===s.sleep);
};
window.insets=(top,bottom)=>{
  document.querySelector('header').style.paddingTop=top+16+'px';
  $('panel').style.paddingBottom=bottom+18+'px';
};
$('play').addEventListener('click',()=>Player.toggle());
$('sleep').addEventListener('click',e=>{const b=e.target.closest('button');if(b)Player.sleep(+b.dataset.m)});
$('auto').checked=Player.isAuto();
$('auto').addEventListener('change',e=>Player.setAuto(e.target.checked));
}
