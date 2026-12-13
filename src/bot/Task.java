package bot;

import java.time.Instant;

record Task(String id, String course, String title, Instant due, String link) {}
