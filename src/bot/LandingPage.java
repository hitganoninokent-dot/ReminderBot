package bot;

/** Landing page built into the code, so it works on Render without any landing.html file. */
final class LandingPage {
    private LandingPage() {}

    static final String HTML = """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>RemindBot — My School Desk</title>
<link rel="preconnect" href="https://fonts.googleapis.com">
<link href="https://fonts.googleapis.com/css2?family=Fredoka:wght@500;600;700&family=Nunito:wght@400;600;700&display=swap" rel="stylesheet">
<style>
:root{--ink:#1b1f4b;--indigo:#3a3fd8;--sky:#e9ecff;--hl:#ffe14d;--pink:#ff7aa8;--mint:#5fd3a6;--paper:#f6f7ff;--soft:#6b70a3;--white:#fff}
*{box-sizing:border-box}
body{margin:0;font-family:Nunito,"Segoe UI",system-ui,sans-serif;color:var(--ink);background:var(--paper);
 background-image:radial-gradient(#d6daff 1.2px,transparent 1.2px);background-size:22px 22px}
h1,h2,.fd{font-family:Fredoka,"Segoe UI",system-ui,sans-serif}
.wrap{max-width:1000px;margin:0 auto;padding:0 20px}
nav{display:flex;justify-content:space-between;align-items:center;padding:18px 0}
.logo{font-family:Fredoka,sans-serif;font-weight:700;font-size:22px;display:flex;align-items:center;gap:8px}
.logo i{font-style:normal;background:var(--indigo);color:#fff;width:34px;height:34px;border-radius:10px;display:grid;place-items:center;transform:rotate(-8deg)}
nav .links a{color:var(--soft);text-decoration:none;font-weight:700;font-size:14px;margin-left:16px}
nav .links a:hover{color:var(--indigo)}
.hero{display:grid;grid-template-columns:1.3fr 1fr;gap:28px;align-items:center;padding:26px 0 40px}
.hero h1{font-size:clamp(34px,5.5vw,56px);line-height:1.05;margin:0 0 14px}
.hero h1 mark{background:linear-gradient(transparent 55%,var(--hl) 55%);color:inherit;padding:0 4px}
.hero p{font-size:18px;color:var(--soft);margin:0 0 22px;max-width:46ch}
.cta{display:inline-flex;gap:8px;align-items:center;background:var(--indigo);color:#fff;text-decoration:none;font-weight:700;padding:14px 22px;border-radius:14px;box-shadow:0 6px 0 #252aa3;transition:transform .1s,box-shadow .1s}
.cta:active{transform:translateY(4px);box-shadow:0 2px 0 #252aa3}
.sticky{background:var(--hl);padding:24px;border-radius:4px 4px 22px 4px;transform:rotate(2.5deg);box-shadow:0 18px 30px -12px rgba(27,31,75,.35);position:relative}
.sticky:before{content:"";position:absolute;top:-12px;left:50%;width:90px;height:26px;margin-left:-45px;background:rgba(255,255,255,.6);transform:rotate(-4deg)}
.sticky small{font-weight:700;opacity:.75}
.big{font-family:Fredoka,sans-serif;font-size:56px;font-weight:700;line-height:1;margin:6px 0 14px}
.sticky form{display:flex;gap:8px}
input,textarea,button{font:inherit}
input[type=time],input[type=text],textarea{padding:10px 12px;border:2px solid var(--ink);border-radius:10px;background:#fff;color:var(--ink);min-width:0}
input:focus,textarea:focus{outline:none;border-color:var(--indigo);box-shadow:0 0 0 3px var(--sky)}
button{border:0;border-radius:10px;padding:10px 16px;font-weight:700;cursor:pointer;background:var(--ink);color:#fff}
.toast{position:fixed;left:50%;top:18px;transform:translateX(-50%);background:var(--mint);color:var(--ink);font-weight:700;padding:12px 20px;border-radius:999px;box-shadow:0 10px 24px -8px rgba(0,0,0,.3);z-index:9}
.tabs{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:16px}
.tabs button{background:#fff;color:var(--ink);border:2px solid var(--ink);border-radius:999px;padding:10px 18px}
.tabs button[aria-selected=true]{background:var(--ink);color:#fff}
.panel{background:#fff;border:2px solid var(--ink);border-radius:22px;padding:24px;box-shadow:8px 8px 0 var(--ink);margin-bottom:50px}
.panel h2{margin:0 0 4px;font-size:26px}
.hint{color:var(--soft);margin:0 0 18px}
.row{display:flex;gap:10px;margin-bottom:16px}.row input{flex:1}
.bar{height:14px;background:var(--sky);border-radius:999px;overflow:hidden;margin-bottom:18px}
.bar div{height:100%;width:0;background:linear-gradient(90deg,var(--mint),var(--indigo));transition:width .4s}
ul.list{list-style:none;padding:0;margin:0}
ul.list li{display:flex;align-items:center;gap:12px;padding:12px 14px;border-radius:12px;margin-bottom:8px;background:var(--paper)}
ul.list input{width:22px;height:22px;accent-color:var(--indigo)}
ul.list span{flex:1;font-weight:600}
ul.list li.done span{text-decoration:line-through;text-decoration-color:var(--pink);text-decoration-thickness:3px;color:var(--soft)}
.x{background:none;color:var(--soft);padding:4px 8px}
.x:hover{color:var(--pink)}
.empty{color:var(--soft);text-align:center;padding:24px}
.notesGrid{display:grid;grid-template-columns:repeat(auto-fill,minmax(200px,1fr));gap:16px}
.note{border-radius:4px 4px 18px 4px;padding:14px;min-height:190px;display:flex;flex-direction:column;gap:6px;box-shadow:0 8px 16px -10px rgba(27,31,75,.4)}
.note:nth-child(4n+1){background:#fff3a6;transform:rotate(-1deg)}.note:nth-child(4n+2){background:#ffd6e5;transform:rotate(1deg)}
.note:nth-child(4n+3){background:#cff5e4}.note:nth-child(4n){background:#dfe3ff;transform:rotate(-.5deg)}
.note input,.note textarea{border:0;background:transparent;padding:4px;box-shadow:none}
.note input{font-family:Fredoka,sans-serif;font-weight:600;font-size:18px}
.note textarea{flex:1;resize:none;line-height:1.5}
.note .x{align-self:flex-end;font-size:13px}
.addNote{border:3px dashed #b9bef0;background:none;color:var(--soft);min-height:190px;border-radius:18px;font-size:18px}
.addNote:hover{border-color:var(--indigo);color:var(--indigo)}
.timerBox{display:grid;place-items:center;gap:18px;padding:10px 0}
.ring{width:230px;height:230px;border-radius:50%;display:grid;place-items:center;background:conic-gradient(var(--pink) var(--p,0deg),var(--sky) 0)}
.ring div{width:190px;height:190px;border-radius:50%;background:#fff;display:grid;place-items:center;font-family:Fredoka,sans-serif;font-size:52px;font-weight:700;font-variant-numeric:tabular-nums}
.modes{display:flex;gap:10px;flex-wrap:wrap;justify-content:center}
.modes button{background:var(--sky);color:var(--ink)}
.modes button.on{background:var(--indigo);color:#fff}
#startBtn{background:var(--pink);color:#fff;padding:12px 30px;font-size:18px}
footer{text-align:center;color:var(--soft);font-size:14px;padding-bottom:30px}
:focus-visible{outline:3px solid var(--pink);outline-offset:2px}
@media(max-width:760px){.hero{grid-template-columns:1fr}.sticky{transform:rotate(1deg)}nav .links{display:none}}
@media(prefers-reduced-motion:reduce){*{transition:none!important}}
</style>
</head>
<body>
<div id="toast" class="toast" hidden>✅ Reminder time saved!</div>
<div class="wrap">
  <nav>
    <div class="logo"><i>⏰</i>RemindBot</div>
    <div class="links"><a href="/auth/google">Reconnect Google</a><a href="/auth/facebook">Reconnect Facebook</a></div>
  </nav>

  <section class="hero">
    <div>
      <h1><span id="greet">Hello</span>! Your school stuff, <mark>all in one place.</mark></h1>
      <p>Classroom deadlines come straight to your Messenger. Plan the rest of your day here with your checklist, notes and study timer.</p>
      <a class="cta" href="{{MESSENGER_URL}}" target="_blank" rel="noopener">💬 Open Messenger</a>
    </div>
    <div class="sticky">
      <small>Your daily reminder</small>
      <div class="big">{{REMINDER_TIME_12H}}</div>
      <form method="POST" action="/connect/time">
        <input type="time" name="time" value="{{REMINDER_TIME}}" required aria-label="Reminder time">
        <button type="submit">Save</button>
      </form>
      <small style="display:block;margin-top:10px">Tip: message the page “due” anytime.</small>
    </div>
  </section>

  <div class="tabs" role="tablist">
    <button role="tab" aria-selected="true" data-tab="check">✅ Checklist</button>
    <button role="tab" aria-selected="false" data-tab="notes">📝 Notes</button>
    <button role="tab" aria-selected="false" data-tab="timer">⏱️ Study timer</button>
  </div>

  <section class="panel" id="check">
    <h2>To-do list</h2>
    <p class="hint" id="progressText">Let's get things done.</p>
    <div class="bar"><div id="bar"></div></div>
    <form class="row" id="taskForm"><input type="text" id="taskIn" placeholder="Add a task, e.g. Finish Math worksheet" required><button>Add</button></form>
    <ul class="list" id="tasks"></ul>
  </section>

  <section class="panel" id="notes" hidden>
    <h2>Notes</h2>
    <p class="hint">Sticky notes for lessons, ideas and reviewers. They save as you type.</p>
    <div class="notesGrid" id="noteGrid"></div>
  </section>

  <section class="panel" id="timer" hidden>
    <h2>Study timer</h2>
    <p class="hint">Focus for a while, then take a short break.</p>
    <div class="timerBox">
      <div class="modes"><button data-min="25" class="on">Focus 25</button><button data-min="50">Deep 50</button><button data-min="5">Break 5</button></div>
      <div class="ring" id="ring"><div id="clock">25:00</div></div>
      <div class="modes"><button id="startBtn">Start</button><button id="resetBtn" class="x">Reset</button></div>
    </div>
  </section>

  <footer>Made for students · RemindBot</footer>
</div>

<script>
const S={get(k,d){try{return JSON.parse(localStorage.getItem('rb_'+k))??d}catch(e){return d}},set(k,v){try{localStorage.setItem('rb_'+k,JSON.stringify(v))}catch(e){}}};
const h=new Date().getHours();greet.textContent=h<12?'Good morning':h<18?'Good afternoon':'Good evening';
if({{SAVED}}){toast.hidden=false;history.replaceState(null,'','/landing');setTimeout(()=>toast.hidden=true,3000)}

document.querySelectorAll('[data-tab]').forEach(t=>t.onclick=()=>{
  document.querySelectorAll('[data-tab]').forEach(b=>{b.setAttribute('aria-selected',b===t);document.getElementById(b.dataset.tab).hidden=b!==t});
});

// Checklist
let tasks=S.get('tasks',[]);
function drawTasks(){
  const ul=document.getElementById('tasks');ul.innerHTML='';
  const done=tasks.filter(t=>t.done).length,pct=tasks.length?Math.round(done/tasks.length*100):0;
  bar.style.width=pct+'%';
  progressText.textContent=!tasks.length?"Let's get things done.":done===tasks.length?'🎉 All done! Great job!':`${done} of ${tasks.length} done (${pct}%)`;
  if(!tasks.length){ul.innerHTML='<li class="empty">Nothing yet. Add your first task above.</li>';return}
  tasks.forEach((t,i)=>{const li=document.createElement('li');li.className=t.done?'done':'';
    const cb=document.createElement('input');cb.type='checkbox';cb.checked=t.done;cb.onchange=()=>{t.done=cb.checked;S.set('tasks',tasks);drawTasks()};
    const sp=document.createElement('span');sp.textContent=t.text;
    const x=document.createElement('button');x.className='x';x.textContent='✕';x.setAttribute('aria-label','Delete task');x.onclick=()=>{tasks.splice(i,1);S.set('tasks',tasks);drawTasks()};
    li.append(cb,sp,x);ul.append(li)});
}
taskForm.onsubmit=e=>{e.preventDefault();tasks.push({text:taskIn.value.trim(),done:false});taskIn.value='';S.set('tasks',tasks);drawTasks()};
drawTasks();

// Notes
let notes=S.get('notes',[]);
function drawNotes(){
  noteGrid.innerHTML='';
  const add=document.createElement('button');add.className='addNote';add.textContent='+ New note';
  add.onclick=()=>{notes.unshift({title:'',body:''});S.set('notes',notes);drawNotes();noteGrid.querySelector('.note input').focus()};
  noteGrid.append(add);
  notes.forEach((n,i)=>{const d=document.createElement('div');d.className='note';
    const t=document.createElement('input');t.placeholder='Title';t.value=n.title;t.oninput=()=>{n.title=t.value;S.set('notes',notes)};
    const b=document.createElement('textarea');b.placeholder='Write something…';b.value=n.body;b.oninput=()=>{n.body=b.value;S.set('notes',notes)};
    const x=document.createElement('button');x.className='x';x.textContent='Delete';x.onclick=()=>{notes.splice(i,1);S.set('notes',notes);drawNotes()};
    d.append(t,b,x);noteGrid.append(d)});
}
drawNotes();

// Study timer
let total=25*60,left=total,tick=null;
function show(){clock.textContent=String(Math.floor(left/60)).padStart(2,'0')+':'+String(left%60).padStart(2,'0');ring.style.setProperty('--p',(360*(1-left/total))+'deg')}
function stop(){clearInterval(tick);tick=null;startBtn.textContent='Start'}
document.querySelectorAll('[data-min]').forEach(b=>b.onclick=()=>{stop();document.querySelectorAll('[data-min]').forEach(m=>m.classList.toggle('on',m===b));total=left=b.dataset.min*60;show()});
startBtn.onclick=()=>{if(tick){stop();return}
  startBtn.textContent='Pause';tick=setInterval(()=>{left--;if(left<=0){left=0;stop();document.title='⏰ Time is up!';try{new Audio('data:audio/wav;base64,UklGRiQAAABXQVZFZm10IBAAAAABAAEAQB8AAEAfAAABAAgAZGF0YQAAAAA=').play()}catch(e){}}show()},1000)};
resetBtn.onclick=()=>{stop();left=total;document.title='RemindBot — My School Desk';show()};
show();
</script>
</body>
</html>
"""
            ;
}