package bot;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class Util {
    private Util() {}

    static final ZoneId MANILA = ZoneId.of("Asia/Manila");
    private static final DateTimeFormatter F =
            DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.ENGLISH).withZone(MANILA);
    private static final SecureRandom RNG = new SecureRandom();

    private static final Pattern BISAYA = Pattern.compile(
            "\\b(unsa|ngano|nganong|kanus-a|pila|wala|gyud|kaayo|salamat|sige|maayo|dili|nako|nimo|"
            + "tika|akoa|iyang|atong|kanang|kini|kana|diri|didto|unya|karon|bisan|buhaton|unsaon|"
            + "naa|ug|og|kay|gani|daw|grabe|kapoy|lingaw|adto|balik|gawas|pahibalo|ka)\\b",
            Pattern.CASE_INSENSITIVE);

    static boolean bisaya(String text) {
        return text != null && BISAYA.matcher(text).find();
    }

    static boolean bisaya(Store.Student s) {
        if (s == null) return false;
        for (String[] m : Store.history(s.id, 12)) {
            if ("user".equals(m[0]) && bisaya(m[1])) return true;
        }
        return false;
    }

    static String rand(int bytes) {
        byte[] b = new byte[bytes];
        RNG.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    static String fmt(Instant i) { return i == null ? "no due date" : F.format(i); }

    static String nowManila() { return F.format(Instant.now()); }

    static String firstName(String name) {
        if (name == null || name.isBlank()) return "there";
        return name.trim().split("\\s+")[0];
    }

    static String taskLine(Task t) {
        String due = t.due() == null ? "no due date"
                : "due " + fmt(t.due()) + (t.due().isBefore(Instant.now()) ? " [OVERDUE]" : "");
        return "- " + t.title() + " (" + t.course() + ") - " + due;
    }

    static String urlEnc(String s) { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    static boolean safeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    static String hmacHex(String key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String sign(String value) {
        return value + "." + hmacHex(Config.SESSION_SECRET, value.getBytes(StandardCharsets.UTF_8));
    }

    static String unsign(String signed) {
        if (signed == null) return null;
        int dot = signed.lastIndexOf('.');
        if (dot < 1) return null;
        String value = signed.substring(0, dot);
        return safeEquals(sign(value), signed) ? value : null;
    }

    private static SecretKeySpec key() throws Exception {
        byte[] k = MessageDigest.getInstance("SHA-256").digest(Config.SESSION_SECRET.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(k, "AES");
    }

    static String enc(String plain) {
        try {
            byte[] iv = new byte[12];
            RNG.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            return Base64.getEncoder().encodeToString(all);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String dec(String encrypted) {
        try {
            byte[] all = Base64.getDecoder().decode(encrypted);
            byte[] iv = Arrays.copyOfRange(all, 0, 12);
            byte[] ct = Arrays.copyOfRange(all, 12, all.length);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot decrypt token (did SESSION_SECRET change?)", e);
        }
    }
}
