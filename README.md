# ReminderBot (plain Java, no libraries)

Student signs in with Google → connects Facebook → taps **Open Messenger → Get Started** → Remi (AI) chats and reminds
them about Google Classroom work that is **not turned in yet**.

## Where every file goes

```
ReminderBot/                 <- your GitHub repo (root)
├─ Dockerfile                <- replaces your old Dockerfile
├─ .gitignore
├─ src/bot/                  <- ALL .java files (Main, Config, Util, Http, Json, Store, Google,
│                               Facebook, Ai, Chat, Reminders, Web, Routes, Task)
└─ public/                   <- index.html, dashboard.html, privacy.html, style.css
```
Your own `Json.java` is included unchanged. **Delete your old .java files** first, or Render will fail with
"duplicate class" errors.

---
## STEP 1 - Free database (Supabase)  [5 min]
Render's free disk is erased on every redeploy, so student logins would be lost. Supabase keeps them.
1. supabase.com → sign up → **New project** (any name, pick the closest region, set a password).
2. Left menu **SQL Editor** → **New query** → paste → **Run**:
   ```sql
   create table bot_state (id int primary key, data text);
   alter table bot_state enable row level security;
   ```
3. **Project Settings → API** (or "Data API"). Copy:
   - **Project URL** → this is `SUPABASE_URL`
   - the **service_role** key (or "secret" key) → this is `SUPABASE_KEY`  (keep it private!)

## STEP 2 - Google  [10 min]
1. console.cloud.google.com → top bar **Select a project → New project** → create it.
2. **APIs & Services → Library** → search **Google Classroom API** → **Enable**.
3. **APIs & Services → OAuth consent screen** (or "Google Auth Platform"):
   - User type **External**, fill app name + your email.
   - **Scopes** → add: `.../auth/classroom.courses.readonly`, `.../auth/classroom.coursework.me.readonly`,
     `.../auth/classroom.student-submissions.me.readonly` (plus email/profile/openid).
   - **Test users** → add the Gmail of every student who will try it (while the app is in "Testing", only they can sign in).
4. **Credentials → Create credentials → OAuth client ID → Web application**.
   - **Authorized redirect URI**: `https://reminderbot-nlvl.onrender.com/auth/google/callback`
   - Copy **Client ID** → `GOOGLE_CLIENT_ID`, **Client secret** → `GOOGLE_CLIENT_SECRET`.

## STEP 3 - Messenger / Facebook (Meta)  [15 min]
1. developers.facebook.com → your app → **Add product**: **Facebook Login** and **Messenger**.
2. **Facebook Login → Settings** → *Valid OAuth Redirect URIs*:
   `https://reminderbot-nlvl.onrender.com/auth/facebook/callback` → Save.
3. **App settings → Basic**: copy **App ID** → `FB_APP_ID`, **App secret** → `FB_APP_SECRET`.
   Also set **Privacy Policy URL** = `https://reminderbot-nlvl.onrender.com/privacy.html`.
4. **Messenger → Webhooks** (Messenger API settings):
   - Callback URL: `https://reminderbot-nlvl.onrender.com/webhook`
   - Verify token: any word you choose (example `reminderbot_verify`) → this is `VERIFY_TOKEN`
   - Click **Verify and save** (do this AFTER Render is deployed with the same VERIFY_TOKEN - Step 6).
   - Attach your Facebook **Page** and subscribe to: `messages`, `messaging_postbacks`, `messaging_referrals`.
5. `FB_PAGE` = your Page username (the part in `facebook.com/YOURPAGE`) or the numeric Page ID.
6. **Page access token that does NOT expire** (fixes "Session has expired"):
   1. developers.facebook.com/tools/explorer → choose your app → **Generate Access Token**
      with permissions `pages_show_list` and `pages_messaging`.
   2. Open the **Access Token Debugger** (developers.facebook.com/tools/debug/accesstoken), paste it, click
      **Extend Access Token** → copy the long-lived user token.
   3. Back in Graph API Explorer, paste that long-lived token, call `me/accounts`. Copy the `access_token` of YOUR page.
   4. Paste that page token into the debugger: it should say **Expires: Never**. This is `PAGE_ACCESS_TOKEN`.
7. While the app is in **Development mode**, only people with a role can use it: **App roles → Roles → Add Testers**
   (students must accept the invite). For everyone else you need App Review for `pages_messaging` and **Live** mode.

## STEP 4 - AI key  [2 min]
console.anthropic.com → **API keys → Create key** → `ANTHROPIC_API_KEY`. Add a small credit and set a spending limit:
every chat reply uses the API (the default small model is cheap).

## STEP 5 - GitHub  [5 min]
On your computer, unzip this project somewhere (example `Desktop\reminderbot-plain-java`). Then open a terminal
(IntelliJ Terminal works) in your **old ReminderBot repo folder** and run:
```
git pull
git rm -r -q .
```
Copy EVERYTHING from the unzipped folder into the repo folder (include the hidden `.gitignore`), then:
```
git add -A
git commit -m "New plain Java version"
git push
```
Render will start building automatically.

## STEP 6 - Render  [10 min]
Your service is already Docker, so keep it.
1. Render → **ReminderBot → Settings**: *Dockerfile Path* `./Dockerfile`, *Root Directory* empty,
   *Health Check Path* `/health`.
2. **Environment** → add these (delete old variables you no longer use):

| Name | Value |
|---|---|
| BASE_URL | https://reminderbot-nlvl.onrender.com |
| SESSION_SECRET | any long random text (never change it later) |
| GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET | from Step 2 |
| FB_APP_ID / FB_APP_SECRET | from Step 3 |
| FB_PAGE | your Page username or ID |
| PAGE_ACCESS_TOKEN | the never-expiring page token |
| VERIFY_TOKEN | same word as in the Meta webhook |
| ANTHROPIC_API_KEY | from Step 4 |
| SUPABASE_URL / SUPABASE_KEY | from Step 1 |
| CRON_SECRET | any random password (for the pinger) |
| BOT_NAME (optional) | Remi |

3. Save → Render redeploys. In **Logs** you should see:
   `[Store] Using Supabase database.` then `Server running at ...` then `[Setup] Get Started button ready`.
4. Now go back to Meta (Step 3.4) and click **Verify and save** on the webhook.

## STEP 7 - Keep it awake (free)  [3 min]
Render's free plan sleeps after 15 minutes. At cron-job.org create a job: URL
`https://reminderbot-nlvl.onrender.com/api/cron/run?key=YOUR_CRON_SECRET`, every **10 minutes**.
It keeps the server awake and also triggers the reminder check.

## STEP 8 - Test
1. Open your site → **Sign in with Google** (use a Test user account).
2. Dashboard → **Connect Facebook** → **Open Messenger** → tap **Get Started**.
3. Remi should send a welcome message. Ask "what's due?".

## Troubleshooting
| Log message | Meaning |
|---|---|
| `Messenger 400 ... Session has expired` | Page token expired - redo Step 3.6 |
| `Messenger 400 ... outside of allowed window` | Student's last message was over 24h ago (Messenger rule). Reminder is retried next run |
| `Classroom API 403` | Classroom API not enabled, or the scopes were not added in Step 2 |
| `Supabase 404 / relation does not exist` | Run the SQL in Step 1 |
| `redirect_uri_mismatch` | Redirect URI in Google/Meta must match BASE_URL exactly |
| Student can't sign in with Google | Add their email under Test users (Step 2.3) |
