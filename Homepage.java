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
    private static String notice = "v0.2.0: 5대 디펜스(TDS·TDX·TTD·RTD·LTD) & CALL/PUT 의견 거래소 오픈!";
    private static String hcdcGame = "TDS";
    private static final Map<String, String> sessions = new ConcurrentHashMap<>();
    private static final List<String[]> chats = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> ops = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        sessions.put("Admin", "COMMANDING");
        sessions.put("PODO_Advisor", "COMMUNITY");
        chats.add(new String[]{"T.w.P", "PODO_Advisor [👑 HC]", "RTD·LTD 다중 라인은 [I] 타겟팅 추천이 핵심입니다!"});
        chats.add(new String[]{"전략 & 컨설팅", "Tactician_K [AC]", "[V] 퀀트 스킵 타이머 쓰니 클리어 타임이 확 줄었네요."});
        ops.add(new String[]{"1", "RTD 4인 레이드 퀀트 계산기 추가", "12400", "3100"});
        ops.add(new String[]{"2", "LTD 보스 방어력 관통 시뮬레이터", "9800", "4200"});

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/", ex -> send(ex, "text/html; charset=UTF-8", getHtml()));
        server.createContext("/api/chat", Homepage::handleChat);
        server.createContext("/api/op", Homepage::handleOp);
        server.createContext("/api/az", Homepage::handleAz);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("=========================================");
        System.out.println(" SERVER ONLINE -> http://localhost:" + PORT);
        System.out.println("=========================================");
    }

    private static String param(String b, String k) {
        for (String p : b.split("&")) {
            String[] kv = p.split("=");
            if (kv.length == 2 && kv[0].equals(k)) return URLDecoder.decode(kv[1], StandardCharsets.UTF_8).trim();
        }
        return "";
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
        send(ex, "application/json; charset=UTF-8", sb.append("]").toString());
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
        send(ex, "application/json; charset=UTF-8", sb.append("]").toString());
    }

    private static void handleAz(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String b = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String act = param(b, "act");
            if ("roll".equals(act)) {
                String[] g = {"TDS", "TDX", "TTD", "RTD", "LTD"};
                hcdcGame = g[new Random().nextInt(g.length)];
            } else {
                String n = param(b, "n");
                if (!n.isEmpty()) notice = n;
            }
        }
        send(ex, "application/json; charset=UTF-8", "{\"n\":\"" + notice + "\",\"g\":\"" + hcdcGame + "\",\"cnt\":" + sessions.size() + "}");
    }

    private static void send(HttpExchange ex, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    private static String getHtml() {
        return "<!DOCTYPE html><html lang='ko'><head><meta charset='UTF-8'><title>CommanderOperation</title>"
            + "<link id='fav' rel='icon' type='image/png'>"
            + "<style>"
            + "body{background:#06060a;color:#eef2f6;font-family:sans-serif;margin:0}"
            + ".hdr{background:#0c0c14;border-bottom:1px solid #232332;padding:12px 24px;display:flex;justify-content:space-between;align-items:center}"
            + ".logo{font-family:'Times New Roman',serif;font-style:italic;font-weight:bold;font-size:28px;color:#fff;cursor:pointer;transform:skewX(-8deg)}.logo:hover{color:#FFD700}"
            + ".ntc{background:#221706;color:#ffd166;padding:8px 24px;font-family:monospace;font-size:13px;border-bottom:1px solid #553800;display:flex;justify-content:space-between}"
            + ".nav{display:none;background:#0e0e16;padding:10px 24px;gap:10px;border-bottom:1px solid #232332}.nav.on{display:flex}"
            + ".pill{background:#1a1a26;color:#ccc;border:none;padding:8px 16px;border-radius:6px;font-weight:bold;cursor:pointer}.pill.sel{background:#ff9900;color:#000}"
            + ".hero{text-align:center;padding:80px 20px;background:radial-gradient(circle at center,#121524 0%,#06060a 75%)}"
            + ".join{background:transparent;color:#fff;border:2px solid #fff;padding:14px 52px;font-size:18px;font-weight:bold;border-radius:8px;cursor:pointer}.join:hover{background:#fff;color:#000}"
            + ".wrap{max-width:840px;margin:20px auto;padding:0 20px 60px}.card{background:#11111a;border:1px solid #242436;border-radius:12px;padding:24px;margin-bottom:20px}"
            + ".modal{display:none;position:fixed;inset:0;background:rgba(0,0,0,0.88);justify-content:center;align-items:center;z-index:60}.modal.on{display:flex}"
            + ".mbox{position:relative;background:#131624;border:1px solid #00ffcc;padding:26px;border-radius:14px;width:400px}"
            + ".xbtn{position:absolute;top:12px;right:16px;background:none;border:none;color:#aaa;font-size:20px;cursor:pointer}.xbtn:hover{color:#ff2a55}"
            + ".inp{width:100%;box-sizing:border-box;background:#080a10;border:1px solid #2b3248;color:#fff;padding:10px;border-radius:6px;margin-bottom:10px}"
            + ".btn{width:100%;padding:12px;border:none;border-radius:8px;font-weight:bold;background:#00e676;color:#000;cursor:pointer}"
            + ".dash{display:none;max-width:1000px;margin:20px auto;padding:0 20px}.dash.on{display:block}"
            + ".panel{background:#11111a;border:1px solid #242436;border-radius:12px;padding:22px}"
            + ".pw{position:fixed;right:-340px;top:130px;width:280px;background:#fff;color:#000;padding:20px;border-radius:12px 0 0 12px;transition:0.3s;z-index:40}.pw.on{right:0}"
            + "</style></head><body>"
            + "<div class='hdr'><div class='logo' onclick='clickLogo()'>CommanderOperation</div>"
            + "<div style='display:flex;gap:8px;align-items:center'>"
            + "<span id='cpB' style='display:none;color:#FFD700;font-family:monospace;font-weight:bold'>1,000 CP</span>"
            + "<span id='uB' style='color:#00ffcc;font-family:monospace;font-size:12px'></span>"
            + "<span id='clk' style='color:#00ffcc;font-family:monospace;font-size:12px'></span>"
            + "<select id='lang' onchange='chgLang()' style='background:#181824;color:#fff;border:1px solid #333;padding:4px;border-radius:4px'><option value='KO'>한국어</option><option value='EN'>English</option></select>"
            + "<button id='outB' onclick='logout()' style='display:none;background:#2b141a;color:#ff6688;border:1px solid #ff2a55;padding:4px 8px;border-radius:4px;cursor:pointer'>로그아웃</button>"
            + "<button onclick='openAZ()' style='background:#1c1226;color:#c77dff;border:1px solid #5a189a;padding:6px 10px;border-radius:6px;cursor:pointer'>Admin Zone (AZ)</button>"
            + "</div></div>"
            + "<div class='ntc'><span id='ntc'>로딩 중...</span><span>5-GAME: TDS·TDX·TTD·RTD·LTD</span></div>"
            + "<div class='nav' id='nav'>"
            + "<button class='pill sel' id='t-c' onclick=\"tab('c')\">Community</button>"
            + "<button class='pill' id='t-m' onclick=\"tab('m')\">Commanding</button>"
            + "<button class='pill' id='t-e' onclick=\"tab('e')\">의견 거래소</button>"
            + "<button class='pill' id='t-g' onclick=\"tab('g')\">대회 (G.v.G/HCDC)</button></div>"
            + "<div id='land'><div class='hero'><h1>Welcome to Commander Operation</h1><p>5대 타워 디펜스 초저지연 퀀트 전술 사령부</p><button class='join' id='jbtn' onclick='openSign()'>가입하기</button></div>"
