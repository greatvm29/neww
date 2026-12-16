const $ = (s, root=document) => root.querySelector(s);
const $$ = (s, root=document) => [...root.querySelectorAll(s)];
const uid = () => Math.random().toString(36).slice(2,10);
const initials = n => (n||'?').split(/\s+/).map(x=>x[0]).join('').slice(0,2).toUpperCase();
const fmt = d => new Date(d).toLocaleString([], {month:'short',day:'numeric',hour:'numeric',minute:'2-digit'});
const dateInput = d => { const x=new Date(d); return new Date(x.getTime()-x.getTimezoneOffset()*60000).toISOString().slice(0,16); };
const now = () => new Date().toISOString();
const defaultData = () => ({
  version:1, disclaimerSeen:false, startup:false, quietStart:'22:00', quietEnd:'07:00', reminderHours:[24,6,1],
  teachers:[
    {id:'t1',name:'Ms. Carter',subject:'Economics',color:'#d9e7f7'},
    {id:'t2',name:'Mr. Thompson',subject:'Computer Science',color:'#e9ddf4'},
    {id:'t3',name:'Dr. Patel',subject:'Mathematics',color:'#f4e5d4'},
    {id:'t4',name:'Mr. Lewis',subject:'Physics',color:'#dcefe5'},
    {id:'t5',name:'Ms. Morgan',subject:'English',color:'#f3dfe3'},
    {id:'t6',name:'Ms. Reed',subject:'TOK',color:'#e5e5f5'}
  ],
  assignments:[
    {id:'a1',title:'Macroeconomics commentary',subject:'Economics',teacherId:'t1',due:'2026-12-16T23:59:00',description:'Complete the full macroeconomics commentary. Check the key concept, diagrams, analysis and evaluation.',status:'Assigned',created:now(),reminders:[]},
    {id:'a2',title:'Computer Science IA',subject:'Computer Science',teacherId:'t2',due:'2026-12-19T23:59:00',description:'Submit the complete IA draft, including development evidence and testing.',status:'Assigned',created:now(),reminders:[]},
    {id:'a3',title:'Mathematics IA',subject:'Mathematics',teacherId:'t3',due:'2026-12-22T23:59:00',description:'Complete the mathematical exploration and final reflection.',status:'Assigned',created:now(),reminders:[]},
    {id:'a4',title:'Physics IA methodology',subject:'Physics',teacherId:'t4',due:'2026-12-24T23:59:00',description:'Complete the experiment and write the methodology section.',status:'Assigned',created:now(),reminders:[]},
    {id:'a5',title:'English IO script',subject:'English',teacherId:'t5',due:'2026-12-25T23:59:00',description:'Prepare and refine the individual oral script.',status:'Assigned',created:now(),reminders:[]},
    {id:'a6',title:'TOK essay',subject:'TOK',teacherId:'t6',due:'2026-12-27T23:59:00',description:'Complete the full TOK essay draft.',status:'Assigned',created:now(),reminders:[]},
    {id:'a7',title:'Extended Essay full draft',subject:'English',teacherId:'t5',due:'2026-12-29T23:59:00',description:'Produce a complete Extended Essay draft for review.',status:'Assigned',created:now(),reminders:[]},
    {id:'a8',title:'Global economics commentary',subject:'Economics',teacherId:'t1',due:'2026-12-30T23:59:00',description:'Complete the global economics commentary.',status:'Assigned',created:now(),reminders:[]}
  ],
  chats:{}, activity:[], selectedTeacher:'t1', selectedPage:'activity'
});
let data, page='activity', selectedTeacher='t1', currentTeam='DP Coursework', toastTimer;
async function init(){
  data = await window.desktop.load() || defaultData();
  if(!data.teachers) data.teachers=defaultData().teachers;
  if(!data.assignments) data.assignments=defaultData().assignments;
  if(!data.chats) data.chats={};
  if(!data.activity) data.activity=[];
  selectedTeacher=data.selectedTeacher||data.teachers[0]?.id;
  if(!data.disclaimerSeen) $('#disclaimer').classList.remove('hidden');
  bind();
  render();
  await save();
  checkDeadlines();
  setInterval(checkDeadlines,30000);
}
function bind(){
  $$('.rail-item').forEach(b=>b.addEventListener('click',()=>navigate(b.dataset.page)));
  $('#settingsTop').onclick=()=>navigate('settings');
  $('#enterApp').onclick=()=>{data.disclaimerSeen=$('#dontShow').checked;$('#disclaimer').classList.add('hidden');save();};
  $('#globalSearch').addEventListener('keydown',e=>{if(e.key==='Enter'){const q=e.target.value.toLowerCase();navigate('assignments');renderAssignments(q);}});
  $('#sideSearch').addEventListener('input',renderSidebar);
  $('#newChat').onclick=()=>showTeacherModal();
  document.addEventListener('keydown',e=>{if((e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==='k'){$('#globalSearch').focus();e.preventDefault();}});
}
async function save(){await window.desktop.save(data);}
function navigate(p){page=p;data.selectedPage=p;$$('.rail-item').forEach(b=>b.classList.toggle('active',b.dataset.page===p));render();}
function teacher(id){return data.teachers.find(t=>t.id===id)||data.teachers[0]||{name:'Teacher',subject:'General',color:'#ddd'};}
function messages(id){return data.chats[id]||(data.chats[id]=[]);}
function addMessage(id,text,mine=false,system=false){
  const t=teacher(id);messages(id).push({id:uid(),text,mine,system,time:now(),name:mine?'You':t.name});
  data.activity.unshift({id:uid(),teacherId:id,text,kind:mine?'sent':'message',time:now()});
  save();
}
function render(){
  const title={activity:'Activity',chat:'Chat',teams:'Teams',assignments:'Assignments',calendar:'Calendar',files:'Files',settings:'Settings'}[page]||'Chat';
  $('#sideTitle').textContent=page==='settings'?'Settings':page==='assignments'?'Assignments':page==='calendar'?'Calendar':page==='files'?'Files':page==='teams'?'Your teams':page==='activity'?'Feed':'Chat';
  renderSidebar();
  if(page==='chat') renderChat();
  else if(page==='activity') renderActivity();
  else if(page==='assignments') renderAssignments();
  else if(page==='teams') renderTeams();
  else if(page==='calendar') renderCalendar();
  else if(page==='files') renderFiles();
  else if(page==='settings') renderSettings();
}
function renderSidebar(){
 const q=($('#sideSearch')?.value||'').toLowerCase(), list=$('#sideList');
 if(!list)return;
 let html='';
 if(['chat','activity','settings'].includes(page)){
  html=data.teachers.filter(t=>(t.name+' '+t.subject).toLowerCase().includes(q)).map(t=>{
   const ms=messages(t.id), last=ms[ms.length-1];
   return `<div class="side-row ${selectedTeacher===t.id?'selected':''}" data-teacher="${t.id}"><div class="avatar" style="background:${t.color}">${initials(t.name)}</div><div class="side-meta"><div class="side-name">${esc(t.name)}<span class="side-time">${last?new Date(last.time).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'}):''}</span></div><div class="side-preview">${esc(last?.text||t.subject)}</div></div></div>`;
  }).join('');
 }else if(page==='teams'){
  html=`<div class="side-row selected"><div class="team-icon">DC</div><div class="side-meta"><div class="side-name">DP Coursework</div><div class="side-preview">General · 6 teachers</div></div></div><div class="side-row"><div class="team-icon">＋</div><div class="side-meta"><div class="side-name">Join or create a team</div></div></div>`;
 }else if(page==='assignments') html=`<div class="side-row selected"><div class="team-icon">▣</div><div class="side-meta"><div class="side-name">Assigned to you</div><div class="side-preview">${data.assignments.filter(a=>a.status!=='Turned in').length} outstanding</div></div></div>`;
 else html=`<div class="side-row selected"><div class="team-icon">${page==='calendar'?'▦':'▱'}</div><div class="side-meta"><div class="side-name">${page==='calendar'?'Upcoming deadlines':'Recent files'}</div></div></div>`;
 list.innerHTML=html;
 $$('.side-row[data-teacher]').forEach(el=>el.onclick=()=>{selectedTeacher=el.dataset.teacher;data.selectedTeacher=selectedTeacher;page='chat';render();});
}
function renderChat(){
 const t=teacher(selectedTeacher), ms=messages(t.id);
 $('#mainPanel').innerHTML=`<div class="chat-layout"><div class="chat-head"><div class="avatar" style="background:${t.color}">${initials(t.name)}</div><div><h2>${esc(t.name)}</h2><div class="subtle">${esc(t.subject)} · Private simulation</div></div><div class="header-actions"><button class="action-btn" id="chatDetails">ⓘ</button><button class="action-btn">⌕</button></div></div><div class="chat-body" id="chatBody"><div class="day-divider">Today</div>${ms.map(m=>messageHTML(m,t)).join('')||`<div class="empty">This is the beginning of your conversation with ${esc(t.name)}.</div>`}</div><div class="chat-compose"><button title="Formatting">A</button><input id="messageInput" placeholder="Type a message" /><button id="sendMessage" title="Send">➤</button></div></div>`;
 const body=$('#chatBody');body.scrollTop=body.scrollHeight;
 const send=()=>{const inp=$('#messageInput'),v=inp.value.trim();if(!v)return;addMessage(t.id,v,true);renderChat();};
 $('#sendMessage').onclick=send;$('#messageInput').onkeydown=e=>{if(e.key==='Enter')send();};
 $('#chatDetails').onclick=()=>showTeacherModal(t.id);
}
function messageHTML(m,t){return `<div class="message ${m.mine?'mine':''}"><div class="avatar" style="background:${m.mine?'#d8e4f8':t.color}">${m.mine?'S':initials(t.name)}</div><div class="msg-wrap"><div class="msg-meta">${esc(m.name||t.name)} · ${new Date(m.time).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'})}</div><div class="bubble">${esc(m.text)}</div></div></div>`;}
function renderActivity(){
 const acts=data.activity.slice(0,50);
 $('#mainPanel').innerHTML=`<div class="pane-header"><h1>Activity</h1><div class="header-actions"><button class="action-btn" id="clearActivity">Mark all as read</button></div></div><div class="content"><h2 class="section-title">Feed</h2><p class="section-sub">Your recent activity across classes and conversations.</p>${acts.length?acts.map(a=>{const t=teacher(a.teacherId);return `<div class="activity-item"><div class="avatar" style="background:${t.color}">${initials(t.name)}</div><div class="activity-text"><strong>${esc(a.kind==='sent'?'You':t.name)}</strong> ${esc(a.text)}<small>${esc(t.subject)} · ${fmt(a.time)}</small></div></div>`;}).join(''):`<div class="empty">You're all caught up.</div>`}</div>`;
 $('#clearActivity').onclick=()=>{data.activity=[];save();renderActivity();};
}
function renderAssignments(filter=''){
 const list=data.assignments.filter(a=>(a.title+' '+a.subject+' '+teacher(a.teacherId).name).toLowerCase().includes(filter));
 const cards=list.sort((a,b)=>new Date(a.due)-new Date(b.due)).map(a=>{
  const late=a.status!=='Turned in'&&new Date(a.due)<new Date(),done=a.status==='Turned in';
  return `<article class="assignment-card ${late?'overdue':''} ${done?'done':''}"><div class="card-top"><span class="subject-tag">${esc(a.subject)}</span><span class="status ${late?'late':done?'done':''}">${done?'Turned in':late?'Overdue':esc(a.status)}</span></div><h3>${esc(a.title)}</h3><p>${esc(a.description)}</p><div class="due"><span>Due ${fmt(a.due)}</span><span>${esc(teacher(a.teacherId).name)}</span></div><div class="card-actions"><button class="action-btn" data-edit="${a.id}">View details</button><button class="${done?'action-btn':'primary'}" data-toggle="${a.id}">${done?'Undo turn in':'Turn in'}</button></div></article>`;
 }).join('');
 $('#mainPanel').innerHTML=`<div class="pane-header"><h1>Assignments</h1><div class="header-actions"><button class="action-btn" id="addAssignment">＋ Add assignment</button></div></div><div class="content"><h2 class="section-title">Assigned to you</h2><p class="section-sub">${data.assignments.filter(a=>a.status!=='Turned in').length} outstanding assignments · ${data.assignments.filter(a=>a.status==='Turned in').length} turned in</p><div class="card-grid">${cards||'<div class="empty">No assignments match your search.</div>'}</div></div>`;
 $('#addAssignment').onclick=()=>showAssignmentModal();
 $$('[data-toggle]').forEach(b=>b.onclick=()=>{const a=data.assignments.find(x=>x.id===b.dataset.toggle);a.status=a.status==='Turned in'?'Assigned':'Turned in';if(a.status==='Turned in'){addMessage(a.teacherId,`I've marked "${a.title}" as turned in.`,true);}save();renderAssignments();});
 $$('[data-edit]').forEach(b=>b.onclick=()=>showAssignmentModal(b.dataset.edit));
}
function renderTeams(){
 $('#mainPanel').innerHTML=`<div class="pane-header"><h1>Teams</h1><div class="header-actions"><button class="action-btn" id="teamAddTeacher">＋ Add teacher</button></div></div><div class="channel-bar"><button class="channel-tab active">Posts</button><button class="channel-tab">Files</button><button class="channel-tab">Notes</button></div><div class="content"><h2 class="section-title">DP Coursework</h2><p class="section-sub">General · Your class workspace</p><div class="post"><div class="post-head"><div class="avatar" style="background:#e8e8fb">DC</div><div><strong>General</strong><div class="muted">Class channel · Private simulation</div></div></div><h3>Coursework deadlines and expectations</h3><p>Use this space to keep track of your coursework. Assignments and reminders in this workspace are generated locally for your own planning. Check the Assignments tab for due dates and submission status.</p></div><h3>Teachers</h3>${data.teachers.map(t=>`<div class="team-row" data-openchat="${t.id}"><div class="avatar" style="background:${t.color}">${initials(t.name)}</div><div><strong>${esc(t.name)}</strong><small>${esc(t.subject)}</small></div><span class="muted" style="margin-left:auto">Open chat ›</span></div>`).join('')}</div>`;
 $('#teamAddTeacher').onclick=()=>showTeacherModal();
 $$('[data-openchat]').forEach(e=>e.onclick=()=>{selectedTeacher=e.dataset.openchat;page='chat';render();});
}
function renderCalendar(){
 const upcoming=[...data.assignments].sort((a,b)=>new Date(a.due)-new Date(b.due));
 $('#mainPanel').innerHTML=`<div class="pane-header"><h1>Calendar</h1><div class="header-actions"><button class="action-btn" id="calendarAdd">＋ Add assignment</button></div></div><div class="content"><h2 class="section-title">Upcoming deadlines</h2><p class="section-sub">Coursework schedule</p><div class="calendar-list">${upcoming.map(a=>`<div class="calendar-row"><div class="calendar-date">${new Date(a.due).toLocaleDateString([],{weekday:'short',month:'short',day:'numeric'})}</div><div><strong>${esc(a.title)}</strong><small>${esc(a.subject)} · ${esc(teacher(a.teacherId).name)}</small></div><span class="status ${a.status==='Turned in'?'done':new Date(a.due)<new Date()?'late':''}">${a.status==='Turned in'?'Turned in':new Date(a.due)<new Date()?'Overdue':'Due '+new Date(a.due).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'})}</span></div>`).join('')}</div></div>`;
 $('#calendarAdd').onclick=()=>showAssignmentModal();
}
function renderFiles(){
 $('#mainPanel').innerHTML=`<div class="pane-header"><h1>Files</h1></div><div class="content"><h2 class="section-title">Recent</h2><p class="section-sub">Files associated with your coursework.</p><div class="panel-card"><strong>Coursework workspace</strong><p class="muted">This offline environment does not upload or sync files. Use this area as a reminder of your local coursework folders.</p><button class="action-btn" id="openData">Open application data folder</button></div></div>`;
 $('#openData').onclick=()=>window.desktop.openData();
}
function renderSettings(){
 $('#mainPanel').innerHTML=`<div class="pane-header"><h1>Settings</h1></div><div class="content settings-layout"><h2 class="section-title">Personalise your environment</h2><p class="section-sub">Configure fictional teacher identities and deadline behaviour.</p><div class="panel-card"><h3>Teacher profiles</h3><div id="teacherRows">${data.teachers.map(t=>`<div class="teacher-row" data-id="${t.id}"><input class="teacher-name" value="${attr(t.name)}" aria-label="Teacher name"><input class="teacher-subject" value="${attr(t.subject)}" aria-label="Subject"><button class="action-btn danger" data-remove="${t.id}">Remove</button></div>`).join('')}</div><button class="action-btn" id="addTeacher">＋ Add teacher</button><button class="primary" id="saveTeachers">Save teacher profiles</button></div><div class="panel-card" style="margin-top:16px"><h3>Deadline reminders</h3><div class="setting-row"><div><strong>Reminder schedule</strong><p>Notify before a deadline (hours, comma-separated).</p></div><input id="reminderHours" value="${data.reminderHours.join(', ')}" style="width:180px"></div><div class="setting-row"><div><strong>Quiet hours</strong><p>Suppress notifications during this period.</p></div><div><input type="time" id="quietStart" value="${data.quietStart}"> to <input type="time" id="quietEnd" value="${data.quietEnd}"></div></div><div class="setting-row"><div><strong>Start with Windows</strong><p>Launch in the background at sign-in so reminders can run.</p></div><input type="checkbox" id="startup" ${data.startup?'checked':''}></div><div class="setting-row"><div><strong>Run in background</strong><p>Closing the window hides the app in the system tray. Use the tray menu to quit completely.</p></div><span class="muted">Enabled</span></div><button class="primary" id="saveReminder">Save reminder settings</button></div><div class="panel-card" style="margin-top:16px"><h3>Application data</h3><p class="muted">Your teachers, messages and assignments are stored locally on this computer.</p><button class="action-btn" id="openDataSettings">Open data folder</button><button class="action-btn danger" id="resetData">Reset all local data</button></div></div>`;
 $('#addTeacher').onclick=()=>{data.teachers.push({id:uid(),name:'New Teacher',subject:'Subject',color:'#e8e8fb'});renderSettings();};
 $$('[data-remove]').forEach(b=>b.onclick=()=>{data.teachers=data.teachers.filter(t=>t.id!==b.dataset.remove);if(!data.teachers.length)data.teachers.push({id:uid(),name:'Teacher',subject:'General',color:'#e8e8fb'});renderSettings();});
 $('#saveTeachers').onclick=()=>{$$('.teacher-row').forEach(row=>{const t=teacher(row.dataset.id);t.name=$('.teacher-name',row).value.trim()||'Teacher';t.subject=$('.teacher-subject',row).value.trim()||'General';});save();render();notifyToast('Teacher profiles saved');};
 $('#saveReminder').onclick=async()=>{data.reminderHours=$('#reminderHours').value.split(',').map(x=>Number(x.trim())).filter(x=>Number.isFinite(x)&&x>0).sort((a,b)=>b-a);data.quietStart=$('#quietStart').value;data.quietEnd=$('#quietEnd').value;data.startup=$('#startup').checked;await window.desktop.setStartup(data.startup);save();notifyToast('Reminder settings saved');};
 $('#openDataSettings').onclick=()=>window.desktop.openData();
 $('#resetData').onclick=()=>{if(confirm('Reset all teachers, messages and assignments to the default setup?')){data=defaultData();selectedTeacher=data.selectedTeacher;save();render();}};
}
function showTeacherModal(id){
 const existing=id?teacher(id):null;
 modal(`<h1>${existing?'Edit teacher':'Add teacher'}</h1><div class="form-field"><label>Teacher name</label><input id="teacherName" value="${attr(existing?.name||'')}" placeholder="e.g. Ms. Carter"></div><div class="form-field"><label>Subject</label><input id="teacherSubject" value="${attr(existing?.subject||'')}" placeholder="e.g. Economics"></div><div class="form-field"><label>Message tone</label><select id="teacherTone"><option>Professional</option><option>Firm</option><option>Encouraging</option><option>Strict</option></select></div><button class="primary full" id="teacherSave">Save</button>`);
 $('#teacherSave').onclick=()=>{const name=$('#teacherName').value.trim(),subject=$('#teacherSubject').value.trim();if(!name||!subject)return notifyToast('Enter a name and subject');if(existing){existing.name=name;existing.subject=subject;}else{const t={id:uid(),name,subject,color:['#d9e7f7','#e9ddf4','#f4e5d4','#dcefe5','#f3dfe3'][data.teachers.length%5]};data.teachers.push(t);selectedTeacher=t.id;}closeModal();save();render();};
}
function showAssignmentModal(id){
 const a=id?data.assignments.find(x=>x.id===id):null;
 modal(`<h1>${a?'Assignment details':'Add assignment'}</h1><div class="form-field"><label>Title</label><input id="aTitle" value="${attr(a?.title||'')}"></div><div class="form-field"><label>Subject</label><input id="aSubject" value="${attr(a?.subject||'')}"></div><div class="form-field"><label>Teacher</label><select id="aTeacher">${data.teachers.map(t=>`<option value="${t.id}" ${a?.teacherId===t.id?'selected':''}>${esc(t.name)}</option>`).join('')}</select></div><div class="form-field"><label>Due date and time</label><input type="datetime-local" id="aDue" value="${a?dateInput(a.due):dateInput(new Date(Date.now()+86400000))}"></div><div class="form-field"><label>Instructions</label><textarea id="aDesc">${esc(a?.description||'')}</textarea></div><div class="form-field"><label>Status</label><select id="aStatus"><option ${a?.status==='Assigned'?'selected':''}>Assigned</option><option ${a?.status==='In progress'?'selected':''}>In progress</option><option ${a?.status==='Turned in'?'selected':''}>Turned in</option></select></div><button class="primary full" id="assignmentSave">Save assignment</button>`);
 $('#assignmentSave').onclick=()=>{const obj={id:a?.id||uid(),title:$('#aTitle').value.trim(),subject:$('#aSubject').value.trim(),teacherId:$('#aTeacher').value,due:new Date($('#aDue').value).toISOString(),description:$('#aDesc').value,status:$('#aStatus').value,created:a?.created||now(),reminders:a?.reminders||[]};if(!obj.title||!obj.subject)return notifyToast('Enter a title and subject');if(a)Object.assign(a,obj);else data.assignments.push(obj);closeModal();save();render();};
}
function modal(html){let old=$('#editorModal');if(old)old.remove();const el=document.createElement('div');el.id='editorModal';el.className='modal-backdrop';el.innerHTML=`<div class="modal">${html}<button class="action-btn full" id="modalCancel" style="margin-top:9px">Cancel</button></div>`;document.body.appendChild(el);$('#modalCancel').onclick=closeModal;}
function closeModal(){$('#editorModal')?.remove();}
function checkDeadlines(){
 if(!data)return;const current=Date.now(), quiet=isQuiet();
 for(const a of data.assignments){
  if(a.status==='Turned in')continue;
  const due=new Date(a.due).getTime(),remaining=due-current;
  const teacherObj=teacher(a.teacherId),sent=a.reminders||(a.reminders=[]);
  for(const h of data.reminderHours){
   const key=`before-${h}`;
   if(remaining<=h*3600000&&remaining>0&&!sent.includes(key)){
    sent.push(key);const text=reminderText(a,h,false);triggerReminder(a,text,quiet);break;
   }
  }
  if(remaining<=0&&!sent.includes('overdue')){
   sent.push('overdue');const text=reminderText(a,0,true);triggerReminder(a,text,quiet);
  }
  if(remaining< -6*3600000&&!sent.includes('overdue-6h')){
   sent.push('overdue-6h');triggerReminder(a,`Following up on "${a.title}". This is now overdue. Please update the submission status and let me know when I can expect it.`,quiet);
  }
 }
 save();
}
function reminderText(a,h,late){
 if(late)return `I noticed that "${a.title}" is now overdue. Please send me an update on its progress and when you expect to submit it.`;
 if(h>=24)return `A reminder that "${a.title}" is due in ${h} hours. Please make sure you have a complete draft ready.`;
 if(h>=6)return `Checking in on "${a.title}". It is due in ${h} hours. Please don't leave the final checks until the last minute.`;
 return `"${a.title}" is due in about ${h} hour. Please make sure it is submitted on time.`;
}
function triggerReminder(a,text,quiet){
 const t=teacher(a.teacherId);
 addMessage(t.id,text,false);
 if(!quiet)window.desktop.notify({title:`${t.name} · ${a.subject}`,body:text});
 notifyToast(`Reminder: ${a.title}`);
}
function isQuiet(){
 const [sh,sm]=(data.quietStart||'22:00').split(':').map(Number),[eh,em]=(data.quietEnd||'07:00').split(':').map(Number);
 const n=new Date(),v=n.getHours()*60+n.getMinutes(),s=sh*60+sm,e=eh*60+em;
 return s>e?(v>=s||v<e):(v>=s&&v<e);
}
function notifyToast(s){const t=$('#toast');t.textContent=s;t.classList.add('show');clearTimeout(toastTimer);toastTimer=setTimeout(()=>t.classList.remove('show'),2600);}
function esc(s=''){return String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
function attr(s=''){return esc(s).replace(/`/g,'&#96;');}
init();
