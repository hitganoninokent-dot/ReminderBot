package bot;

/** Built-in landing page, used when landing.html can't be found (e.g. on Render). */
final class LandingPage {
    private LandingPage() {}

    static final String HTML = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>RemindBot — You're all set</title>
              <style>
                :root { --ink:#1e2a4a; --paper:#fbfaf6; --line:#d9e2f1; --blue:#2f5bd3; --margin:#e0607e; --soft:#5d6b8a; --ok:#e6f6ec; --okInk:#1f6b3d; }
                * { box-sizing: border-box; }
                body { margin:0; font-family: "Segoe UI", system-ui, -apple-system, sans-serif; color:var(--ink);
                       background: var(--paper) repeating-linear-gradient(transparent 0 31px, var(--line) 31px 32px); min-height:100vh; }
                main { max-width:560px; margin:0 auto; padding:40px 20px 56px 44px; border-left:2px solid var(--margin); background:rgba(251,250,246,.92); min-height:100vh; }
                h1 { font-size:28px; margin:0 0 6px; }
                p { line-height:1.55; }
                .sub { color:var(--soft); margin:0 0 28px; }
                .time { font-size:64px; font-weight:700; letter-spacing:-1px; line-height:1; margin:4px 0 8px; color:var(--blue); }
                .note { color:var(--soft); font-size:14px; margin:0 0 20px; }
                .toast { background:var(--ok); color:var(--okInk); padding:10px 14px; border-radius:8px; margin-bottom:20px; font-size:14px; }
                section { margin:34px 0 0; }
                h2 { font-size:17px; margin:0 0 10px; }
                form { display:flex; gap:10px; }
                input[type=time] { flex:1; padding:10px 12px; font-size:16px; border:1px solid #b8c4dc; border-radius:8px; background:#fff; color:var(--ink); }
                button, .btn { padding:10px 18px; border-radius:8px; border:0; font-weight:600; font-size:15px; cursor:pointer; text-decoration:none; display:inline-block; }
                button { background:var(--ink); color:#fff; }
                .btn-msg { background:var(--blue); color:#fff; width:100%; text-align:center; padding:13px; }
                .cmds { list-style:none; padding:0; margin:0; }
                .cmds li { padding:8px 0; border-bottom:1px dashed var(--line); }
                .cmds b { display:inline-block; min-width:96px; font-family: Consolas, monospace; color:var(--blue); }
                .links a { color:var(--blue); margin-right:18px; font-size:14px; }
                :focus-visible { outline:3px solid var(--margin); outline-offset:2px; }
              </style>
            </head>
            <body>
              <main>
                <h1>You're connected</h1>
                <p class="sub">Facebook and your school Google account are linked. RemindBot will message you about your next Classroom deadline every day.</p>

                <div id="toast" class="toast" hidden>Reminder time saved.</div>

                <p class="note">Your daily reminder arrives at</p>
                <div class="time">{{REMINDER_TIME_12H}}</div>
                <p class="note">It sends automatically, even if you don't reply.</p>

                <a class="btn btn-msg" href="{{MESSENGER_URL}}" target="_blank" rel="noopener">Open Messenger</a>

                <section>
                  <h2>Change reminder time</h2>
                  <form method="POST" action="/connect/time">
                    <input type="time" name="time" value="{{REMINDER_TIME}}" required>
                    <button type="submit">Save time</button>
                  </form>
                </section>

                <section>
                  <h2>Things you can message the page</h2>
                  <ul class="cmds">
                    <li><b>due</b> Get your next deadline right now</li>
                    <li><b>reminders</b> Same as due</li>
                    <li><b>login</b> Get a new login link</li>
                  </ul>
                </section>

                <section class="links">
                  <h2>Account</h2>
                  <a href="/auth/google">Reconnect school Google</a>
                  <a href="/auth/facebook">Reconnect Facebook</a>
                </section>
              </main>
              <script>
                if ({{SAVED}}) { document.getElementById('toast').hidden = false; history.replaceState(null, '', '/landing'); }
              </script>
            </body>
            </html>
            """;
}