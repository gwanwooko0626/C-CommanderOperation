import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

public class Homepage {

    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String SUPABASE_URL = System.getenv().getOrDefault("SUPABASE_URL", "");
    private static final String SUPABASE_KEY = System.getenv().getOrDefault("SUPABASE_KEY", "");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    private static String latestNotice = "v0.1.0 Update: CommanderOperation 24/7 Server Active!";
    private static String latestVersion = "v0.1.0";

    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();
    private static final List<int[]> telemetryHistory = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> chatMessages = Collections.synchronizedList(new ArrayList<>());
    private static final Map<String, String> verifiedUsers = new ConcurrentHashMap<>();

    public static void main(String[] args) throws Exception {
        loadFromSupabase();
        activeSessions.put("Admin_Commander(Me)", "COMMANDING");
        activeSessions.put("PODO_Advisor", "COMMUNITY");
        activeSessions.put("Tactician_K", "COMMANDING");
        telemetryHistory.add(new int[]{42, 18, 24});
        telemetryHistory.add(new int[]{55, 24, 31});

        if (chatMessages.isEmpty()) {
            chatMessages.add(new String[]{"전략 & 컨설팅", "Tactician_K [TDS MASTER]", "후반에는 딜러 풀업보다 DJ와 커맨더 3레벨 먼저 맞추는 게 총 DPS가 높습니다."});
            chatMessages.add(new String[]{"Talking with Pro", "PODO_Advisor [TDS MASTER | 2026 LEGEND]", "하드코어 25웨이브 전에 은신 감지 타워 평균 티어를 3 이상 유지하세요."});
        }

        ScheduledExecutorService exec = Executors.newScheduledThreadPool(2);
        exec.scheduleAtFixedRate(() -> {
            if (ZonedDateTime.now(KST).getHour() == 0 && ZonedDateTime.now(KST).getMinute() == 0) chatMessages.clear();
        }, 1, 1, TimeUnit.MINUTES);

        exec.scheduleAtFixedRate(() -> {
            int t = activeSessions.size();
            int c = (int) activeSessions.values().stream().filter(v -> v.equals("COMMUNITY")).count();
            telemetryHistory.add(new int[]{t, c, t - c});
            if (telemetryHistory.size() > 15) telemetryHistory.remove(0);
        }, 5, 5, TimeUnit.SECONDS);

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/", ex -> send(ex, "text/html; charset=UTF-8", getWebPage()));
        server.createContext("/api/heartbeat", Homepage::heartbeat);
        server.createContext("/api/telemetry", Homepage::telemetry);
        server.createContext("/api/notice", Homepage::notice);
        server.createContext("/api/chat", Homepage::chat);
        server.createContext("/api/roblox/verify", Homepage::robloxVerify);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Server ONLINE on port " + PORT);
    }

    private static void syncToSupabase(String key, String val) {
        if (SUPABASE_URL.isEmpty() || SUPABASE_KEY.isEmpty()) return;
        CompletableFuture.runAsync(() -> {
            try {
                String payload = "{\"key\":\"" + key + "\",\"value\":\"" + val.replace("\"", "'") + "\"}";
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(SUPABASE_URL + "/rest/v1/commander_store"))
                    .header("apikey", SUPABASE_KEY)
                    .header("Authorization", "Bearer " + SUPABASE_KEY)
                    .header("Content-Type", "application/json")
                    .header("Prefer", "resolution=merge-duplicates")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
                HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            } catch (Exception ignored) {}
        });
    }

    private static void loadFromSupabase() {
        if (SUPABASE_URL.isEmpty() || SUPABASE_KEY.isEmpty()) return;
        try {
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(SUPABASE_URL + "/rest/v1/commander_store?select=key,value"))
                .header("apikey", SUPABASE_KEY)
                .header("Authorization", "Bearer " + SUPABASE_KEY)
                .GET().build();
            String res = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).body();
            Matcher m = Pattern.compile("\"key\":\"([^\"]+)\",\"value\":\"([^\"]+)\"").matcher(res);
            while (m.find()) {
                String k = m.group(1), v = m.group(2);
                if (k.equals("latest_notice")) latestNotice = v;
                else if (k.equals("latest_version")) latestVersion = v;
                else if (k.startsWith("user_")) verifiedUsers.put(k.substring(5), v);
            }
        } catch (Exception ignored) {}
    }

    private static void robloxVerify(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String username = parseParam(body, "username").toLowerCase();
        if (!username.isEmpty()) {
            verifiedUsers.put(username, "VERIFIED");
            syncToSupabase("user_" + username, "VERIFIED");
        }
        send(ex, "application/json; charset=UTF-8", "{\"ok\":true}");
    }

    private static String parseParam(String body, String key) {
        for (String p : body.split("&")) {
            String[] kv = p.split("=");
            if (kv.length == 2 && kv[0].equals(key)) return URLDecoder.decode(kv[1], StandardCharsets.UTF_8).trim();
        }
        return "";
    }

    private static void heartbeat(HttpExchange ex) throws IOException {
        String q = ex.getRequestURI().getQuery();
        if (q != null) {
            String u = parseParam(q, "user");
            String s = parseParam(q, "status");
            if (!u.isEmpty()) activeSessions.put(u, s.isEmpty() ? "COMMANDING" : s);
        }
        send(ex, "application/json", "{\"ok\":true}");
    }

    private static void telemetry(HttpExchange ex) throws IOException {
        int t = activeSessions.size();
        int c = (int) activeSessions.values().stream().filter(v -> v.equals("COMMUNITY")).count();
        StringBuilder h = new StringBuilder("[");
        synchronized (telemetryHistory) {
            for (int i = 0; i < telemetryHistory.size(); i++) {
                int[] a = telemetryHistory.get(i);
                h.append("[").append(a[0]).append(",").append(a[1]).append(",").append(a[2]).append("]");
                if (i < telemetryHistory.size() - 1) h.append(",");
            }
        }
        h.append("]");
        send(ex, "application/json; charset=UTF-8",
            "{\"total\":" + t + ",\"community\":" + c + ",\"commanding\":" + (t - c)
            + ",\"notice\":\"" + latestNotice + "\",\"version\":\"" + latestVersion + "\",\"history\":" + h + "}");
    }

    private static void notice(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String v = parseParam(body, "version");
            String n = parseParam(body, "notice");
            if (!v.isEmpty()) { latestVersion = v; syncToSupabase("latest_version", v); }
            if (!n.isEmpty()) { latestNotice = n; syncToSupabase("latest_notice", n); }
        }
        send(ex, "application/json", "{\"ok\":true}");
    }

    private static void chat(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String r = parseParam(body, "room");
            String u = parseParam(body, "user");
            String m = parseParam(body, "msg");
            if (!m.isEmpty()) chatMessages.add(new String[]{r.isEmpty() ? "전략 & 컨설팅" : r, u.isEmpty() ? "Commander" : u, m});
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (chatMessages) {
            for (int i = 0; i < chatMessages.size(); i++) {
                String[] m = chatMessages.get(i);
                sb.append("{\"room\":\"").append(m[0]).append("\",\"user\":\"").append(m[1]).append("\",\"msg\":\"").append(m[2]).append("\"}");
                if (i < chatMessages.size() - 1) sb.append(",");
            }
        }
        sb.append("]");
        send(ex, "application/json; charset=UTF-8", sb.toString());
    }

    private static void send(HttpExchange ex, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    private static String getWebPage() {
        try {
            return Files.readString(Paths.get("index.html"), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "<h1>index.html not found</h1>";
        }
    }
}
