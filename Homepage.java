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

    private static String latestNotice = "v0.2.0 Update: 5대 디펜스 지원(RTD·LTD), CALL/PUT 의견 거래소 & G.v.G 여름 축제 오픈!";
    private static String latestVersion = "v0.2.0";
    private static String hcdcGame = "TDS";
    private static boolean gvgCountdownActive = true;

    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();
    private static final List<int[]> telemetryHistory = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> chatMessages = Collections.synchronizedList(new ArrayList<>());
    private static final List<String> customRooms = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> opinions = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        loadFromSupabase();
        activeSessions.put("Admin_Commander(Me)", "COMMANDING");
        activeSessions.put("PODO_Advisor", "COMMUNITY");
        activeSessions.put("Tactician_K", "COMMANDING");
        telemetryHistory.add(new int[]{42, 18, 24});
        telemetryHistory.add(new int[]{58, 25, 33});

        if (chatMessages.isEmpty()) {
            chatMessages.add(new String[]{"전략 & 컨설팅", "Tactician_K [AC]", "AC 퀀트 스킵 타이머([V]) 쓰니까 폴른 클리어 타임 1분 넘게 단축되네요!", "true"});
            chatMessages.add(new String[]{"Talking with Pro (T.w.P)", "PODO_Advisor [👑 2026 HCDC CHAMPION | HC]", "RTD랑 LTD 다중 라인 맵은 [I] 타겟팅 추천으로 Strongest/First 분배하는 게 핵심입니다.", "true"});
            chatMessages.add(new String[]{"Helping Party (H.P.)", "VoidHunter [CI]", "하드코어 트리오 디펜스 커리큘럼 패스 1자리 남았습니다!", "false"});
        }

        if (opinions.isEmpty()) {
            opinions.add(new String[]{"1", "RTD 4인 레이드 전용 퀀트 웨이브 계산기 추가", "12400", "3100", "OPEN"});
            opinions.add(new String[]{"2", "LTD 레거시 보스 방어력 관통 시뮬레이터", "9800", "4200", "OPEN"});
            opinions.add(new String[]{"3", "모바일 전용 텔레메트리 알림 앱 출시", "7500", "6900", "OPEN"});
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
        server.createContext("/api/room", Homepage::room);
        server.createContext("/api/opinion", Homepage::opinion);
        server.createContext("/api/hcdc/roll", Homepage::rollHcdc);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("CommanderOperation 24/7 Server ONLINE on port " + PORT);
    }

    private static void syncToSupabase(String key, String val) {
        if (SUPABASE_URL.isEmpty() || SUPABASE_KEY.isEmpty()) return;
        CompletableFuture.runAsync(() -> {
            try {
                String payload = "{\"key\":\"" + key + "\",\"value\":\"" + val.replace("\"", "'") + "\"}";
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(SUPABASE_URL + "/rest/v1/commander_store"))
                    .header("apikey", SUPABASE_KEY).header("Authorization", "Bearer " + SUPABASE_KEY)
                    .header("Content-Type", "application/json").header("Prefer", "resolution=merge-duplicates")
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
                .header("apikey", SUPABASE_KEY).header("Authorization", "Bearer " + SUPABASE_KEY).GET().build();
            String res = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).body();
            Matcher m = Pattern.compile("\"key\":\"([^\"]+)\",\"value\":\"([^\"]+)\"").matcher(res);
            while (m.find()) {
                String k = m.group(1), v = m.group(2);
                if (k.equals("latest_notice")) latestNotice = v;
                else if (k.equals("latest_version")) latestVersion = v;
                else if (k.equals("hcdc_game")) hcdcGame = v;
            }
        } catch (Exception ignored) {}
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
            String u = parseParam(q, "user"), s = parseParam(q, "status");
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
            + ",\"notice\":\"" + latestNotice + "\",\"version\":\"" + latestVersion
            + "\",\"hcdcGame\":\"" + hcdcGame + "\",\"gvgActive\":" + gvgCountdownActive
            + ",\"db\":" + (!SUPABASE_URL.isEmpty()) + ",\"history\":" + h + "}");
    }

    private static void notice(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String v = parseParam(body, "version"), n = parseParam(body, "notice");
            if (!v.isEmpty()) { latestVersion = v; syncToSupabase("latest_version", v); }
            if (!n.isEmpty()) { latestNotice = n; syncToSupabase("latest_notice", n); }
        }
        send(ex, "application/json", "{\"ok\":true}");
    }

    private static void rollHcdc(HttpExchange ex) throws IOException {
        String[] games = {"TDS", "TDX", "TTD", "RTD", "LTD"};
        hcdcGame = games[new Random().nextInt(games.length)];
        syncToSupabase("hcdc_game", hcdcGame);
        send(ex, "application/json; charset=UTF-8", "{\"game\":\"" + hcdcGame + "\"}");
    }

    private static void room(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String name = parseParam(body, "name");
            if (!name.isEmpty() && !customRooms.contains(name)) customRooms.add(name);
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (customRooms) {
            for (int i = 0; i < customRooms.size(); i++) {
                sb.append("\"").append(customRooms.get(i).replace("\"", "'")).append("\"");
                if (i < customRooms.size() - 1) sb.append(",");
            }
        }
        sb.append("]");
        send(ex, "application/json; charset=UTF-8", sb.toString());
    }

    private static void chat(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String room = parseParam(body, "room");
            String user = parseParam(body, "user");
            String message = parseParam(body, "message");
            if (room.isEmpty()) room = "전략 & 컨설팅";
            if (!user.isEmpty() && !message.isEmpty()) {
                chatMessages.add(new String[]{room, user, message, "false"});
            }
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (chatMessages) {
            for (int i = 0; i < chatMessages.size(); i++) {
                String[] m = chatMessages.get(i);
                sb.append("[")
                    .append("\"").append(m[0].replace("\\", "\\\\").replace("\"", "\\\"")).append("\",")
                    .append("\"").append(m[1].replace("\\", "\\\\").replace("\"", "\\\"")).append("\",")
                    .append("\"").append(m[2].replace("\\", "\\\\").replace("\"", "\\\"")).append("\",")
                    .append("\"").append(m[3]).append("\"").append("]");
                if (i < chatMessages.size() - 1) sb.append(",");
            }
        }
        sb.append("]");
        send(ex, "application/json; charset=UTF-8", sb.toString());
    }

    private static void send(HttpExchange ex, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String getWebPage() {
        return "<!doctype html><html lang=\"ko\"><head><meta charset=\"UTF-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>Commander Operation</title></head><body>"
            + "<h1>Commander Operation</h1><p>Server is running.</p>"
            + "</body></html>";
    }

    private static void opinion(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String act = parseParam(body, "action"), id = parseParam(body, "id");
            if ("invest".equals(act)) {
                String side = parseParam(body, "side");
                int amt;
                try {
                    amt = Integer.parseInt(parseParam(body, "amount"));
                } catch (NumberFormatException e) {
                    amt = 0;
                }
                if (amt > 0) {
                    synchronized (opinions) {
                        for (String[] opinion : opinions) {
                            if (opinion[0].equals(id)) {
                                int call = Integer.parseInt(opinion[2]);
                                int put = Integer.parseInt(opinion[3]);
                                if ("CALL".equalsIgnoreCase(side)) call += amt;
                                else if ("PUT".equalsIgnoreCase(side)) put += amt;
                                opinion[2] = Integer.toString(call);
                                opinion[3] = Integer.toString(put);
                                break;
                            }
                        }
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (opinions) {
            for (int i = 0; i < opinions.size(); i++) {
                String[] o = opinions.get(i);
                sb.append("[")
                    .append("\"").append(o[0]).append("\",")
                    .append("\"").append(o[1].replace("\\", "\\\\").replace("\"", "\\\"")).append("\",")
                    .append(o[2]).append(",").append(o[3]).append(",")
                    .append("\"").append(o[4]).append("\"").append("]");
                if (i < opinions.size() - 1) sb.append(",");
            }
        }
        sb.append("]");
        send(ex, "application/json; charset=UTF-8", sb.toString());
    }
}
