import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public class Homepage {
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static String notice = "v0.2.0: 5대 디펜스(TDS·TDX·TTD·RTD·LTD) & CALL/PUT 의견 거래소 오픈!";
    private static String hcdcGame = "TDS";
    private static final Map<String, String> sessions = new ConcurrentHashMap<>();
    private static final List<String[]> chats = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> ops = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        sessions.put("Admin", "COMMANDING");
        sessions.put("PODO_Advisor", "COMMUNITY");
        chats.add(new String[]{"T.w.P", "PODO_Advisor [HC]", "RTD·LTD 다중 라인은 [I] 타겟팅 추천이 핵심입니다!"});
        chats.add(new String[]{"전략 & 컨설팅", "Tactician_K [AC]", "[V] 퀀트 스킵 타이머 쓰니 클리어 타임이 확 줄었네요."});
        ops.add(new String[]{"1", "RTD 4인 레이드 퀀트 계산기 추가", "12400", "3100"});
        ops.add(new String[]{"2", "LTD 보스 방어력 관통 시뮬레이터", "9800", "4200"});

        // 매일 KST 00:00 일반 채팅 자동 초기화 스케줄러
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleAtFixedRate(() -> {
            ZonedDateTime nowKst = ZonedDateTime.now(ZoneId.of("Asia/Seoul"));
            if (nowKst.getHour() == 0 && nowKst.getMinute() == 0) {
                chats.clear();
                chats.add(new String[]{"T.w.P", "SYSTEM", "KST 00:00 자정이 되어 일반 대화 기록이 초기화되었습니다."});
            }
        }, 0, 1, TimeUnit.MINUTES);

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/", Homepage::serveHtml);
        server.createContext("/api/chat", Homepage::handleChat);
        server.createContext("/api/op", Homepage::handleOp);
        server.createContext("/api/az", Homepage::handleAz);
        server.createContext("/api/heartbeat", Homepage::handleHeartbeat);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("SERVER ONLINE -> http://localhost:" + PORT);
    }

    private static void serveHtml(HttpExchange ex) throws IOException {
        Path p = Paths.get("index.html");
        byte[] b = Files.exists(p) ? Files.readAllBytes(p) : "index.html missing".getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    private static String param(String b, String k) {
        if (b == null) return "";
        for (String p : b.split("&")) {
            String[] kv = p.split("=");
            if (kv.length == 2 && kv[0].equals(k)) return URLDecoder.decode(kv[1], StandardCharsets.UTF_8).trim();
        }
        return "";
    }

    private static void handleHeartbeat(HttpExchange ex) throws IOException {
        String query = ex.getRequestURI().getQuery();
        String user = param(query, "user");
        if (!user.isEmpty()) sessions.put(user, "COMMANDING");
        sendJson(ex, "{\"ok\":true,\"cnt\":" + sessions.size() + "}");
    }

    private static void handleChat(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String b = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String r = param(b, "r"), u = param(b, "u"), m = param(b, "m");
            if (!m.isEmpty()) chats.add(new String[]{r, u, m});
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (chats) {
            for (int i = 0; i < chats.size(); i++) {
                String[] c = chats.get(i);
                sb.append("{\"r\":\"").append(c[0]).append("\",\"u\":\"").append(c[1]).append("\",\"m\":\"").append(c[2].replace("\"", "'")).append("\"}");
                if (i < chats.size() - 1) sb.append(",");
            }
        }
        sendJson(ex, sb.append("]").toString());
    }

    private static void handleOp(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String b = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String id = param(b, "id"), s = param(b, "s");
            synchronized (ops) {
                for (String[] o : ops) {
                    if (o[0].equals(id)) {
                        if ("CALL".equals(s)) o[2] = String.valueOf(Integer.parseInt(o[2]) + 100);
                        else o[3] = String.valueOf(Integer.parseInt(o[3]) + 100);
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (ops) {
            for (int i = 0; i < ops.size(); i++) {
                String[] o = ops.get(i);
                sb.append("{\"id\":\"").append(o[0]).append("\",\"t\":\"").append(o[1]).append("\",\"c\":").append(o[2]).append(",\"p\":").append(o[3]).append("}");
                if (i < ops.size() - 1) sb.append(",");
            }
        }
        sendJson(ex, sb.append("]").toString());
    }

    private static void handleAz(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String b = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if ("roll".equals(param(b, "act"))) {
                String[] g = {"TDS", "TDX", "TTD", "RTD", "LTD"};
                hcdcGame = g[new Random().nextInt(g.length)];
            } else {
                String n = param(b, "n");
                if (!n.isEmpty()) notice = n;
            }
        }
        sendJson(ex, "{\"n\":\"" + notice + "\",\"g\":\"" + hcdcGame + "\",\"cnt\":" + sessions.size() + "}");
    }

    private static void sendJson(HttpExchange ex, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }
}
