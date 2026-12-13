package bot;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Checks every 15 minutes and sends each reminder once: 24h before, 3h before, and just overdue. */
final class Reminders {
    private Reminders() {}

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final long HOUR = 3600_000L;

    static void start() {
        ScheduledExecutorService ses = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "reminders");
            t.setDaemon(true);
            return t;
        });
        ses.scheduleWithFixedDelay(() -> {
            try { run(); } catch (Throwable t) { System.err.println("[Reminders] " + t); }
        }, 2, 15, TimeUnit.MINUTES);
    }

    static void run() {
        if (!RUNNING.compareAndSet(false, true)) return;
        try {
            int hour = ZonedDateTime.now(Util.MANILA).getHour();
            if (hour >= 22 || hour < 7) return;               // quiet hours: 10 PM - 7 AM Manila
            for (Store.Student s : Store.all()) {
                if (s.psid == null || !s.remindersEnabled || s.needsRelogin
                        || s.snoozedUntil > System.currentTimeMillis()) continue;
                try {
                    remind(s);
                } catch (Exception e) {
                    System.err.println("[Reminder] " + s.name + ": " + e.getMessage());
                }
            }
        } finally {
            RUNNING.set(false);
        }
    }

    private static void remind(Store.Student s) {
        List<Task> tasks = Google.pending(s);                 // done work is already filtered out here
        long now = System.currentTimeMillis();
        List<Task> chosen = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (Task t : tasks) {
            if (t.due() == null) continue;
            long ms = t.due().toEpochMilli() - now;
            String stage = null;
            if (ms < 0 && ms > -24 * HOUR) stage = "overdue";
            else if (ms >= 0 && ms <= 3 * HOUR) stage = "3h";
            else if (ms > 3 * HOUR && ms <= 24 * HOUR) stage = "24h";
            if (stage == null) continue;
            String key = s.id + "|" + t.id() + "|" + stage;
            if (!Store.wasSent(key)) { chosen.add(t); keys.add(key); }
        }
        if (chosen.isEmpty()) return;

        StringBuilder lines = new StringBuilder();
        for (Task t : chosen) lines.append(Util.taskLine(t)).append('\n');
        String text = Ai.write(s, tasks,
                "[SYSTEM EVENT] Send a friendly proactive reminder (max 3 sentences) about ONLY these tasks:\n" + lines
                        + "Encourage them without nagging.",
                "Hey " + Util.firstName(s.name) + "! Reminder \uD83D\uDCCC\n" + lines);

        Facebook.send(s.psid, text, "UPDATE", true);          // throws if Messenger blocks it (24h window)
        Store.addMsg(s.id, "assistant", text);
        for (String k : keys) Store.markSent(k);
        System.out.println("[Reminder] sent to " + s.name + " (" + chosen.size() + " task(s))");
    }
}
