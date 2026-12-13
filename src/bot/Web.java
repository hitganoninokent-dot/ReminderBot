package bot;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

final class Web {
    private Web() {}

    static void send(HttpExchange x, int code, String type, byte[] body) throws IOException {
        x.getResponseHeaders().set("Content-Type", type);
        if (body.length == 0 || "HEAD".equals(x.getRequestMethod())) {
            x.sendResponseHeaders(code, -1);
            return;
        }
        x.sendResponseHeaders(code, body.length);
        try (OutputStream os = x.getResponseBody()) { os.write(body); }
    }

    static void text(HttpExchange x, int code, String s) throws IOException {
        send(x, code, "text/plain; charset=utf-8", s.getBytes(StandardCharsets.UTF_8));
    }

    static void json(HttpExchange x, int code, Object o) throws IOException {
        send(x, code, "application/json; charset=utf-8", Json.stringify(o).getBytes(StandardCharsets.UTF_8));
    }

    static void redirect(HttpExchange x, String url) throws IOException {
        x.getResponseHeaders().set("Location", url);
        x.sendResponseHeaders(302, -1);
    }

    static String cookie(HttpExchange x, String name) {
        String header = x.getRequestHeaders().getFirst("Cookie");
        if (header == null) return null;
        for (String part : header.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) return p.substring(name.length() + 1);
        }
        return null;
    }

    static void setCookie(HttpExchange x, String name, String value, int maxAgeSeconds) {
        x.getResponseHeaders().add("Set-Cookie", name + "=" + value + "; Path=/" + (maxAgeSeconds >= 0 ? "; Max-Age=" + maxAgeSeconds : "")
                + "; HttpOnly; SameSite=Lax" + (Config.SECURE ? "; Secure" : ""));
    }

    static Store.Student current(HttpExchange x) {
        return Store.byId(Util.unsign(cookie(x, "rb")));
    }

    static void serveStatic(HttpExchange x, String path) throws IOException {
        Path root = Path.of("public").toAbsolutePath().normalize();
        String rel = path.equals("/") ? "index.html" : path.substring(1);
        Path f = root.resolve(rel).normalize();
        if (!f.startsWith(root) || !Files.isRegularFile(f)) {
            text(x, 404, "Not found");
            return;
        }
        String n = f.getFileName().toString().toLowerCase();
        String type = n.endsWith(".html") ? "text/html; charset=utf-8"
                : n.endsWith(".css") ? "text/css; charset=utf-8"
                : n.endsWith(".js") ? "application/javascript; charset=utf-8"
                : n.endsWith(".png") ? "image/png"
                : n.endsWith(".svg") ? "image/svg+xml"
                : n.endsWith(".ico") ? "image/x-icon" : "application/octet-stream";
        // never let the browser reuse an old copy of the page or stylesheet
        x.getResponseHeaders().set("Cache-Control", "no-store, max-age=0");
        send(x, 200, type, Files.readAllBytes(f));
    }
}
