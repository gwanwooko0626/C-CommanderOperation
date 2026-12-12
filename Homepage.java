    import com.sun.net.httpserver.HttpExchange;
    import java.io.IOException;
    import java.net.URI;
    import java.net.URLDecoder;
    import java.net.http.HttpClient;
    import java.net.http.HttpRequest;
    import java.net.http.HttpResponse;
    import java.nio.charset.StandardCharsets;
    import java.util.Map;
    import java.util.Random;
    import java.util.concurrent.ConcurrentHashMap;
    import java.util.regex.Matcher;
    import java.util.regex.Pattern;

    public class Homepage {
        private static final HttpClient HTTP = HttpClient.newHttpClient();
        private static final Map<String, String> pendingVerifyCodes = new ConcurrentHashMap<>();
        private static final Map<String, String> verifiedUsers = new ConcurrentHashMap<>();

        private static String parseParam(String body, String name) {
            for (String part : body.split("&")) {
                String[] pair = part.split("=", 2);
                if (pair.length == 2 && URLDecoder.decode(pair[0], StandardCharsets.UTF_8).equals(name)) {
                    return URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
                }
            }
            return "";
        }

        private static void send(HttpExchange ex, String contentType, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", contentType);
            ex.sendResponseHeaders(200, bytes.length);
            try (var output = ex.getResponseBody()) {
                output.write(bytes);
            }
        }

        private static String jsonEscape(String value) {
            return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
        }

        private static void syncToSupabase(String key, String value) {
            String endpoint = System.getenv("SUPABASE_REST_URL");
            String apiKey = System.getenv("SUPABASE_API_KEY");
            if (endpoint == null || endpoint.isBlank() || apiKey == null || apiKey.isBlank()) {
                return;
            }
            String payload = "{\"key\":\"" + jsonEscape(key) + "\",\"value\":\"" + jsonEscape(value) + "\"}";
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Content-Type", "application/json")
                .header("apikey", apiKey)
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
            try {
                HTTP.send(request, HttpResponse.BodyHandlers.discarding());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                System.err.println("Supabase sync failed: " + e.getMessage());
            }
        }

        private static void robloxLookup(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String username = parseParam(body, "username");
        if (username.isEmpty()) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"닉네임을 입력하세요.\"}");
            return;
        }
        try {
            String apiUrl = "https://roblox.com" + "/v1/usernames/users";
            String reqJson = "{\"usernames\":[\"" + username.replace("\"", "") + "\"],\"excludeBannedUsers\":true}";
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(reqJson))
                .build();
            String resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).body();
            Matcher idM = Pattern.compile("\"id\":(\\d+)").matcher(resp);
            Matcher nameM = Pattern.compile("\"name\":\"([^\"]+)\"").matcher(resp);
            if (idM.find() && nameM.find()) {
                String userId = idM.group(1);
                String realName = nameM.group(1);
                String code = "CMD-" + (1000 + new Random().nextInt(9000));
                pendingVerifyCodes.put(realName.toLowerCase(), userId + ":" + code);
                send(ex, "application/json; charset=UTF-8",
                    "{\"ok\":true,\"userId\":\"" + userId + "\",\"username\":\"" + realName + "\",\"code\":\"" + code + "\"}");
            } else {
                send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"존재하지 않는 로블록스 계정입니다.\"}");
            }
        } catch (Exception e) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"로블록스 API 통신 지연. 다시 시도하세요.\"}");
        }
    }

    private static void robloxVerify(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String username = parseParam(body, "username").toLowerCase();
        String info = pendingVerifyCodes.get(username);
        if (info == null) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"먼저 계정 조회를 진행하세요.\"}");
            return;
        }
        String[] parts = info.split(":");
        String userId = parts[0], expectedCode = parts[1];

        try {
            String profUrl = "https://roblox.com" + "/v1/users/" + userId;
            HttpRequest profReq = HttpRequest.newBuilder().uri(URI.create(profUrl)).GET().build();
            String profBody = HTTP.send(profReq, HttpResponse.BodyHandlers.ofString()).body();
            if (!profBody.contains(expectedCode)) {
                send(ex, "application/json; charset=UTF-8",
                    "{\"ok\":false,\"msg\":\"프로필 소개글(About)에서 코드 [" + expectedCode + "]가 확인되지 않았습니다.\"}");
                return;
            }

            String badgeUrl = "https://roblox.com" + "/v1/users/" + userId + "/badges?limit=50&sortOrder=Desc";
            HttpRequest badgeReq = HttpRequest.newBuilder().uri(URI.create(badgeUrl)).GET().build();
            String badgeBody = HTTP.send(badgeReq, HttpResponse.BodyHandlers.ofString()).body().toLowerCase();
            int proBadges = 0;
            for (String kw : new String[]{"fallen", "hardcore", "void", "endless", "nightmare", "triumph", "expert", "juggernaut", "clock"}) {
                if (badgeBody.contains(kw)) proBadges++;
            }
            String tier = proBadges >= 3 ? "MASTER (고수 리그)" : (proBadges >= 1 ? "VETERAN (중수 리그)" : "ROOKIE (초보 리그)");

            verifiedUsers.put(username, tier);
            syncToSupabase("user_" + username, tier);
            send(ex, "application/json; charset=UTF-8",
                "{\"ok\":true,\"tier\":\"" + tier + "\",\"badges\":" + proBadges + "}");
        } catch (Exception e) {
            send(ex, "application/json; charset=UTF-8", "{\"ok\":false,\"msg\":\"프로필 검증 중 오류가 발생했습니다.\"}");
        }
    }
