package bot;

import java.time.Instant;

/** One Google Classroom task the student has NOT turned in yet. */
record Task(String id, String course, String title, Instant due, String link) {}
