FROM eclipse-temurin:21-jdk-alpine
WORKDIR /app
ENV TZ=Asia/Seoul
COPY Homepage.java .
RUN javac -encoding UTF-8 Homepage.java
EXPOSE 8080
CMD ["java", "-Dfile.encoding=UTF-8", "Homepage"]

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;

public class Homepage {

    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String DATA_FILE = "commander_24h_storage.json";

    private static String latestNotice = "v0.1.0 정식 업데이트: [O] 다음웨이브 적 감지, [Y] 지형 매칭, [T] 복소평면 전술 핀이 배포되었습니다!";
    private static String latestVersion = "v0.1.0";

    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();
    private static final List<int[]> telemetryHistory = Collections.synchronizedList(new ArrayList<>());
    private static final List<String[]> chatMessages = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        initDefaultData();
        startKstMidnightScheduler();
        startTelemetrySampler();

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/", Homepage::handleHomePage);
        server.createContext("/api/heartbeat", Homepage::handleHeartbeat);
        server.createContext("/api/telemetry", Homepage::handleTelemetry);
        server.createContext("/api/notice", Homepage::handleNoticeUpdate);
        server.createContext("/api/chat", Homepage::handleChatApi);

        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("CommanderOperation 24/7 Server ONLINE on port " + PORT);
    }

    private static void initDefaultData() {
        activeSessions.put("Admin_Commander(나)", "COMMANDING");
        activeSessions.put("PODO_Advisor", "COMMUNITY");
        activeSessions.put("Tactician_K", "COMMANDING");
        activeSessions.put("VoidHunter", "COMMANDING");
        activeSessions.put("JuggMaster", "COMMUNITY");

        telemetryHistory.add(new int[]{42, 18, 24});
        telemetryHistory.add(new int[]{48, 21, 27});
        telemetryHistory.add(new int[]{55, 24, 31});
        telemetryHistory.add(new int[]{63, 28, 35});

        chatMessages.add(new String[]{"전략 & 컨설팅", "Tactician_K [TDS Lv.510 | Daily x4]", "폴른 후반에는 딜러 풀업보다 DJ와 커맨더 3레벨 먼저 맞추는 게 총 DPS가 훨씬 높습니다.", "true"});
        chatMessages.add(new String[]{"Talking with Pro (T.w.P)", "PODO_Advisor [TDS Lv.720 | 2026 LEGEND | Monthly x5]", "하드코어 25웨이브 전에 은신 감지 타워 평균 티어를 3 이상으로 유지하세요.", "true"});
        chatMessages.add(new String[]{"Helping Party (H.P.)", "VoidHunter [TDS Lv.450 | Daily x2]", "하드코어 트리오 파티 구합니다 (2/3) - 코드: CMD-7741", "false"});
        save24hSnapshot();
    }

    private static void startKstMidnightScheduler() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleAtFixedRate(() -> {
            ZonedDateTime nowKst = ZonedDateTime.now(KST);
            if (nowKst.getHour() == 0 && nowKst.getMinute() == 0) {
                chatMessages.clear();
                chatMessages.add(new String[]{"전략 & 컨설팅", "SYSTEM [KST 00:00]", "한국시간 자정이 되어 어제의 대화 기록이 초기화되었습니다. 별표 요약본이 이메일로 발송되었습니다.", "false"});
                save24hSnapshot();
            }
        }, 1, 1, TimeUnit.MINUTES);
    }

    private static void startTelemetrySampler() {
        ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();
        sampler.scheduleAtFixedRate(() -> {
            int total = activeSessions.size();
            int comm = (int) activeSessions.values().stream().filter(v -> v.equals("COMMUNITY")).count();
            int cmd = (int) activeSessions.values().stream().filter(v -> v.equals("COMMANDING")).count();
            telemetryHistory.add(new int[]{total, comm, cmd});
            if (telemetryHistory.size() > 15) telemetryHistory.remove(0);
            save24hSnapshot();
        }, 5, 5, TimeUnit.SECONDS);
    }

    private static void save24hSnapshot() {
        try {
            String json = "{\"version\":\"" + latestVersion + "\",\"notice\":\"" + latestNotice.replace("\"", "'") + "\",\"updated_kst\":\"" + ZonedDateTime.now(KST).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) + "\"}";
            Files.writeString(Paths.get(DATA_FILE), json, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    private static void handleHeartbeat(HttpExchange ex) throws IOException {
        String query = ex.getRequestURI().getQuery();
        if (query != null) {
            String user = "Guest_" + (System.currentTimeMillis() % 1000);
            String status = "COMMANDING";
            for (String p : query.split("&")) {
                String[] kv = p.split("=");
                if (kv.length == 2 && kv[0].equals("user")) user = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                if (kv.length == 2 && kv[0].equals("status")) status = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
            activeSessions.put(user, status);
        }
        sendJson(ex, "{\"ok\":true}");
    }

    private static void handleTelemetry(HttpExchange ex) throws IOException {
        int total = activeSessions.size();
        int comm = (int) activeSessions.values().stream().filter(v -> v.equals("COMMUNITY")).count();
        int cmd = (int) activeSessions.values().stream().filter(v -> v.equals("COMMANDING")).count();
        StringBuilder hist = new StringBuilder("[");
        synchronized (telemetryHistory) {
            for (int i = 0; i < telemetryHistory.size(); i++) {
                int[] arr = telemetryHistory.get(i);
                hist.append("[").append(arr[0]).append(",").append(arr[1]).append(",").append(arr[2]).append("]");
                if (i < telemetryHistory.size() - 1) hist.append(",");
            }
        }
        hist.append("]");
        String res = "{\"total\":" + total + ",\"community\":" + comm + ",\"commanding\":" + cmd + ",\"notice\":\"" + latestNotice.replace("\"", "'") + "\",\"version\":\"" + latestVersion + "\",\"history\":" + hist + "}";
        sendJson(ex, res);
    }

    private static void handleNoticeUpdate(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            for (String p : body.split("&")) {
                String[] kv = p.split("=");
                if (kv.length == 2) {
                    String val = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                    if (kv[0].equals("version")) latestVersion = val;
                    if (kv[0].equals("notice")) latestNotice = val;
                }
            }
            save24hSnapshot();
        }
        sendJson(ex, "{\"status\":\"UPDATED\",\"version\":\"" + latestVersion + "\"}");
    }

    private static void handleChatApi(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String room = "전략 & 컨설팅", user = "Commander", msg = "";
            for (String p : body.split("&")) {
                String[] kv = p.split("=");
                if (kv.length == 2) {
                    String val = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                    if (kv[0].equals("room")) room = val;
                    if (kv[0].equals("user")) user = val;
                    if (kv[0].equals("msg")) msg = val;
                }
            }
            if (!msg.isEmpty()) {
                chatMessages.add(new String[]{room, user, msg, "false"});
            }
        }
        StringBuilder sb = new StringBuilder("[");
        synchronized (chatMessages) {
            for (int i = 0; i < chatMessages.size(); i++) {
                String[] m = chatMessages.get(i);
                sb.append("{\"room\":\"").append(m[0]).append("\",\"user\":\"").append(m[1].replace("\"", "'")).append("\",\"msg\":\"").append(m[2].replace("\"", "'")).append("\",\"star\":").append(m[3]).append("}");
                if (i < chatMessages.size() - 1) sb.append(",");
            }
        }
        sb.append("]");
        sendJson(ex, sb.toString());
    }

    private static void sendJson(HttpExchange ex, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static void handleHomePage(HttpExchange ex) throws IOException {
        String html = buildHtml();
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static String buildHtml() {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html lang='ko'><head><meta charset='UTF-8'><title>CommanderOperation</title><style>");
        h.append(":root{--bg:#06060a;--panel:#101018;--border:#232332;--accent:#ff9900;--cyan:#00ffcc;--text:#eef2f6;}");
