let csrf, me=null, page=0;
const $=id=>document.getElementById(id);
const states={CONFIRMED:'报名成功',WAITLISTED:'候补中',CANCELLED:'已取消',CHECKED_IN:'已签到',OPEN:'开放报名'};
const text=(tag,value,cls)=>{const e=document.createElement(tag);e.textContent=value;if(cls)e.className=cls;return e;};
const notify=value=>{$('message').textContent=value;};
async function request(path,options={}){
 const r=await fetch('/api'+path,{...options,headers:{...(options.body instanceof URLSearchParams?{}:{'Content-Type':'application/json'}),...(csrf?{[csrf.headerName]:csrf.token}:{}),...options.headers}});
 if(!r.ok){let error;try{error=await r.json();}catch{}throw Error(error?.message||(r.status===401?'请先登录':r.status===403?'权限不足或登录状态已更新，请刷新页面':'请求失败，请检查输入后重试'));}
 return r.status===204||r.headers.get('content-length')==='0'?null:await r.text().then(t=>t?JSON.parse(t):null);
}
const action=(label,fn,secondary=false)=>{const b=text('button',label,secondary?'secondary':'');b.onclick=async()=>{b.disabled=true;try{await fn();}catch(e){notify(e.message);}finally{b.disabled=false;}};return b;};
async function token(){csrf=await request('/csrf');}
async function session(){try{me=await request('/me');}catch{me=null;}$('auth').hidden=!!me;$('my-section').hidden=!me;$('create-section').hidden=me?.role!=='ORGANIZER';$('identity').textContent=me?`${me.username} · ${me.role==='ORGANIZER'?'组织者':'成员'}`:'探索身边的自然';if(!me)$('roster-section').hidden=true;}
async function refresh(){
 const data=await request('/outings?page='+page);$('outings').replaceChildren();
 for(const o of data){
  const card=text('article','','card');card.append(text('span',states[o.status],'tag'),text('h3',o.title),text('p','集合地点：'+o.location),text('p','开始：'+o.starts_at.replace('T',' ').slice(0,16)),text('p','截止：'+o.deadline.replace('T',' ').slice(0,16)),text('p',`正式名额 ${o.occupied} / ${o.capacity}`),text('p',o.description));
  const buttons=text('div','','actions');
  if(o.status==='OPEN')buttons.append(action('报名 / 候补',async()=>{const r=await request(`/outings/${o.id}/join`,{method:'POST'});notify(states[r.status]);await refresh();}));
  if(me?.id===o.organizer_id){buttons.append(action('名单',()=>roster(o.id),true),action('取消活动',async()=>{if(!confirm('取消后所有报名和候补都会取消，确定继续？'))return;await request(`/outings/${o.id}/cancel`,{method:'POST'});notify('活动已取消');await refresh();$('roster-section').hidden=true;},true));}
  card.append(buttons);$('outings').append(card);
 }
 if(!data.length)$('outings').append(text('p','这里还没有活动。组织者登录后即可发布第一场探索。'));
 $('page').textContent=`第 ${page+1} 页`;$('prev').disabled=page===0;$('next').disabled=data.length<20;
 if(me){const rows=await request('/bookings');$('bookings').replaceChildren();for(const b of rows){const row=text('div','','row');row.append(text('span',`${b.title} · ${states[b.status]}`));if(['CONFIRMED','WAITLISTED'].includes(b.status))row.append(action('取消报名',async()=>{await request(`/outings/${b.outing_id}/cancel-booking`,{method:'POST'});notify('已取消报名');await refresh();},true));$('bookings').append(row);}if(!rows.length)$('bookings').append(text('p','你还没有报名活动。'));}
}
async function roster(id){const rows=await request(`/outings/${id}/roster`);$('roster').replaceChildren();$('roster-section').hidden=false;for(const r of rows){const row=text('div','','row');row.append(text('span',`${r.username} · ${states[r.status]}`));if(r.status==='CONFIRMED')row.append(action('签到',async()=>{await request(`/outings/${id}/check-in/${r.id}`,{method:'POST'});notify('签到成功');await roster(id);await refresh();}));$('roster').append(row);}if(!rows.length)$('roster').append(text('p','暂无报名。'));$('roster-section').scrollIntoView({behavior:'smooth'});}
function formTask(id,handler){$(id).onsubmit=async e=>{e.preventDefault();const b=e.submitter;if(b)b.disabled=true;try{await handler(new FormData(e.target));}catch(err){notify(err.message);}finally{if(b)b.disabled=false;}};}
formTask('login',async data=>{await request('/login',{method:'POST',body:new URLSearchParams(data)});await token();await session();await refresh();$('login').reset();notify('登录成功');});
$('register').onclick=async()=>{try{if(!$('login').reportValidity())return;const d=Object.fromEntries(new FormData($('login')));await request('/register',{method:'POST',body:JSON.stringify(d)});notify('注册成功，请登录');}catch(e){notify(e.message);}};
formTask('create',async data=>{const d=Object.fromEntries(data);d.capacity=Number(d.capacity);await request('/outings',{method:'POST',body:JSON.stringify(d)});$('create').reset();page=0;await refresh();notify('活动发布成功');});
$('logout').onclick=async()=>{try{await request('/logout',{method:'POST'});await token();await session();await refresh();notify('已退出');}catch(e){notify(e.message);}};
$('refresh').onclick=()=>refresh().catch(e=>notify(e.message));$('prev').onclick=()=>{if(page>0)page--;refresh().catch(e=>notify(e.message));};$('next').onclick=()=>{page++;refresh().catch(e=>notify(e.message));};
(async()=>{try{await token();await session();await refresh();}catch(e){notify(e.message);}})();
