package bot;

/** The welcome page every visitor sees first. Tokens: {{CTA_LINK}} and {{CTA_TEXT}}. */
final class LandingPage {
    private LandingPage() {}

    static final String HTML = """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>RemindBot — never miss a Classroom deadline</title>
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Bricolage+Grotesque:opsz,wght@12..96,500;12..96,800&family=Figtree:wght@400;600&display=swap" rel="stylesheet">
<style>
  :root {
    --night: #0a1030; --ink: #141d4a; --chalk: #e8ecff; --mute: #a3adda;
    --hi: #ffd84a; --coral: #ff6b6b; --mint: #5be3b0; --sky: #7cc4ff;
    --display: 'Bricolage Grotesque', 'Trebuchet MS', system-ui, sans-serif;
    --body: 'Figtree', system-ui, -apple-system, 'Segoe UI', sans-serif;
  }
  * { box-sizing: border-box; margin: 0; }
  html { scroll-behavior: smooth; }
  body { background: var(--night); color: var(--chalk); font-family: var(--body); line-height: 1.55; overflow-x: hidden; }
  a { color: inherit; }
  :focus-visible { outline: 3px solid var(--hi); outline-offset: 3px; }

  /* graph-paper backdrop that drifts slowly */
  .paper { position: fixed; inset: 0; z-index: -2; background:
      radial-gradient(60% 50% at 80% 10%, rgba(124,196,255,.18), transparent 70%),
      radial-gradient(50% 45% at 10% 90%, rgba(255,107,107,.16), transparent 70%),
      var(--night); }
  .grid { position: fixed; inset: -60px; z-index: -1; opacity: .5;
      background-image: linear-gradient(rgba(232,236,255,.06) 1px, transparent 1px), linear-gradient(90deg, rgba(232,236,255,.06) 1px, transparent 1px);
      background-size: 48px 48px; animation: drift 24s linear infinite; }
  @keyframes drift { to { transform: translate(48px, 48px); } }

  nav { display: flex; justify-content: space-between; align-items: center; max-width: 1120px; margin: 0 auto; padding: 22px 20px; }
  .logo { font-family: var(--display); font-weight: 800; font-size: 22px; text-decoration: none; display: flex; align-items: center; gap: 10px; }
  .logo i { width: 26px; height: 26px; border-radius: 8px; background: var(--hi); display: inline-block; position: relative; transform: rotate(-8deg); }
  .logo i::after { content: ''; position: absolute; left: 7px; top: 5px; width: 7px; height: 12px; border: solid var(--night); border-width: 0 3px 3px 0; transform: rotate(40deg); }
  .btn { display: inline-block; text-decoration: none; font-weight: 600; border-radius: 14px; padding: 14px 26px; transition: transform .15s ease, box-shadow .15s ease; }
  .btn:active { transform: translateY(2px); }
  .btn-main { background: var(--hi); color: var(--night); box-shadow: 0 5px 0 #b8941a; font-size: 18px; }
  .btn-main:hover { transform: translateY(-2px); box-shadow: 0 7px 0 #b8941a; }
  .btn-ghost { border: 2px solid rgba(232,236,255,.3); }
  .btn-ghost:hover { border-color: var(--chalk); }
  .btn-small { padding: 9px 18px; font-size: 15px; background: var(--chalk); color: var(--night); }

  .hero { max-width: 1120px; margin: 0 auto; padding: 24px 20px 70px; display: grid; grid-template-columns: 1.15fr .85fr; gap: 40px; align-items: center; }
  h1 { font-family: var(--display); font-weight: 800; font-size: clamp(38px, 6vw, 72px); line-height: 1.02; letter-spacing: -0.02em; }
  .type { display: inline-block; background: linear-gradient(transparent 58%, rgba(255,216,74,.85) 58% 92%, transparent 92%); color: var(--chalk); padding: 0 6px; min-width: 2ch; }
  .caret { display: inline-block; width: 4px; height: .85em; background: var(--hi); margin-left: 3px; vertical-align: -0.08em; animation: blink 1s steps(1) infinite; }
  @keyframes blink { 50% { opacity: 0; } }
  .lead { margin: 22px 0 30px; font-size: 19px; color: var(--mute); max-width: 52ch; }
  .cta-row { display: flex; gap: 14px; flex-wrap: wrap; }

  /* the memorable moment: a live deadline clock */
  .clock { margin-top: 38px; display: inline-flex; align-items: center; gap: 16px; padding: 14px 20px; border-radius: 18px; background: rgba(20,29,74,.8); border: 2px dashed rgba(255,107,107,.7); }
  .clock small { display: block; color: var(--mute); font-size: 13px; }
  .clock b { font-family: var(--display); font-size: 34px; letter-spacing: .02em; color: var(--coral); font-variant-numeric: tabular-nums; }
  .pulse { width: 14px; height: 14px; border-radius: 50%; background: var(--coral); box-shadow: 0 0 0 0 rgba(255,107,107,.7); animation: ping 1.6s infinite; }
  @keyframes ping { to { box-shadow: 0 0 0 18px rgba(255,107,107,0); } }

  /* messenger mock */
  .stage { position: relative; }
  .phone { background: var(--ink); border: 2px solid rgba(232,236,255,.18); border-radius: 30px; padding: 18px; min-height: 420px; box-shadow: 0 30px 60px rgba(0,0,0,.45); transform: rotate(2deg); }
  .phone-top { display: flex; align-items: center; gap: 10px; padding-bottom: 12px; border-bottom: 1px solid rgba(232,236,255,.12); font-weight: 600; }
  .avatar { width: 34px; height: 34px; border-radius: 50%; background: var(--hi); display: grid; place-items: center; color: var(--night); font-weight: 800; }
  .msgs { display: flex; flex-direction: column; gap: 10px; padding-top: 14px; }
  .m { max-width: 88%; padding: 10px 14px; border-radius: 18px; font-size: 15px; animation: pop .35s ease both; }
  .m.bot { background: rgba(232,236,255,.12); border-bottom-left-radius: 4px; }
  .m.me { background: var(--sky); color: var(--night); align-self: flex-end; border-bottom-right-radius: 4px; font-weight: 600; }
  @keyframes pop { from { opacity: 0; transform: translateY(10px) scale(.96); } }
  .chip { position: absolute; padding: 8px 14px; border-radius: 999px; font-size: 14px; font-weight: 600; background: var(--night); border: 2px solid; animation: bob 5s ease-in-out infinite; white-space: nowrap; }
  .chip.a { top: -14px; left: -26px; border-color: var(--mint); color: var(--mint); }
  .chip.b { bottom: 70px; right: -22px; border-color: var(--hi); color: var(--hi); animation-delay: -2s; }
  .chip.c { bottom: -18px; left: 18px; border-color: var(--coral); color: var(--coral); animation-delay: -3.5s; }
  @keyframes bob { 50% { transform: translateY(-9px); } }

  section { max-width: 1120px; margin: 0 auto; padding: 56px 20px; }
  h2 { font-family: var(--display); font-weight: 800; font-size: clamp(28px, 4vw, 44px); line-height: 1.1; margin-bottom: 30px; max-width: 20ch; }
  .features { display: grid; grid-template-columns: repeat(auto-fit, minmax(250px, 1fr)); gap: 18px; }
  .f { padding: 24px; border-radius: 22px; background: rgba(20,29,74,.7); border: 1px solid rgba(232,236,255,.12); transition: transform .2s ease, border-color .2s ease; }
  .f:hover { transform: rotate(-1.2deg) translateY(-4px); border-color: var(--hi); }
  .f:nth-child(even):hover { transform: rotate(1.2deg) translateY(-4px); }
  .f .ico { font-size: 30px; display: block; margin-bottom: 10px; }
  .f h3 { font-family: var(--display); font-size: 21px; margin-bottom: 6px; }
  .f p { color: var(--mute); font-size: 15.5px; }

  .steps { counter-reset: s; display: grid; gap: 16px; max-width: 700px; }
  .step { counter-increment: s; display: flex; gap: 18px; align-items: flex-start; padding: 18px 20px; border-radius: 18px; background: rgba(232,236,255,.06); }
  .step::before { content: counter(s); flex: none; width: 40px; height: 40px; border-radius: 50%; background: var(--hi); color: var(--night); font-family: var(--display); font-weight: 800; display: grid; place-items: center; }
  .step b { display: block; font-size: 18px; }
  .step span { color: var(--mute); }

  .final { text-align: center; }
  .final h2 { margin-left: auto; margin-right: auto; max-width: 24ch; }
  footer { text-align: center; color: var(--mute); padding: 30px 20px 50px; font-size: 14px; }

  .rv { opacity: 0; transform: translateY(24px); transition: opacity .6s ease, transform .6s ease; }
  .rv.on { opacity: 1; transform: none; }

  @media (max-width: 860px) { .hero { grid-template-columns: 1fr; } .phone { transform: none; } .chip.a { left: 4px; } .chip.b { right: 4px; } }
  @media (prefers-reduced-motion: reduce) {
    *, *::before, *::after { animation: none !important; transition: none !important; }
    .rv { opacity: 1; transform: none; }
  }
</style>
</head>
<body>
<div class="paper"></div><div class="grid"></div>

<nav>
  <a class="logo" href="/"><i></i>RemindBot</a>
  <a class="btn btn-small" href="{{CTA_LINK}}">{{CTA_TEXT}}</a>
</nav>

<main>
  <div class="hero">
    <div>
      <h1>Your next <span class="type" id="word">quiz</span><span class="caret"></span><br>is closer than you think.</h1>
      <p class="lead">RemindBot reads your Google Classroom, pings you on Messenger at the time you choose, and gives you a focus timer, checklist and notes to actually get it done.</p>
      <div class="cta-row">
        <a class="btn btn-main" href="{{CTA_LINK}}">{{CTA_TEXT}}</a>
        <a class="btn btn-ghost" href="#how">See how it works</a>
      </div>
      <div class="clock" aria-label="Example deadline countdown">
        <span class="pulse"></span>
        <div><small>Math homework is due in</small><b id="count">02:14:09</b></div>
      </div>
    </div>

    <div class="stage">
      <span class="chip a">7-day study streak</span>
      <span class="chip b">Focus timer 24:59</span>
      <span class="chip c">3 of 5 tasks done</span>
      <div class="phone" aria-hidden="true">
        <div class="phone-top"><span class="avatar">R</span>RemindBot</div>
        <div class="msgs" id="msgs"></div>
      </div>
    </div>
  </div>

  <section>
    <h2 class="rv">Everything a deadline needs, in one place</h2>
    <div class="features">
      <div class="f rv"><span class="ico">📚</span><h3>Classroom deadlines</h3><p>Connect your school Google account and see what is due next, without opening five tabs.</p></div>
      <div class="f rv"><span class="ico">💬</span><h3>Messenger reminders</h3><p>A message arrives at your chosen time every day, even if you never open the website.</p></div>
      <div class="f rv"><span class="ico">⏱️</span><h3>Study timer</h3><p>Pomodoro sessions with a calm ring, a finish chime and optional focus noise.</p></div>
      <div class="f rv"><span class="ico">✅</span><h3>Checklist and notes</h3><p>Add tasks and notes on the web or by chat. They stay in sync both ways.</p></div>
      <div class="f rv"><span class="ico">🔥</span><h3>Streaks and goals</h3><p>Log focus minutes, hit a daily goal and keep your streak alive.</p></div>
      <div class="f rv"><span class="ico">🎯</span><h3>Exam countdown</h3><p>Pick your next exam and watch the days drop on your dashboard.</p></div>
    </div>
  </section>

  <section id="how">
    <h2 class="rv">Ready in about a minute</h2>
    <div class="steps">
      <div class="step rv"><div><b>Press Get started</b><span>You will land on the connect page.</span></div></div>
      <div class="step rv"><div><b>Log in with Facebook and Google</b><span>Both are needed: Facebook to reach you on Messenger, Google to read your Classroom.</span></div></div>
      <div class="step rv"><div><b>Pick a reminder time and say hi</b><span>Chat with the bot on the website or in Messenger. Type reminder to see what is due.</span></div></div>
    </div>
  </section>

  <section class="final">
    <h2 class="rv">Stop guessing what is due.</h2>
    <a class="btn btn-main rv" href="{{CTA_LINK}}">{{CTA_TEXT}}</a>
  </section>
</main>
<footer>RemindBot — a study buddy for Google Classroom students</footer>

<script>
  // rotating word with typewriter effect
  const words = ['quiz', 'project', 'essay', 'exam', 'homework'];
  const wordEl = document.getElementById('word');
  let wi = 0, ci = words[0].length, del = true;
  setInterval(() => {
    const w = words[wi];
    if (del) { ci--; if (ci <= 0) { del = false; wi = (wi + 1) % words.length; ci = 0; } }
    else { ci++; if (ci >= words[wi].length) { del = true; } }
    wordEl.textContent = words[wi].slice(0, Math.max(ci, 0)) || '\\u00a0';
  }, 130);

  // ticking deadline clock
  let secs = 2 * 3600 + 14 * 60 + 9;
  const pad = n => String(n).padStart(2, '0');
  setInterval(() => {
    secs = secs > 0 ? secs - 1 : 3 * 3600;
    document.getElementById('count').textContent = pad(Math.floor(secs / 3600)) + ':' + pad(Math.floor(secs % 3600 / 60)) + ':' + pad(secs % 60);
  }, 1000);

  // looping chat demo
  const script = [
    ['bot', '👋 Hi! I am RemindBot, your study buddy. Type <b>reminder</b> to see what is due.'],
    ['me', 'reminder'],
    ['bot', '⏰ Next up: Science lab report, due tomorrow 11:59 PM'],
    ['bot', '1️⃣ Next deadline<br>2️⃣ My checklist<br>3️⃣ My notes'],
    ['me', '2'],
    ['bot', '📝 1. ⬜ Read chapter 4<br>2. ✅ Math worksheet']
  ];
  const box = document.getElementById('msgs');
  let si = 0;
  function nextMsg() {
    if (si >= script.length) { setTimeout(() => { box.innerHTML = ''; si = 0; nextMsg(); }, 3500); return; }
    const [who, html] = script[si++];
    const d = document.createElement('div');
    d.className = 'm ' + who;
    d.innerHTML = html;
    box.appendChild(d);
    setTimeout(nextMsg, who === 'me' ? 900 : 1700);
  }
  nextMsg();

  // reveal on scroll
  const io = new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting) { e.target.classList.add('on'); io.unobserve(e.target); } }), { threshold: .15 });
  document.querySelectorAll('.rv').forEach(el => io.observe(el));
</script>
</body>
</html>
""";
}