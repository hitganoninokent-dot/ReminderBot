package bot;

/**
 * Login page shown after "Get started".
 * Tokens: {{NOTICE}} {{PROGRESS}} {{FB_STATUS}} {{FB_BTN}} {{GG_STATUS}} {{GG_BTN}}
 *         {{TIME}} {{LOCKED}} {{CONTINUE}}
 */
final class ConnectPage {
    private ConnectPage() {}

    static final String HTML = """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>RemindBot — Connect your accounts</title>
<link href="https://fonts.googleapis.com/css2?family=Bricolage+Grotesque:opsz,wght@12..96,800&family=Figtree:wght@400;600&display=swap" rel="stylesheet">
<style>
  :root { --night:#0a1030; --ink:#141d4a; --chalk:#e8ecff; --mute:#a3adda; --hi:#ffd84a; --mint:#5be3b0; --coral:#ff6b6b;
          --display:'Bricolage Grotesque','Trebuchet MS',system-ui,sans-serif; --body:'Figtree',system-ui,-apple-system,'Segoe UI',sans-serif; }
  * { box-sizing: border-box; margin: 0; }
  body { background: radial-gradient(60% 50% at 85% 0%, rgba(124,196,255,.18), transparent 70%), var(--night); color: var(--chalk); font-family: var(--body); min-height: 100vh; padding: 28px 16px 50px; }
  :focus-visible { outline: 3px solid var(--hi); outline-offset: 3px; }
  .wrap { max-width: 520px; margin: 0 auto; }
  .back { color: var(--mute); text-decoration: none; font-size: 14px; }
  h1 { font-family: var(--display); font-size: 34px; margin: 14px 0 6px; line-height: 1.1; }
  .sub { color: var(--mute); margin-bottom: 18px; }
  .bar { height: 10px; border-radius: 99px; background: rgba(232,236,255,.1); overflow: hidden; margin-bottom: 22px; }
  .bar i { display: block; height: 100%; background: linear-gradient(90deg, var(--hi), var(--mint)); border-radius: 99px; transition: width .8s ease; width: 0; }
  .step { background: var(--ink); border: 1px solid rgba(232,236,255,.12); border-radius: 20px; padding: 18px; margin-bottom: 14px; }
  .top { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 12px; }
  .top b { font-size: 17px; }
  .pill { font-size: 12.5px; font-weight: 600; padding: 4px 11px; border-radius: 99px; }
  .ok { background: rgba(91,227,176,.18); color: var(--mint); }
  .wait { background: rgba(255,216,74,.16); color: var(--hi); }
  .btn { display: block; text-align: center; text-decoration: none; font-weight: 600; border-radius: 12px; padding: 12px 14px; }
  .fb { background: #1877f2; color: #fff; }
  .gg { background: #fff; color: #1f2937; }
  .go { background: var(--hi); color: var(--night); font-size: 18px; box-shadow: 0 5px 0 #b8941a; margin-top: 4px; }
  .btn:hover { filter: brightness(1.08); }
  form { display: flex; gap: 10px; }
  input[type=time] { flex: 1; padding: 10px 12px; border-radius: 10px; border: 1px solid rgba(232,236,255,.25); background: var(--night); color: var(--chalk); font-size: 16px; }
  .save { padding: 10px 18px; border: 0; border-radius: 10px; background: var(--chalk); color: var(--night); font-weight: 600; cursor: pointer; }
  .locked { opacity: .5; }
  .hint { color: var(--mute); text-align: center; font-size: 14px; margin-top: 8px; }
  .notice { background: rgba(91,227,176,.12); border: 1px solid rgba(91,227,176,.4); color: var(--mint); padding: 11px 14px; border-radius: 12px; margin-bottom: 14px; font-size: 14px; }
  .why { color: var(--mute); font-size: 13.5px; margin-top: 8px; }
</style>
</head>
<body>
<div class="wrap">
  <a class="back" href="/">Back to welcome</a>
  <h1>Connect your accounts</h1>
  <p class="sub">Both logins are required. Facebook lets the bot message you, Google lets it read your Classroom deadlines.</p>
  <div class="bar"><i style="width: {{PROGRESS}}%"></i></div>
  {{NOTICE}}

  <div class="step">
    <div class="top"><b>Facebook account</b>{{FB_STATUS}}</div>
    <a class="btn fb" href="/auth/facebook">{{FB_BTN}}</a>
    <p class="why">Tip: send "login" to the bot on Messenger and open the link it gives you to sync Messenger and the website perfectly.</p>
  </div>

  <div class="step">
    <div class="top"><b>School Google account</b>{{GG_STATUS}}</div>
    <a class="btn gg" href="/auth/google">{{GG_BTN}}</a>
  </div>

  <div class="step {{LOCKED_CLASS}}">
    <div class="top"><b>Reminder time</b></div>
    <form method="POST" action="/connect/time">
      <input type="hidden" name="next" value="connect">
      <input type="time" name="time" value="{{TIME}}" required {{LOCKED}}>
      <button class="save" type="submit" {{LOCKED}}>Save time</button>
    </form>
  </div>

  {{CONTINUE}}
</div>
</body>
</html>
""";
}