package bot;

/** HTML for the student login ("hall pass") page and the one-tap Messenger link page. */
public final class LoginPage {
    private LoginPage() {}

    private static final String CSS = """
            :root{--ink:#1b1f4b;--indigo:#3a3fd8;--sky:#e9ecff;--hl:#ffe14d;--pink:#ff7aa8;--mint:#5fd3a6;--paper:#f6f7ff;--soft:#6b70a3}
            *{box-sizing:border-box}
            body{margin:0;min-height:100vh;font-family:Nunito,"Segoe UI",system-ui,sans-serif;color:var(--ink);background:var(--paper);
              background-image:radial-gradient(#d6daff 1.2px,transparent 1.2px);background-size:22px 22px;padding:28px 16px 48px}
            h1,h2,.fd{font-family:Fredoka,"Segoe UI",system-ui,sans-serif}
            .wrap{max-width:520px;margin:0 auto}
            .logo{font-family:Fredoka,sans-serif;font-weight:700;font-size:22px;display:flex;align-items:center;gap:8px;margin-bottom:18px}
            .logo i{font-style:normal;background:var(--indigo);color:#fff;width:34px;height:34px;border-radius:10px;display:grid;place-items:center;transform:rotate(-8deg)}
            .pass{background:#fff;border:2px solid var(--ink);border-radius:22px;box-shadow:8px 8px 0 var(--ink);padding:26px 24px 22px;position:relative}
            .pass:before{content:"";position:absolute;top:-13px;left:50%;width:92px;height:26px;margin-left:-46px;background:var(--hl);border:2px solid var(--ink);border-radius:8px}
            h1{font-size:clamp(28px,6vw,36px);line-height:1.08;margin:8px 0 8px}
            .sub{color:var(--soft);margin:0 0 20px;line-height:1.5}
            .meter{height:14px;background:var(--sky);border-radius:999px;overflow:hidden;margin:0 0 6px}
            .meter div{height:100%;width:{{PROGRESS}}%;background:linear-gradient(90deg,var(--mint),var(--indigo));transition:width .4s}
            .meterText{font-size:13px;font-weight:700;color:var(--soft);margin:0 0 20px}
            .step{display:flex;gap:14px;align-items:center;border:2px solid var(--ink);border-radius:16px;padding:14px;margin-bottom:12px;background:var(--paper);position:relative}
            .step.done{background:#e8fbf3}
            .ico{flex:none;width:46px;height:46px;border-radius:12px;display:grid;place-items:center;font-size:22px;background:#fff;border:2px solid var(--ink)}
            .txt{flex:1;min-width:0}
            .txt b{display:block;font-family:Fredoka,sans-serif;font-size:17px}
            .txt span{font-size:13px;color:var(--soft)}
            .btn{display:inline-block;text-align:center;text-decoration:none;font-weight:700;font-size:14px;padding:10px 14px;border-radius:12px;background:var(--indigo);color:#fff;box-shadow:0 4px 0 #252aa3;white-space:nowrap}
            .btn:active{transform:translateY(3px);box-shadow:0 1px 0 #252aa3}
            .btn.alt{background:#fff;color:var(--ink);border:2px solid var(--ink);box-shadow:0 4px 0 var(--ink)}
            .stamp{flex:none;font-family:Fredoka,sans-serif;font-weight:700;font-size:13px;color:#166534;border:2px solid #166534;border-radius:8px;padding:4px 8px;transform:rotate(-6deg);background:#fff}
            .timeBox{margin-top:18px;background:var(--hl);border-radius:4px 4px 18px 4px;padding:16px;transform:rotate(-1deg)}
            .timeBox b{font-family:Fredoka,sans-serif}
            .timeBox form{display:flex;gap:8px;margin-top:8px}
            input[type=time]{flex:1;font:inherit;padding:9px 12px;border:2px solid var(--ink);border-radius:10px;background:#fff;color:var(--ink)}
            .save{font:inherit;font-weight:700;border:0;border-radius:10px;padding:9px 16px;background:var(--ink);color:#fff;cursor:pointer}
            .notice{margin-bottom:16px;padding:12px 14px;border-radius:12px;background:#e8fbf3;border:2px solid var(--mint);font-size:14px;font-weight:600}
            .note{margin:18px 0 0;font-size:13px;color:var(--soft);line-height:1.5;text-align:center}
            :focus-visible{outline:3px solid var(--pink);outline-offset:2px}
            @media(max-width:460px){.step{flex-wrap:wrap}.step .btn,.step .stamp{margin-left:60px}}
            @media(prefers-reduced-motion:reduce){*{transition:none!important}}
            """;

    private static final String FONTS = """
            <link rel="preconnect" href="https://fonts.googleapis.com">
            <link href="https://fonts.googleapis.com/css2?family=Fredoka:wght@500;600;700&family=Nunito:wght@400;600;700&display=swap" rel="stylesheet">
            """;

    public static final String LOGIN = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>RemindBot — Get your hall pass</title>
              %FONTS%
              <style>%CSS%</style>
            </head>
            <body>
              <div class="wrap">
                <div class="logo"><i>⏰</i>RemindBot</div>
                <div class="pass">
                  {{NOTICE}}
                  <h1>Get your hall pass</h1>
                  <p class="sub">Three quick stamps and your Classroom deadlines arrive in Messenger every day.</p>
                  <div class="meter"><div></div></div>
                  <p class="meterText">{{COUNT}} of 3 stamped</p>

                  <div class="step {{FB_CLS}}">
                    <div class="ico">📘</div>
                    <div class="txt"><b>Facebook</b><span>Confirms who you are</span></div>
                    {{FB_ACTION}}
                  </div>
                  <div class="step {{GG_CLS}}">
                    <div class="ico">🎓</div>
                    <div class="txt"><b>School Google</b><span>Lets us read your Classroom due dates</span></div>
                    {{GG_ACTION}}
                  </div>
                  <div class="step {{MS_CLS}}">
                    <div class="ico">💬</div>
                    <div class="txt"><b>Messenger</b><span>One tap on Get Started. No typing.</span></div>
                    {{MS_ACTION}}
                  </div>

                  <div class="timeBox">
                    <b>When should I remind you?</b>
                    <form method="POST" action="/connect/time">
                      <input type="time" name="time" value="{{TIME}}" required aria-label="Reminder time">
                      <button class="save" type="submit">Save time</button>
                    </form>
                  </div>
                  <p class="note">We only read your due dates and submission status. We never post or change anything.</p>
                </div>
              </div>
            </body>
            </html>
            """.replace("%FONTS%", FONTS).replace("%CSS%", CSS);

    public static final String LINK = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>RemindBot — Open Messenger</title>
              %FONTS%
              <style>%CSS%
                .big{display:block;width:100%;font-size:17px;padding:15px 16px;white-space:normal}
                .how{list-style:none;padding:0;margin:0 0 18px}
                .how li{display:flex;gap:12px;align-items:center;margin-bottom:10px;font-weight:600}
                .how b{flex:none;width:30px;height:30px;border-radius:50%;background:var(--hl);border:2px solid var(--ink);display:grid;place-items:center;font-family:Fredoka,sans-serif}
                .code{font-family:Fredoka,sans-serif;font-size:30px;letter-spacing:6px;font-weight:700;text-align:center;background:var(--sky);border:2px dashed var(--indigo);border-radius:12px;padding:12px;margin:10px 0;user-select:all}
                details{margin-top:18px;font-size:14px;color:var(--soft)}
                summary{cursor:pointer;font-weight:700}
                .status{margin-top:16px;text-align:center;font-weight:700;background:#fff3a6;border-radius:12px;padding:10px;font-size:14px}
              </style>
            </head>
            <body>
              <div class="wrap">
                <div class="logo"><i>⏰</i>RemindBot</div>
                <div class="pass">
                  <h1>Last stamp: Messenger</h1>
                  <p class="sub">Facebook only lets a page message you after you open the chat once. That is one tap.</p>
                  <ul class="how">
                    <li><b>1</b>Press the button below</li>
                    <li><b>2</b>In Messenger, tap <u>Get Started</u></li>
                    <li><b>3</b>Come back here. This page updates by itself.</li>
                  </ul>
                  <a class="btn big" href="{{OPEN_URL}}" target="_blank" rel="noopener">Open Messenger</a>
                  <div class="status" id="status">Waiting for you to tap Get Started…</div>
                  <details>
                    <summary>Button did not work? Use a code instead</summary>
                    <p>Open the page chat and send this code as a message:</p>
                    <div class="code">{{CODE}}</div>
                  </details>
                  <p class="note"><a href="/">Back to the hall pass</a></p>
                </div>
              </div>
              <script>
                setInterval(function () {
                  fetch('/messenger-status').then(function (r) { return r.text(); }).then(function (t) {
                    if (t.trim() === 'linked') { location.href = '/'; }
                  }).catch(function () {});
                }, 2500);
              </script>
            </body>
            </html>
            """.replace("%FONTS%", FONTS).replace("%CSS%", CSS);
}