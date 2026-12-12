import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public class Homepage {

    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static String latestNotice = "v0.2.0 Update: 5대 디펜스(TDS·TDX·TTD·RTD·LTD), CALL/PUT 의견 거래소 & G.v.G 여름 축제 오픈!";
    private static String latestVersion = "v0.2.0";
    private static String hcdcGame = "TDS";

    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();
    private static final List<int[]> telemetryHistory = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> chatMessages = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> opinions = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        activeSessions.put("Admin_Commander(Me)", "COMMANDING");
        activeSessions.put("PODO_Advisor", "COMMUNITY");
        activeSessions.put("Tactician_K", "COMMANDING");
        telemetryHistory.add(new int[]{42, 18, 24});
        telemetryHistory.add(new int[]{58, 25, 33});

        chatMessages.add(new String[]{"Talking with Pro (T.w.P)", "PODO_Advisor [👑 2026 HCDC CHAMPION | HC]", "RTD·LTD 다중 라인 맵은 [I] 추천 타겟팅으로 Strongest/First 분배가 핵심입니다."});
        chatMessages.add(new String[]{"전략 & 컨설팅", "Tactician_K [AC]", "AC 퀀트 스킵 타이머([V]) 쓰니까 클리어 타임이 1분 이상 단축되네요!"});
        chatMessages.add(new String[]{"Helping Party (H.P.)", "VoidHunter [CI]", "하드코어 트리오 디펜스 커리큘럼 패스 1자리 남았습니다!"});

        opinions.add(new String[]{"1", "RTD 4인 레이드 전용 퀀트 웨이브 계산기 추가", "12400", "3100"});
        opinions.add(new String[]{"2", "LTD 레거시 보스 방어력 관통 시뮬레이터", "9800", "4200"});
        opinions.add(new String[]{"3", "모바일 전용 텔레메트리 알림 앱 출시", "7500", "6900"});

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
        server.createContext("/", ex -> send(ex, "text/html; charset=UTF-8", buildFullHtml()));
        server.createContext("/api/heartbeat", Homepage::heartbeat);
        server.createContext("/api/telemetry", Homepage::telemetry);
        server.createContext("/api/notice", Homepage::notice);
        server.createContext("/api/chat", Homepage::chat);
        server.createContext("/api/opinion", Homepage::opinion);
        server.createContext("/api/hcdc/roll", Homepage::rollHcdc);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("CommanderOperation Server ONLINE on port " + PORT);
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
            + "\",\"hcdcGame\":\"" + hcdcGame + "\",\"history\":" + h + "}");
    }

    private static void notice(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String v = parseParam(body, "version"), n = parseParam(body, "notice");
            if (!v.isEmpty()) latestVersion = v;
            if (!n.isEmpty()) latestNotice = n;
        }
        send(ex, "application/json", "{\"ok\":true}");
    }

    private static void rollHcdc(HttpExchange ex) throws IOException {
        String[] games = {"TDS", "TDX", "TTD", "RTD", "LTD"};
        hcdcGame = games[new Random().nextInt(games.length)];
        send(ex, "application/json; charset=UTF-8", "{\"game\":\"" + hcdcGame + "\"}");
    }

    private static void opinion(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String id = parseParam(body, "id"), side = parseParam(body, "side");
            synchronized (opinions) {
                for (String[] op : opinions) {
                    if (op[0].equals(id)) {
                        if ("CALL".equals(side)) op[2] = String.valueOf(Integer.parseInt(op[2]) + 100);
                        else op[3] = String.valueOf(Integer.parseInt(op[3]) + 100);
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (opinions) {
            for (int i = 0; i < opinions.size(); i++) {
                String[] o = opinions.get(i);
                sb.append("{\"id\":\"").append(o[0]).append("\",\"title\":\"").append(o[1])
                  .append("\",\"call\":").append(o[2]).append(",\"put\":").append(o[3]).append("}");
                if (i < opinions.size() - 1) sb.append(",");
            }
        }
        sb.append("]");
        send(ex, "application/json; charset=UTF-8", sb.toString());
    }

    private static void chat(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String r = parseParam(body, "room"), u = parseParam(body, "user"), m = parseParam(body, "msg");
            if (!m.isEmpty()) chatMessages.add(new String[]{r.isEmpty() ? "전략 & 컨설팅" : r, u.isEmpty() ? "Commander" : u, m});
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (chatMessages) {
            for (int i = 0; i < chatMessages.size(); i++) {
                String[] m = chatMessages.get(i);
                sb.append("{\"room\":\"").append(m[0]).append("\",\"user\":\"").append(m[1]).append("\",\"msg\":\"").append(m[2].replace("\"", "'")).append("\"}");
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

    private static String buildFullHtml() {
        String css = "<style>"
            + "body{background:#06060a;color:#eef2f6;font-family:sans-serif;margin:0;overflow-x:hidden}"
            + ".hdr{position:sticky;top:0;z-index:20;background:#0c0c14;border-bottom:1px solid #232332;padding:12px 24px;display:flex;justify-content:space-between;align-items:center}"
            + ".logo{font-family:'Times New Roman',serif;font-style:italic;font-weight:bold;font-size:28px;color:#fff;cursor:pointer;transform:skewX(-8deg)}.logo:hover{color:#FFD700}"
            + ".ntc{background:#221706;color:#ffd166;padding:8px 24px;font-family:monospace;font-size:13px;border-bottom:1px solid #553800;display:flex;justify-content:space-between}"
            + ".gvg{background:linear-gradient(90deg,#1a0b2e,#3b0764,#1a0b2e);color:#00ffcc;padding:9px 24px;font-family:monospace;font-size:13px;font-weight:bold;border-bottom:1px solid #7e22ce;display:flex;justify-content:space-between;cursor:pointer}"
            + ".nav{display:none;background:#0e0e16;padding:10px 24px;gap:10px;border-bottom:1px solid #232332;flex-wrap:wrap}.nav.on{display:flex}"
            + ".pill{background:#1a1a26;color:#ccc;border:none;padding:8px 16px;border-radius:6px;font-weight:bold;cursor:pointer}.pill.sel,.pill:hover{background:#ff9900;color:#000}"
            + ".wrap{max-width:860px;margin:34px auto;padding:0 20px 80px}"
            + ".card{background:#11111a;border:1px solid #242436;border-radius:12px;padding:28px;margin-bottom:20px}";
