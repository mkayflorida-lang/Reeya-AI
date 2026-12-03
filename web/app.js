const $=id=>document.getElementById(id);
const key='reeya-chat-v1';
let messages=JSON.parse(localStorage.getItem(key)||'[]');
let api=localStorage.getItem('reeya-api')||location.origin;
let profileKey=localStorage.getItem('reeya-profile-key')||'';
if(!profileKey){const bytes=new Uint8Array(36);crypto.getRandomValues(bytes);profileKey=Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('');localStorage.setItem('reeya-profile-key',profileKey)}
$('apiUrl').value=api;$('profileKey').value=profileKey;
function save(){localStorage.setItem(key,JSON.stringify(messages))}
function headers(){return {'Content-Type':'application/json','X-Reeya-Profile':profileKey}}
function draw(){$('messages').innerHTML='';$('welcome').classList.toggle('hidden',messages.length>0);for(const m of messages){const el=document.createElement('div');el.className='message '+m.role;el.textContent=m.content;$('messages').append(el)}$('messages').scrollTop=$('messages').scrollHeight}
function add(role,content){messages.push({role,content});save();draw()}
async function health(){try{const r=await fetch(api+'/health');if(!r.ok)throw Error();const status=await fetch(api+'/cloud/status',{headers:headers()}).then(x=>x.json());$('connection').textContent=status.ai_configured?'Reeya Cloud · AI ready':'Reeya server connected · AI key needed';$('connection').previousElementSibling.style.background=status.ai_configured?'#58d69b':'#e6ad67'}catch{$('connection').textContent='Reeya Cloud not connected'}}
async function loadHistory(){try{const r=await fetch(api+'/cloud/chat/history',{headers:headers()});if(!r.ok)return;const data=await r.json();if(data.messages?.length){messages=data.messages.map(m=>({role:m.role,content:m.content}));save();draw()}}catch(e){}}
$('settingsToggle').onclick=()=>$('settings').classList.toggle('hidden');
$('saveSettings').onclick=()=>{api=$('apiUrl').value.trim().replace(/\/$/,'')||location.origin;profileKey=$('profileKey').value.trim();if(profileKey.length<32){alert('Use a Reeya profile key of at least 32 characters.');return}localStorage.setItem('reeya-api',api);localStorage.setItem('reeya-profile-key',profileKey);health();loadHistory()};
$('newChat').onclick=()=>{messages=[];save();draw()};
document.querySelectorAll('.suggestions button').forEach(b=>b.onclick=()=>{$('prompt').value=b.textContent;$('prompt').focus()});
$('chatForm').addEventListener('submit',async e=>{e.preventDefault();const value=$('prompt').value.trim();if(!value)return;add('user',value);$('prompt').value='';$('send').disabled=true;const pending=document.createElement('div');pending.className='message assistant';pending.textContent='Reeya is thinking…';$('messages').append(pending);try{const r=await fetch(api+'/cloud/chat',{method:'POST',headers:headers(),body:JSON.stringify({message:value,conversation:messages.slice(-30),mode:'assistant'})});const data=await r.json();if(!r.ok)throw Error(data.detail||'Request failed');pending.remove();add('assistant',data.reply)}catch(err){pending.remove();add('assistant',"I couldn't reach Reeya's cloud AI. Check the server and AI provider configuration.\n\n"+err.message)}finally{$('send').disabled=false}});
draw();health();loadHistory();
