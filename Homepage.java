import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public class Homepage {

    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static String latestNotice = "v0.1.0 Update: [O] Wave Intel, [Y] Map Match, [T] Tactical Pins!";
    private static String latestVersion = "v0.1.0";

    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();
    private static final List<int[]> telemetryHistory = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> chatMessages = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        activeSessions.put("Admin_Commander(Me)", "COMMANDING");
        activeSessions.put("PODO_Advisor", "COMMUNITY");
        activeSessions.put("Tactician_K", "COMMANDING");
        telemetryHistory.add(new int[]{42, 18, 24});
        telemetryHistory.add(new int[]{55, 24, 31});
        chatMessages.add(new String[]{"전략 & 컨설팅", "Tactician_K [TDS Lv.510]", "후반에는 딜러 풀업보다 DJ와 커맨더 3레벨 먼저 맞추는 게 총 DPS가 높습니다."});
        chatMessages.add(new String[]{"Talking with Pro", "PODO_Advisor [TDS Lv.720]", "하드코어 25웨이브 전에 은신 감지 타워 평균 티어를 3 이상 유지하세요."});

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
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Server ONLINE on port " + PORT);
    }

    private static void heartbeat(HttpExchange ex) throws IOException {
        String q = ex.getRequestURI().getQuery();
        if (q != null) {
            String u = "Guest", s = "COMMANDING";
            for (String p : q.split("&")) {
                String[] kv = p.split("=");
                if (kv.length == 2 && kv[0].equals("user")) u = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                if (kv.length == 2 && kv[0].equals("status")) s = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
            activeSessions.put(u, s);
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
        send(ex, "application/json; charset=UTF-8", "{\"total\":" + t + ",\"community\":" + c + ",\"commanding\":" + (t - c) + ",\"notice\":\"" + latestNotice + "\",\"version\":\"" + latestVersion + "\",\"history\":" + h + "}");
    }

    private static void notice(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            for (String p : body.split("&")) {
                String[] kv = p.split("=");
                if (kv.length == 2 && kv[0].equals("version")) latestVersion = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                if (kv.length == 2 && kv[0].equals("notice")) latestNotice = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
        }
        send(ex, "application/json", "{\"ok\":true}");
    }

    private static void chat(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String r = "전략 & 컨설팅", m = "";
            for (String p : body.split("&")) {
                String[] kv = p.split("=");
                if (kv.length == 2 && kv[0].equals("room")) r = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                if (kv.length == 2 && kv[0].equals("msg")) m = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
            if (!m.isEmpty()) chatMessages.add(new String[]{r, "Cmd_Minjun", m});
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
        String s = "<style>"
            + "body{background:#06060a;color:#eef2f6;font-family:sans-serif;margin:0;overflow-x:hidden}"
            + ".hdr{position:sticky;top:0;z-index:10;background:#0c0c14;border-bottom:1px solid #232332;padding:14px 28px;display:flex;justify-content:space-between;align-items:center}"
            + ".logo{font-family:'Times New Roman',serif;font-style:italic;font-weight:bold;font-size:28px;color:#fff;cursor:pointer;transform:skewX(-8deg)}"
            + ".ntc{background:#221706;color:#ffd166;padding:8px 28px;font-family:monospace;font-size:13px;border-bottom:1px solid #553800}"
            + ".nav{display:none;background:#0e0e16;padding:10px 28px;gap:12px;border-bottom:1px solid #232332}.nav.on{display:flex}"
            + ".pill{background:#1a1a26;color:#ccc;border:none;padding:8px 20px;border-radius:6px;font-weight:bold;cursor:pointer}.pill.sel,.pill:hover{background:#ff9900;color:#000}"
            + ".wrap{max-width:880px;margin:40px auto;padding:0 20px 100px}"
            + ".card{background:#11111a;border:1px solid #242436;border-radius:12px;padding:34px;margin-bottom:32px;opacity:0;transform:translateY(30px);transition:0.6s}.card.vis{opacity:1;transform:translateY(0)}"
            + ".join{background:transparent;color:#fff;border:2px solid #fff;padding:14px 48px;font-size:18px;font-weight:bold;border-radius:8px;cursor:pointer;transition:0.25s}.join:hover{background:#fff;color:#000}"
            + ".modal{display:none;position:fixed;inset:0;background:rgba(0,0,0,0.85);justify-content:center;align-items:center;z-index:50}.modal.on{display:flex}"
            + ".mbox{background:#13131e;border:1px solid #35354f;padding:28px;border-radius:12px;width:420px}"
            + ".inp{width:100%;box-sizing:border-box;background:#1b1b28;border:1px solid #333;color:#fff;padding:10px;border-radius:6px;margin-bottom:10px}"
            + ".nextbtn{width:100%;padding:12px;border:none;border-radius:8px;font-weight:bold;font-size:15px;background:#00e676;color:#000;cursor:pointer;transition:0.25s}.nextbtn:hover{background:#ff2a55;color:#fff}"
            + ".dash{display:none;max-width:1100px;margin:24px auto;padding:0 20px}.dash.on{display:block}"
            + ".panel{background:#11111a;border:1px solid #242436;border-radius:12px;padding:22px}"
            + ".paywall{position:fixed;right:-340px;top:130px;width:300px;background:#fff;color:#000;padding:24px;border-radius:12px 0 0 12px;box-shadow:-8px 8px 30px rgba(0,0,0,0.7);transition:0.35s;z-index:40}.paywall.on{right:0}"
            + "</style>";

        String b = "<div class='hdr'><div class='logo' onclick='goMain()'>CommanderOperation</div>"
            + "<div style='display:flex;gap:10px;align-items:center'><span id='clk' style='font-family:monospace;color:#00ffcc;font-size:13px'></span>"
            + "<select id='lang' onchange='setLang()' style='background:#181824;color:#fff;border:1px solid #333;padding:5px;border-radius:6px'>"
            + "<option value='KO'>한국어</option><option value='EN'>English</option><option value='JA'>日本語</option><option value='ZH'>中文</option><option value='ES'>Español</option>"
            + "<option value='PT'>Português</option><option value='FR'>Français</option><option value='DE'>Deutsch</option><option value='RU'>Русский</option><option value='VI'>Tiếng Việt</option>";
        return s + b;
    }

    private static String getWebPage1() {
        try {
            return Files.readString(Paths.get("index.html"), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "<h1>index.html not found</h1>";
        }
    }
}

