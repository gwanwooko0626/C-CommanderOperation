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

    // 1번: Supabase 영구 DB 환경 변수 (Render에 등록 시 자동 연동, 미등록 시 메모리 폴백)
    private static final String SUPABASE_URL = System.getenv().getOrDefault("SUPABASE_URL", "");
    private static final String SUPABASE_KEY = System.getenv().getOrDefault("SUPABASE_KEY", "");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    private static String latestNotice = "v0.1.0 Update: Roblox Real-Account Verification & 24/7 Cloud DB Active!";
    private static String latestVersion = "v0.1.0";

    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();
    private static final List<int[]> telemetryHistory = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> chatMessages = Collections.synchronizedList(new ArrayList<>());
    private static final Map<String, String> pendingVerifyCodes = new ConcurrentHashMap<>();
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
            if (ZonedDateTime.now(KST).getHour() == 0 && ZonedDateTime.now(KST).getMinute() == 0) {
                chatMessages.clear();
                syncToSupabase("chat_count", "0");
            }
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
        server.createContext("/api/roblox/lookup", Homepage::robloxLookup);
        server.createContext("/api/roblox/verify", Homepage::robloxVerify);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("CommanderOperation Server ONLINE on port " + PORT);
    }

    // ---------------- [1번 기능] Supabase 영구 DB 동기화 ----------------
    private static void syncToSupabase(String key, String val) {
        if (SUPABASE_URL.isEmpty() || SUPABASE_KEY.isEmpty()) return;
        CompletableFuture.runAsync(() -> {
            try {
                String payload = "{\"key\":\"" + key + "\",\"value\":\"" + jsonEscape(val) + "\"}";
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(SUPABASE_URL + "/rest/v1/commander_store"))
                    .header("apikey", SUPABASE_KEY)
                    .header("Authorization", "Bearer " + SUPABASE_KEY)
                    .header("Content-Type", "application/json")
                    .header("Prefer", "resolution=merge-duplicates")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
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

    // ---------------- [2번 기능] 로블록스 공식 API 계정 조회 & 인증 코드 발급 ----------------
    private static void robloxLookup(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String username = parseParam(body, "username").trim();
        if (username.isEmpty()) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"닉네임을 입력하세요.\"}");
            return;
        }
        try {
            String safeName = jsonEscape(username);
            String reqJson = "{\"usernames\":[\"" + safeName + "\"],\"excludeBannedUsers\":true}";
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://users.roblox.com/v1/usernames/users"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(reqJson))
                .build();
            HttpResponse<String> response = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            String resp = response.body();
            Matcher idM = Pattern.compile("\"id\":(\\d+)").matcher(resp);
            Matcher nameM = Pattern.compile("\"name\":\"([^\"]+)\"").matcher(resp);
            if (idM.find() && nameM.find()) {
                String userId = idM.group(1);
                String realName = nameM.group(1);
                String code = "CMD-" + (1000 + new Random().nextInt(9000));
                pendingVerifyCodes.put(realName.toLowerCase(Locale.ROOT), userId + ":" + code);
                send(ex, "application/json; charset=UTF-8",
                    "{\"ok\":true,\"userId\":\"" + userId + "\",\"username\":\"" + jsonEscape(realName) + "\",\"code\":\"" + code + "\"}");
            } else {
                send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"존재하지 않는 로블록스 계정입니다.\"}");
            }
        } catch (Exception e) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"로블록스 API 통신 지연. 다시 시도하세요.\"}");
        }
    }

    // ---------------- [2번 기능] 프로필 소개글 코드 확인 & 보유 뱃지 기반 티어 자동 판정 ----------------
    private static void robloxVerify(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String username = parseParam(body, "username").toLowerCase(Locale.ROOT);
        String info = pendingVerifyCodes.get(username);
        if (info == null) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"먼저 계정 조회를 진행하세요.\"}");
            return;
        }
        String[] parts = info.split(":", 2);
        String userId = parts[0], expectedCode = parts[1];

        try {
            HttpRequest profReq = HttpRequest.newBuilder()
                .uri(URI.create("https://users.roblox.com/v1/users/" + userId))
                .GET().build();
            String profBody = HTTP.send(profReq, HttpResponse.BodyHandlers.ofString()).body();
            if (!profBody.contains(expectedCode)) {
                send(ex, "application/json; charset=UTF-8",
                    "{\"ok\":false,\"msg\":\"프로필 소개글(About)에서 코드 [" + expectedCode + "]가 확인되지 않았습니다.\"}");
                return;
            }

            HttpRequest badgeReq = HttpRequest.newBuilder()
                .uri(URI.create("https://badges.roblox.com/v1/users/" + userId + "/badges?limit=100&sortOrder=Desc"))
                .GET().build();
            String badgeBody = HTTP.send(badgeReq, HttpResponse.BodyHandlers.ofString()).body().toLowerCase(Locale.ROOT);
            int proBadges = 0;
            for (String kw : new String[]{"fallen", "hardcore", "void", "endless", "nightmare", "triumph", "expert", "juggernaut", "clock"}) {
                if (badgeBody.contains(kw)) proBadges++;
            }
            String tier = proBadges >= 3 ? "MASTER (고수 리그)" : (proBadges >= 1 ? "VETERAN (중수 리그)" : "ROOKIE (초보 리그)");

            verifiedUsers.put(username, tier);
            pendingVerifyCodes.remove(username);
            syncToSupabase("user_" + username, tier);
            send(ex, "application/json; charset=UTF-8",
                "{\"ok\":true,\"tier\":\"" + jsonEscape(tier) + "\",\"badges\":" + proBadges + "}");
        } catch (Exception e) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"로블록스 인증 확인 중 통신 오류가 발생했습니다.\"}");
        }
    }

    private static void heartbeat(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String name = parseParam(body, "name").trim();
        if (!name.isEmpty()) activeSessions.put(name, parseParam(body, "mode").trim().isEmpty() ? "COMMUNITY" : parseParam(body, "mode").trim());
        send(ex, "application/json; charset=UTF-8", "{\"ok\":true,\"sessions\":" + activeSessions.size() + "}");
    }

    private static void telemetry(HttpExchange ex) throws IOException {
        int[] latest = telemetryHistory.isEmpty() ? new int[]{0, 0, 0} : telemetryHistory.get(telemetryHistory.size() - 1);
        send(ex, "application/json; charset=UTF-8",
            "{\"ok\":true,\"total\":" + latest[0] + ",\"community\":" + latest[1] + ",\"commanding\":" + latest[2] + "}");
    }

    private static void notice(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String notice = parseParam(body, "notice").trim();
            String version = parseParam(body, "version").trim();
            if (!notice.isEmpty()) {
                latestNotice = notice;
                syncToSupabase("latest_notice", notice);
            }
            if (!version.isEmpty()) {
                latestVersion = version;
                syncToSupabase("latest_version", version);
            }
        }
        send(ex, "application/json; charset=UTF-8",
            "{\"ok\":true,\"notice\":\"" + jsonEscape(latestNotice) + "\",\"version\":\"" + jsonEscape(latestVersion) + "\"}");
    }

    private static void chat(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String room = parseParam(body, "room").trim();
            String name = parseParam(body, "name").trim();
            String message = parseParam(body, "message").trim();
            if (!name.isEmpty() && !message.isEmpty()) {
                chatMessages.add(new String[]{room.isEmpty() ? "General" : room, name, message});
                if (chatMessages.size() > 100) chatMessages.remove(0);
            }
        }
        StringBuilder json = new StringBuilder("{\"ok\":true,\"messages\":[");
        synchronized (chatMessages) {
            for (int i = 0; i < chatMessages.size(); i++) {
                if (i > 0) json.append(',');
                String[] m = chatMessages.get(i);
                json.append("[\"").append(jsonEscape(m[0])).append("\",\"").append(jsonEscape(m[1])).append("\",\"").append(jsonEscape(m[2])).append("\"]");
            }
        }
        json.append("]}");
        send(ex, "application/json; charset=UTF-8", json.toString());
    }

    private static String parseParam(String body, String name) {
        if (body == null || body.isEmpty()) return "";
        try {
            String trimmed = body.trim();
            if (trimmed.startsWith("{")) {
                Pattern p = Pattern.compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
                Matcher m = p.matcher(trimmed);
                if (m.find()) return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
            }
        } catch (Exception ignored) {}
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            String key = pair.substring(0, eq);
            if (key.equals(name)) {
                try { return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8); }
                catch (Exception ignored) { return pair.substring(eq + 1); }
            }
        }
        return "";
    }

    private static String jsonEscape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static void send(HttpExchange ex, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String getWebPage() {
        return "<!doctype html><html lang=\"ko\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\"\n"
            + " content=\"width=device-width,initial-scale=1\"><title>Commander Operation</title></head>\n"
            + "<body><h1>Commander Operation</h1><p>" + htmlEscape(latestNotice) + "</p>\n"
            + "<p>Version: " + htmlEscape(latestVersion) + "</p>\n"
            + "<h2>Roblox Verification</h2><form id=\"lookup\"><input name=\"username\" placeholder=\"Roblox username\" required><button>Lookup</button></form>\n"
            + "<pre id=\"result\"></pre><script>\n"
            + "const f=document.querySelector('#lookup'),r=document.querySelector('#result');f.onsubmit=async e=>{e.preventDefault();const u=new FormData(f).get('username');let x=await fetch('/api/roblox/lookup',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'username='+encodeURIComponent(u)});let j=await x.json();r.textContent=JSON.stringify(j,null,2)};\n"
            + "</script></body></html>";
    }

    private static String htmlEscape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
