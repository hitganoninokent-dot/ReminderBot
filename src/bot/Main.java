package bot;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.Executors;

public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        Store.init();
        int port = Integer.parseInt(Config.PORT);

        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/", Main::route);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();

        System.out.println("Server running at " + Config.BASE_URL + " on port " + port
                + " (timezone Asia/Manila, now " + Util.nowManila() + ")");

        System.out.println("Serving web pages from: " + java.nio.file.Path.of("public").toAbsolutePath());
        Thread.startVirtualThread(Facebook::setupProfile);
        Reminders.start();
        Runtime.getRuntime().addShutdownHook(new Thread(Store::flushNow));
    }

    private static void route(HttpExchange x) {
        try {
            String path = x.getRequestURI().getPath();
            String method = x.getRequestMethod();
            Map<String, String> q = Http.query(x.getRequestURI().getRawQuery());

            switch (path) {
                case "/health" -> Web.text(x, 200, "ok");
                case "/auth/google" -> Routes.googleLogin(x);
                case "/auth/google/callback" -> Routes.googleCallback(x, q);
                case "/auth/facebook" -> Routes.facebookLogin(x);
                case "/auth/facebook/callback" -> Routes.facebookCallback(x, q);
                case "/go/messenger" -> Routes.goMessenger(x);
                case "/api/me" -> Routes.me(x);
                case "/api/tasks" -> Routes.tasks(x);
                case "/api/logout" -> Routes.logout(x);
                case "/api/cron/run" -> Routes.cron(x, q);
                case "/webhook" -> {
                    if ("POST".equals(method)) Routes.webhookReceive(x);
                    else Routes.webhookVerify(x, q);
                }
                default -> Web.serveStatic(x, path);
            }
        } catch (Throwable t) {
            System.err.println("[Error] " + t);
            try { Web.text(x, 500, "Server error"); } catch (Exception ignored) { }
        } finally {
            x.close();
        }
    }
}
