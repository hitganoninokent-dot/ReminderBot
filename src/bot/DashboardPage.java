    package bot;

    /** The student dashboard at /app. Tokens: {{REMINDER_TIME}}, {{MESSENGER_URL}}, {{SAVED}}. */
    final class DashboardPage {
        private DashboardPage() {}

        static final String HTML = """
    <!doctype html>
    <html lang="en">
    <head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>RemindBot — My study desk</title>
    <link href="https://fonts.googleapis.com/css2?family=Bricolage+Grotesque:opsz,wght@12..96,800&family=Figtree:wght@400;600&display=swap" rel="stylesheet">
    <style>
      :root { --night:#0a1030; --ink:#141d4a; --ink2:#1b2660; --chalk:#e8ecff; --mute:#a3adda; --hi:#ffd84a; --mint:#5be3b0; --coral:#ff6b6b; --sky:#7cc4ff;
              --display:'Bricolage Grotesque','Trebuchet MS',system-ui,sans-serif; --body:'Figtree',system-ui,-apple-system,'Segoe UI',sans-serif; }
      * { box-sizing: border-box; margin: 0; }
      body { background: radial-gradient(60% 40% at 90% 0%, rgba(124,196,255,.16), transparent 70%), var(--night); color: var(--chalk); font-family: var(--body); min-height: 100vh; }
      :focus-visible { outline: 3px solid var(--hi); outline-offset: 2px; }
      button { font-family: inherit; cursor: pointer; }
      header { display: flex; flex-wrap: wrap; gap: 12px; justify-content: space-between; align-items: center; max-width: 1200px; margin: 0 auto; padding: 20px 18px 8px; }
      .logo { font-family: var(--display); font-size: 24px; text-decoration: none; color: var(--chalk); }
      .bar { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
      .pillbox { display: flex; gap: 8px; align-items: center; background: var(--ink); padding: 6px 8px 6px 14px; border-radius: 99px; font-size: 14px; }
      .pillbox input { background: var(--night); color: var(--chalk); border: 1px solid rgba(232,236,255,.25); border-radius: 8px; padding: 4px 8px; font-size: 14px; }
      .pillbox button { background: var(--chalk); color: var(--night); border: 0; border-radius: 99px; padding: 6px 12px; font-weight: 600; }
      .msgr { background: #1877f2; color: #fff; text-decoration: none; padding: 9px 16px; border-radius: 99px; font-weight: 600; font-size: 14px; }
      .quote { max-width: 1200px; margin: 0 auto; padding: 4px 18px 14px; color: var(--mute); font-style: italic; }
      main { max-width: 1200px; margin: 0 auto; padding: 0 18px 50px; display: grid; gap: 16px; grid-template-columns: repeat(12, 1fr); }
      .card { background: var(--ink); border: 1px solid rgba(232,236,255,.1); border-radius: 22px; padding: 18px; min-width: 0; }
      .card h2 { font-family: var(--display); font-size: 20px; margin-bottom: 12px; display: flex; justify-content: space-between; align-items: baseline; gap: 8px; }
      .card h2 small { font-family: var(--body); font-size: 13px; color: var(--mute); font-weight: 400; }
      .c-chat { grid-column: span 7; grid-row: span 2; display: flex; flex-direction: column; }
      .c-timer { grid-column: span 5; }
      .c-stats { grid-column: span 5; }
      .c-tasks { grid-column: span 4; }
      .c-notes { grid-column: span 4; }
      .c-radar { grid-column: span 4; }
      .c-exam { grid-column: span 12; }
      @media (max-width: 960px) { .c-chat, .c-timer, .c-stats, .c-tasks, .c-notes, .c-radar, .c-exam { grid-column: span 12; } }
    
      /* chat */
      .log { flex: 1; min-height: 320px; max-height: 460px; overflow-y: auto; display: flex; flex-direction: column; gap: 9px; padding: 4px 2px 10px; }
      .m { max-width: 86%; padding: 10px 14px; border-radius: 18px; white-space: pre-wrap; word-wrap: break-word; font-size: 15px; animation: pop .25s ease both; }
      .m.bot { background: rgba(232,236,255,.12); border-bottom-left-radius: 4px; }
      .m.me { background: var(--sky); color: var(--night); font-weight: 600; align-self: flex-end; border-bottom-right-radius: 4px; }
      @keyframes pop { from { opacity: 0; transform: translateY(8px); } }
      .quick { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
      .quick button { background: transparent; color: var(--chalk); border: 1.5px solid rgba(232,236,255,.3); border-radius: 99px; padding: 6px 13px; font-size: 13.5px; }
      .quick button:hover { border-color: var(--hi); color: var(--hi); }
      .row { display: flex; gap: 8px; }
      .row input, .row textarea, .fld { flex: 1; min-width: 0; background: var(--night); color: var(--chalk); border: 1px solid rgba(232,236,255,.25); border-radius: 12px; padding: 10px 12px; font: inherit; }
      .go { background: var(--hi); color: var(--night); border: 0; border-radius: 12px; padding: 10px 16px; font-weight: 700; }
      .ghost { background: transparent; color: var(--chalk); border: 1.5px solid rgba(232,236,255,.3); border-radius: 12px; padding: 10px 16px; font-weight: 600; }
    
      /* timer */
      .modes { display: flex; gap: 6px; margin-bottom: 8px; flex-wrap: wrap; }
      .modes button { background: transparent; color: var(--mute); border: 1.5px solid rgba(232,236,255,.2); border-radius: 99px; padding: 5px 13px; font-size: 13.5px; }
      .modes button.on { background: var(--chalk); color: var(--night); border-color: var(--chalk); }
      .ringwrap { position: relative; width: 210px; height: 210px; margin: 6px auto; }
      .ringwrap svg { width: 100%; height: 100%; transform: rotate(-90deg); }
      .ringwrap .t { position: absolute; inset: 0; display: grid; place-content: center; text-align: center; }
      .ringwrap .t b { font-family: var(--display); font-size: 48px; font-variant-numeric: tabular-nums; }
      .ringwrap .t span { color: var(--mute); font-size: 13px; }
      .tbtns { display: flex; justify-content: center; gap: 8px; flex-wrap: wrap; margin-top: 6px; }
      .opts { display: flex; justify-content: center; gap: 14px; margin-top: 12px; color: var(--mute); font-size: 13.5px; flex-wrap: wrap; align-items: center; }
      .opts input[type=number] { width: 62px; background: var(--night); color: var(--chalk); border: 1px solid rgba(232,236,255,.25); border-radius: 8px; padding: 4px 6px; }
    
      /* stats */
      .stats { display: flex; gap: 18px; align-items: center; flex-wrap: wrap; }
      .goalring { position: relative; width: 130px; height: 130px; flex: none; }
      .goalring svg { transform: rotate(-90deg); width: 100%; height: 100%; }
      .goalring div { position: absolute; inset: 0; display: grid; place-content: center; text-align: center; font-size: 12.5px; color: var(--mute); }
      .goalring b { font-family: var(--display); font-size: 28px; color: var(--chalk); }
      .nums { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; flex: 1; min-width: 180px; }
      .num { background: rgba(232,236,255,.07); border-radius: 14px; padding: 10px 12px; }
      .num b { font-family: var(--display); font-size: 26px; display: block; }
      .num span { color: var(--mute); font-size: 13px; }
      .flame { animation: flick 1.4s ease-in-out infinite alternate; display: inline-block; }
      @keyframes flick { to { transform: scale(1.18) rotate(-6deg); } }
    
      /* checklist */
      .track { height: 8px; background: rgba(232,236,255,.1); border-radius: 99px; overflow: hidden; margin-bottom: 10px; }
      .track i { display: block; height: 100%; width: 0; background: var(--mint); transition: width .4s ease; }
      .list { display: grid; gap: 7px; margin-top: 10px; max-height: 280px; overflow-y: auto; }
      .task { display: flex; align-items: center; gap: 10px; background: rgba(232,236,255,.06); border-radius: 12px; padding: 8px 10px; }
      .task .ttxt { flex: 1; overflow-wrap: anywhere; }
      .task.done .ttxt { text-decoration: line-through; color: var(--mute); }
      .chk { width: 24px; height: 24px; border-radius: 7px; border: 2px solid var(--mute); background: transparent; color: var(--night); font-weight: 800; padding: 0; flex: none; }
      .task.done .chk { background: var(--mint); border-color: var(--mint); }
      .x { background: transparent; border: 0; color: var(--mute); font-size: 15px; }
      .x:hover { color: var(--coral); }
      .empty { color: var(--mute); font-size: 14px; padding: 8px 2px; }
    
      /* notes */
      .notes { display: grid; grid-template-columns: 1fr 1fr; gap: 9px; margin-top: 10px; max-height: 300px; overflow-y: auto; }
      .note { position: relative; border-radius: 6px 6px 14px 6px; padding: 10px 26px 10px 10px; color: #1a1a2e; font-size: 14px; overflow-wrap: anywhere; min-height: 64px; }
      .n0 { background: #ffe680; transform: rotate(-1.5deg); } .n1 { background: #9ff0cf; transform: rotate(1.2deg); }
      .n2 { background: #ffb3b3; transform: rotate(-.8deg); } .n3 { background: #b9defc; transform: rotate(1.6deg); }
      .note .x { position: absolute; top: 3px; right: 5px; color: #1a1a2e; opacity: .5; }
    
      .radar { white-space: pre-wrap; font-size: 15px; background: rgba(255,107,107,.1); border: 1.5px dashed rgba(255,107,107,.6); border-radius: 14px; padding: 12px; margin-bottom: 12px; min-height: 74px; }
      .exam { display: flex; flex-wrap: wrap; gap: 20px; align-items: center; }
      .exam .big { font-family: var(--display); font-size: 64px; line-height: 1; color: var(--hi); min-width: 90px; text-align: center; }
      .toast { position: fixed; left: 50%; bottom: 24px; transform: translateX(-50%) translateY(80px); background: var(--chalk); color: var(--night); padding: 12px 20px; border-radius: 99px; font-weight: 600; transition: transform .35s ease; z-index: 9; }
      .toast.on { transform: translateX(-50%) translateY(0); }
      @media (prefers-reduced-motion: reduce) { *, *::before, *::after { animation: none !important; transition: none !important; } }
    </style>
    </head>
    <body>
    <header>
      <a class="logo" href="/">RemindBot</a>
      <div class="bar">
        <form class="pillbox" method="POST" action="/connect/time">
          <input type="hidden" name="next" value="app">
          <label for="rt">Daily reminder</label>
          <input id="rt" type="time" name="time" value="{{REMINDER_TIME}}" required>
          <button type="submit">Save</button>
        </form>
        <a class="msgr" href="{{MESSENGER_URL}}" target="_blank" rel="noopener">Open Messenger</a>
      </div>
    </header>
    <p class="quote" id="quote"></p>
    
    <main>
      <section class="card c-chat">
        <h2>Chat with RemindBot <small>same bot as Messenger</small></h2>
        <div class="log" id="log" aria-live="polite"></div>
        <div class="quick">
          <button data-q="reminder">1 Next deadline</button>
          <button data-q="2">2 Checklist</button>
          <button data-q="3">3 Notes</button>
          <button data-q="stats">Stats</button>
          <button data-q="tip">Study tip</button>
        </div>
        <form class="row" id="chatForm">
          <input id="chatIn" autocomplete="off" placeholder="Type reminder, todo read ch.4, note ..." aria-label="Message">
          <button class="go" type="submit">Send</button>
        </form>
      </section>
    
      <section class="card c-timer">
        <h2>Study timer <small id="sessions">0 sessions today</small></h2>
        <div class="modes" id="modes">
          <button class="on" data-m="focus">Focus</button>
          <button data-m="short">Short break</button>
          <button data-m="long">Long break</button>
        </div>
        <div class="ringwrap">
          <svg viewBox="0 0 120 120"><circle cx="60" cy="60" r="54" fill="none" stroke="rgba(232,236,255,.1)" stroke-width="9"/>
            <circle id="arc" cx="60" cy="60" r="54" fill="none" stroke="#ffd84a" stroke-width="9" stroke-linecap="round" stroke-dasharray="339.292" stroke-dashoffset="0"/></svg>
          <div class="t"><b id="clock">25:00</b><span id="clockLabel">Time to focus</span></div>
        </div>
        <div class="tbtns">
          <button class="go" id="startBtn">Start</button>
          <button class="ghost" id="resetBtn">Reset</button>
        </div>
        <div class="opts">
          <label>Focus minutes <input type="number" id="focusMin" min="1" max="120" value="25"></label>
          <label><input type="checkbox" id="noise"> Focus noise</label>
        </div>
      </section>
    
      <section class="card c-stats">
        <h2>Progress <small>resets every midnight</small></h2>
        <div class="stats">
          <div class="goalring">
            <svg viewBox="0 0 120 120"><circle cx="60" cy="60" r="52" fill="none" stroke="rgba(232,236,255,.1)" stroke-width="10"/>
              <circle id="goalArc" cx="60" cy="60" r="52" fill="none" stroke="#5be3b0" stroke-width="10" stroke-linecap="round" stroke-dasharray="326.726" stroke-dashoffset="326.726" style="transition: stroke-dashoffset .8s ease"/></svg>
            <div><b id="todayMin">0</b>of <span id="goalTxt">120</span> min</div>
          </div>
          <div class="nums">
            <div class="num"><b><span class="flame">🔥</span> <span id="streak">0</span></b><span>day streak</span></div>
            <div class="num"><b id="total">0</b><span>total minutes</span></div>
            <div class="num" style="grid-column: span 2"><span>Daily goal (minutes)</span>
              <div class="row" style="margin-top:6px"><input class="fld" id="goalIn" type="number" min="10" max="600" value="120"><button class="ghost" id="goalBtn">Set</button></div></div>
          </div>
        </div>
      </section>
    
      <section class="card c-tasks">
        <h2>Checklist <small id="taskCount">0/0</small></h2>
        <div class="track"><i id="taskBar"></i></div>
        <form class="row" id="taskForm"><input id="taskIn" maxlength="300" placeholder="Add a task" aria-label="New task"><button class="go" type="submit">Add</button></form>
        <div class="list" id="tasks"></div>
      </section>
    
      <section class="card c-notes">
        <h2>Notes <small>sticky wall</small></h2>
        <form class="row" id="noteForm"><textarea id="noteIn" rows="2" maxlength="1000" placeholder="Write a quick note" aria-label="New note"></textarea><button class="go" type="submit">Pin</button></form>
        <div class="notes" id="notes"></div>
      </section>
    
      <section class="card c-radar">
        <h2>Deadline radar</h2>
        <div class="radar" id="radar">Checking Classroom...</div>
        <button class="ghost" id="radarBtn">Check again</button>
      </section>
    
      <section class="card c-exam">
        <h2>Exam countdown</h2>
        <div class="exam">
          <div class="big" id="examDays">-</div>
          <div style="flex:1; min-width:220px">
            <p id="examName" style="margin-bottom:10px">Set your next exam</p>
            <form class="row" id="examForm"><input class="fld" id="examNameIn" placeholder="Exam name" maxlength="40" required><input class="fld" id="examDate" type="date" required><button class="go" type="submit">Save</button></form>
          </div>
        </div>
      </section>
    </main>
    <div class="toast" id="toast"></div>
    
    <script>
      const $ = s => document.querySelector(s);
      const el = (tag, cls, txt) => { const e = document.createElement(tag); if (cls) e.className = cls; if (txt !== undefined) e.textContent = txt; return e; };
      const toast = msg => { const t = $('#toast'); t.textContent = msg; t.classList.add('on'); setTimeout(() => t.classList.remove('on'), 2600); };
      const store = { get: k => { try { return localStorage.getItem(k); } catch (e) { return null; } }, set: (k, v) => { try { localStorage.setItem(k, v); } catch (e) { } } };
    
      async function api(path, data) {
        const opt = data === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams(data) };
        const r = await fetch(path, opt);
        if (r.status === 401) { location.href = '/connect'; throw new Error('login'); }
        return r;
      }
    
      // ---- state ----
      let state = { tasks: [], notes: [], stats: { today: 0, total: 0, streak: 0 } };
      async function refresh() { state = await (await api('/api/state')).json(); renderTasks(); renderNotes(); renderStats(); }
    
      function renderTasks() {
        const box = $('#tasks'); box.replaceChildren();
        if (!state.tasks.length) box.append(el('p', 'empty', 'Nothing here yet. Add your first task.'));
        state.tasks.forEach(t => {
          const row = el('div', 'task' + (t.done ? ' done' : ''));
          const cb = el('button', 'chk', t.done ? '✓' : ''); cb.setAttribute('aria-label', 'Toggle task');
          cb.onclick = async () => { await api('/api/task/toggle', { id: t.id }); refresh(); };
          const x = el('button', 'x', '✕'); x.setAttribute('aria-label', 'Remove task');
          x.onclick = async () => { await api('/api/task/delete', { id: t.id }); refresh(); };
          row.append(cb, el('span', 'ttxt', t.text), x); box.append(row);
        });
        const done = state.tasks.filter(t => t.done).length;
        $('#taskCount').textContent = done + '/' + state.tasks.length;
        $('#taskBar').style.width = (state.tasks.length ? done * 100 / state.tasks.length : 0) + '%';
      }
      function renderNotes() {
        const box = $('#notes'); box.replaceChildren();
        if (!state.notes.length) box.append(el('p', 'empty', 'No notes yet.'));
        state.notes.forEach((n, i) => {
          const d = el('div', 'note n' + (i % 4), n.text);
          const x = el('button', 'x', '✕'); x.setAttribute('aria-label', 'Remove note');
          x.onclick = async () => { await api('/api/note/delete', { id: n.id }); refresh(); };
          d.append(x); box.append(d);
        });
      }
      function renderStats() {
        const goal = +(store.get('goal') || 120);
        const C = 326.726, p = Math.min(1, state.stats.today / goal);
        $('#goalArc').style.strokeDashoffset = C * (1 - p);
        $('#todayMin').textContent = state.stats.today; $('#goalTxt').textContent = goal; $('#goalIn').value = goal;
        $('#streak').textContent = state.stats.streak; $('#total').textContent = state.stats.total;
        $('#sessions').textContent = state.stats.today + ' min focused today';
      }
    
      $('#taskForm').onsubmit = async e => { e.preventDefault(); const v = $('#taskIn').value.trim(); if (!v) return; $('#taskIn').value = ''; await api('/api/task', { text: v }); refresh(); };
      $('#noteForm').onsubmit = async e => { e.preventDefault(); const v = $('#noteIn').value.trim(); if (!v) return; $('#noteIn').value = ''; await api('/api/note', { text: v }); refresh(); };
      $('#goalBtn').onclick = () => { const g = Math.max(10, Math.min(600, +$('#goalIn').value || 120)); store.set('goal', g); renderStats(); toast('Daily goal set to ' + g + ' minutes'); };
    
      // ---- chat (same brain as Messenger) ----
      function addMsg(who, text) { const m = el('div', 'm ' + who, text); const l = $('#log'); l.append(m); l.scrollTop = l.scrollHeight; return m; }
      async function say(text) {
        addMsg('me', text);
        const typing = addMsg('bot', '...');
        try { typing.textContent = await (await api('/api/chat', { message: text })).text(); }
        catch (e) { typing.textContent = 'Something went wrong. Please try again.'; }
        $('#log').scrollTop = $('#log').scrollHeight;
        refresh();
      }
      $('#chatForm').onsubmit = e => { e.preventDefault(); const v = $('#chatIn').value.trim(); if (!v) return; $('#chatIn').value = ''; say(v); };
      document.querySelectorAll('.quick button').forEach(b => b.onclick = () => say(b.dataset.q));
      (async () => { addMsg('bot', await (await api('/api/welcome')).text()); })();
    
      // ---- deadline radar ----
      async function radar() { $('#radar').textContent = 'Checking Classroom...'; try { $('#radar').textContent = await (await api('/api/deadline')).text(); } catch (e) { } }
      $('#radarBtn').onclick = radar;
    
      // ---- study timer ----
      const C1 = 339.292;
      let mode = 'focus', total = 25 * 60, left = total, running = false, timer = null, endAt = 0;
      const labels = { focus: 'Time to focus', short: 'Short break', long: 'Long break' };
      const fmt = s => String(Math.floor(s / 60)).padStart(2, '0') + ':' + String(s % 60).padStart(2, '0');
      function lengthFor(m) { return (m === 'focus' ? Math.max(1, Math.min(120, +$('#focusMin').value || 25)) : m === 'short' ? 5 : 15) * 60; }
      function drawTimer() {
        $('#clock').textContent = fmt(left); $('#clockLabel').textContent = running ? 'Stay with it' : labels[mode];
        $('#arc').style.strokeDashoffset = C1 * (1 - left / total);
        $('#arc').style.stroke = mode === 'focus' ? '#ffd84a' : '#5be3b0';
        document.title = (running ? fmt(left) + ' · ' : '') + 'RemindBot';
        $('#startBtn').textContent = running ? 'Pause' : (left < total ? 'Resume' : 'Start');
      }
      function setMode(m) {
        stop(); mode = m; total = lengthFor(m); left = total;
        document.querySelectorAll('#modes button').forEach(b => b.classList.toggle('on', b.dataset.m === m));
        drawTimer();
      }
      function stop() { running = false; clearInterval(timer); }
      function start() {
        running = true; endAt = Date.now() + left * 1000;
        timer = setInterval(() => { left = Math.max(0, Math.round((endAt - Date.now()) / 1000)); drawTimer(); if (left === 0) finish(); }, 250);
        drawTimer();
      }
      async function finish() {
        stop(); chime();
        if (mode === 'focus') {
          const mins = Math.round(total / 60);
          try { await api('/api/focus', { minutes: String(mins) }); toast('Nice! ' + mins + ' focus minutes logged'); refresh(); } catch (e) { }
          setMode('short');
        } else { toast('Break over. Ready for another round?'); setMode('focus'); }
      }
      $('#startBtn').onclick = () => running ? (stop(), drawTimer()) : start();
      $('#resetBtn').onclick = () => setMode(mode);
      $('#focusMin').onchange = () => { if (mode === 'focus') setMode('focus'); };
      document.querySelectorAll('#modes button').forEach(b => b.onclick = () => setMode(b.dataset.m));
    
      // chime and focus noise use the Web Audio API, so no audio files are needed
      let audio = null, noiseSrc = null;
      const ctx = () => audio || (audio = new (window.AudioContext || window.webkitAudioContext)());
      function chime() {
        try { const c = ctx(); [660, 880, 1100].forEach((f, i) => { const o = c.createOscillator(), g = c.createGain(); o.frequency.value = f; o.connect(g); g.connect(c.destination);
          const t = c.currentTime + i * 0.25; g.gain.setValueAtTime(0.2, t); g.gain.exponentialRampToValueAtTime(0.001, t + 0.4); o.start(t); o.stop(t + 0.45); }); } catch (e) { }
      }
      $('#noise').onchange = e => {
        try {
          const c = ctx();
          if (e.target.checked) {
            const buf = c.createBuffer(1, c.sampleRate * 2, c.sampleRate), d = buf.getChannelData(0); let last = 0;
            for (let i = 0; i < d.length; i++) { last = (last + 0.02 * (Math.random() * 2 - 1)) / 1.02; d[i] = last * 3.5; }
            noiseSrc = c.createBufferSource(); noiseSrc.buffer = buf; noiseSrc.loop = true;
            const g = c.createGain(); g.gain.value = 0.25; noiseSrc.connect(g); g.connect(c.destination); noiseSrc.start();
          } else if (noiseSrc) { noiseSrc.stop(); noiseSrc = null; }
        } catch (err) { }
      };
    
      // ---- exam countdown (saved in this browser) ----
      function renderExam() {
        let ex = null; try { ex = JSON.parse(store.get('exam') || 'null'); } catch (e) { }
        if (!ex) { $('#examDays').textContent = '-'; $('#examName').textContent = 'Set your next exam'; return; }
        const days = Math.ceil((new Date(ex.date + 'T00:00:00') - new Date()) / 86400000);
        $('#examDays').textContent = Math.max(days, 0);
        $('#examName').textContent = days < 0 ? ex.name + ' has passed' : days === 0 ? ex.name + ' is today. Good luck!' : 'days until ' + ex.name;
      }
      $('#examForm').onsubmit = e => { e.preventDefault(); store.set('exam', JSON.stringify({ name: $('#examNameIn').value.trim(), date: $('#examDate').value })); renderExam(); toast('Exam saved'); };
    
      // ---- daily quote ----
      const quotes = ['Small steps every day beat a big push the night before.', 'Start with the hardest task while your mind is fresh.',
        'You do not need more time, you need the next ten minutes.', 'Done is better than perfect when a deadline is close.',
        'Rest is part of studying. Take the break.', 'Future you is already thanking you for starting.', 'One focused session now saves three stressed ones later.'];
      $('#quote').textContent = quotes[Math.floor(Date.now() / 86400000) % quotes.length];
    
      if ('{{SAVED}}' === 'true') toast('Reminder time saved');
      setMode('focus'); renderExam(); refresh(); radar();
    </script>
    </body>
    </html>
    """;
    }