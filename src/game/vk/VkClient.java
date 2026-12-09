package vk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import exceptions.VkApiException;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;

/**
 * VK Bots Long Poll transport: talks to the VK Bots Long Poll API
 * (protocol version 5 by default) and exposes a {@link VkApi} implementation
 * for sending messages.
 *
 * <p>The Long Poll protocol version can be changed at runtime via
 * {@link #setLongPollVersion(int)}. On a {@code failed: 4} response from VK,
 * use {@link #resolveLongPollVersion(int, Integer, Integer)} together with
 * {@link #versionInt(JsonNode, String)} to pick a compatible version from the
 * server-reported range.
 */
public class VkClient implements VkApi {

    /** Default Bots Long Poll protocol version. */
    public static final int LONG_POLL_VERSION = 5;

    private static final String API_BASE = "https://api.vk.com/method/";

    /** Версия VK API для обычных вызовов методов (groups.getLongPollServer, messages.send и т.д.). */
    private static final String API_VERSION = "5.199";

    private final String token;
    private final long groupId;
    private final OkHttpClient httpClient;
    private final ObjectMapper mapper;

    private int longPollVersion;

    private final Object rateLock = new Object();
    private long lastApiCallAtMs = 0;

    public VkClient(String token, long groupId) {
        this(token, groupId, LONG_POLL_VERSION);
    }

    public VkClient(String token, long groupId, int longPollVersion) {
        this.token = token;
        this.groupId = groupId;
        this.longPollVersion = longPollVersion;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        this.mapper = new ObjectMapper();
    }

    public int getLongPollVersion() {
        return longPollVersion;
    }

    public void setLongPollVersion(int longPollVersion) {
        this.longPollVersion = longPollVersion;
    }

    /**
     * Builds the Long Poll request URL for the given server coordinates.
     *
     * @param server Long Poll server address (from {@link #getLongPollServer()})
     * @param key    Long Poll key
     * @param ts     current ts value
     * @param version protocol version to pass to VK
     */
    public static HttpUrl buildLongPollUrl(String server, String key, String ts, int version) {
        return HttpUrl.parse(server).newBuilder()
                .addQueryParameter("act", "a_check")
                .addQueryParameter("key", key)
                .addQueryParameter("ts", ts)
                .addQueryParameter("wait", "25")
                .addQueryParameter("mode", "2")
                .addQueryParameter("version", Integer.toString(version))
                .build();
    }

    /**
     * Executes an HTTP request and returns the response body as a string.
     *
     * @throws UncheckedIOException if the request fails
     */
    String execute(Request request) {
        try (Response response = httpClient.newCall(request).execute()) {
            if (response.body() == null) {
                throw new IOException("Empty HTTP response body");
            }
            String body = response.body().string();
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + ": " + body);
            }
            return body;
        } catch (IOException e) {
            throw new UncheckedIOException("Network request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public String uploadMessagesPhoto(long peerId, byte[] imageBytes) {
        int maxAttempts = 4;
        RuntimeException lastError = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return uploadMessagesPhotoOnce(peerId, imageBytes);
            } catch (UncheckedIOException e) {
                lastError = e;
            } catch (VkApiException e) {
                lastError = e;
                if (e.getErrorCode() != 0 && !isRetryableApiError(e)) {
                    throw e;
                }
            }

            if (attempt < maxAttempts) {
                sleepQuietly(600L * attempt);
            }
        }
        throw lastError;
    }

    private String uploadMessagesPhotoOnce(long peerId, byte[] imageBytes) {
        // 1. Получаем URL сервера загрузки
        Map<String, String> serverParams = new LinkedHashMap<>();
        serverParams.put("peer_id", Long.toString(peerId));
        JsonNode uploadServer = call("photos.getMessagesUploadServer", serverParams);
        String uploadUrl = uploadServer.path("upload_url").asText(null);
        if (uploadUrl == null || uploadUrl.isEmpty()) {
            throw new VkApiException(0, "photos.getMessagesUploadServer returned no upload_url");
        }

        // 2. Отправляем картинку на upload_url
        boolean isPng = imageBytes.length >= 2 && (imageBytes[0] & 0xFF) == 0x89 && imageBytes[1] == 0x50;
        String fileName = isPng ? "map.png" : "map.jpg";
        String mimeType = isPng ? "image/png" : "image/jpeg";

        RequestBody fileBody = RequestBody.create(MediaType.parse(mimeType), imageBytes);
        RequestBody multipart = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("photo", fileName, fileBody)
                .build();

        Request uploadRequest = new Request.Builder()
                .url(uploadUrl)
                .header("User-Agent", "grid-game-bot/1.0")
                .post(multipart)
                .build();

        String uploadPayload = execute(uploadRequest);
        JsonNode uploadJson;
        try {
            uploadJson = mapper.readTree(uploadPayload);
        } catch (IOException e) {
            throw new UncheckedIOException("Malformed upload response: " + uploadPayload, e);
        }

        String photo = uploadJson.path("photo").asText(null);
        String server = uploadJson.path("server").asText(null);
        String hash = uploadJson.path("hash").asText(null);
        if (photo == null || photo.isEmpty() || "[]".equals(photo) || server == null || hash == null) {
            throw new VkApiException(0, "Photo upload failed: " + uploadPayload);
        }

        // 3. Сохраняем фото и получаем attachment-строку
        Map<String, String> saveParams = new LinkedHashMap<>();
        saveParams.put("photo", photo);
        saveParams.put("server", server);
        saveParams.put("hash", hash);
        JsonNode saved = call("photos.saveMessagesPhoto", saveParams);

        JsonNode item = saved.isArray() && saved.size() > 0 ? saved.get(0) : saved;
        long ownerId = item.path("owner_id").asLong(0);
        long photoId = item.path("id").asLong(0);
        if (ownerId == 0 || photoId == 0) {
            throw new VkApiException(0, "photos.saveMessagesPhoto returned invalid object: " + saved);
        }

        String accessKey = item.path("access_key").asText("");
        return accessKey.isEmpty()
                ? "photo" + ownerId + "_" + photoId
                : "photo" + ownerId + "_" + photoId + "_" + accessKey;
    }

    @Override
    public void sendMessageWithKeyboard(long peerId, String text, String keyboard, String attachment) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("peer_id", Long.toString(peerId));
        params.put("message", text);
        params.put("random_id", Long.toString(ThreadLocalRandom.current().nextLong()));
        if (keyboard != null && !keyboard.isEmpty()) {
            params.put("keyboard", keyboard);
        }
        if (attachment != null && !attachment.isEmpty()) {
            params.put("attachment", attachment);
        }
        call("messages.send", params);
    }

    /**
     * Resolves a compatible Long Poll protocol version on {@code failed: 4}.
     *
     * <p>Clamps {@code current} into the server-reported range {@code [min, max]}.
     * Returns {@code null} when the range is missing or invalid (e.g. {@code min > max}),
     * in which case the caller should fall back to refreshing server/key/ts.
     *
     * @param current the protocol version currently in use
     * @param min     {@code min_version} from the VK response, or {@code null}
     * @param max     {@code max_version} from the VK response, or {@code null}
     * @return a version inside the range, or {@code null} if the range is unusable
     */
    public static Integer resolveLongPollVersion(int current, Integer min, Integer max) {
        if (min == null && max == null) {
            return null;
        }
        if (min != null && max != null && min > max) {
            return null;
        }
        if (min != null && current < min) {
            return min;
        }
        if (max != null && current > max) {
            return max;
        }
        return current;
    }

    /**
     * Safely parses an integer version field (e.g. {@code min_version} /
     * {@code max_version}) from a JSON node. Accepts both numeric and textual
     * representations. Returns {@code null} when the field is absent or
     * cannot be parsed.
     */
    public static Integer versionInt(JsonNode node, String field) {
        if (node == null || node.isNull() || !node.has(field)) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (value.isInt() || value.isLong()) {
            return value.asInt();
        }
        if (value.isTextual()) {
            try {
                return Integer.parseInt(value.asText().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }


    @Override
    public void sendMessage(long peerId, String text) {
        System.out.println("DEBUG VkClient.sendMessage to peer " + peerId + ": " + text.substring(0, Math.min(text.length(), 80)));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("peer_id", Long.toString(peerId));
        params.put("message", text);
        // random_id makes the request idempotent: VK deduplicates retries.
        // Must be truly random (not sequential) to avoid deduplication across bot restarts.
        params.put("random_id", Long.toString(ThreadLocalRandom.current().nextLong()));
        call("messages.send", params);
    }

    @Override
    public void sendMessageWithKeyboard(long peerId, String text, String keyboard) {
        System.out.println("DEBUG VkClient.sendMessageWithKeyboard to peer " + peerId);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("peer_id", Long.toString(peerId));
        params.put("message", text);
        // random_id makes the request idempotent: VK deduplicates retries.
        // Must be truly random (not sequential) to avoid deduplication across bot restarts.
        params.put("random_id", Long.toString(ThreadLocalRandom.current().nextLong()));
        params.put("keyboard", keyboard);
        call("messages.send", params);
    }

    /**
     * Marks the incoming messages of the peer as read.
     * Failures are not fatal: the bot must keep working without the badge.
     */
    public void markAsRead(long peerId) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("peer_id", Long.toString(peerId));
        try {
            call("messages.markAsRead", params);
        } catch (RuntimeException ignored) {
            // messages.markAsRead не поддерживается для некоторых community-токенов;
            // это не критично — бот продолжает работать без отметки о прочтении.
        }
    }

    /**
     * Calls a VK API method and returns the {@code response} node.
     *
     * <p>Parameters are sent as a form-encoded POST body: the message text can
     * be long and must not end up in the URL.
     *
     * @throws VkApiException when VK answers with an error object
     */
    private JsonNode callOnce(String method, Map<String, String> params) {
        HttpUrl url = HttpUrl.parse(API_BASE + method).newBuilder()
                .addQueryParameter("access_token", token)
                .addQueryParameter("v", API_VERSION)
                .build();

        FormBody.Builder body = new FormBody.Builder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            body.add(entry.getKey(), entry.getValue());
        }

        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", "grid-game-bot/1.0")
                .post(body.build())
                .build();
        String payload = execute(request);

        JsonNode root;
        try {
            root = mapper.readTree(payload);
        } catch (IOException e) {
            throw new UncheckedIOException("Malformed JSON response from " + method, e);
        }

        JsonNode error = root.get("error");
        if (error != null && !error.isNull()) {
            ApiError apiError = treeToValue(error, ApiError.class, method);
            String message = apiError.errorMsg() != null ? apiError.errorMsg() : "unknown error";
            throw new VkApiException(apiError.errorCode(),
                    "VK API error " + apiError.errorCode() + ": " + message + " | raw=" + payload);
        }

        JsonNode response = root.get("response");
        return response != null ? response : root;
    }

    public JsonNode call(String method, Map<String, String> params) {
        int maxAttempts = 4;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            throttleApiCall();
            try {
                return callOnce(method, params);
            } catch (VkApiException e) {
                if (isRetryableApiError(e) && attempt < maxAttempts) {
                    sleepQuietly(500L * attempt);
                    continue;
                }
                throw e;
            }
        }
        throw new IllegalStateException("Unreachable");
    }

    private void throttleApiCall() {
        synchronized (rateLock) {
            long now = System.currentTimeMillis();
            long waitMs = (lastApiCallAtMs + 150L) - now;
            if (waitMs > 0) {
                sleepQuietly(waitMs);
            }
            lastApiCallAtMs = System.currentTimeMillis();
        }
    }

    private static boolean isRetryableApiError(VkApiException e) {
        return switch (e.getErrorCode()) {
            case 1, 6, 9, 10 -> true;
            default -> false;
        };
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Requests the Long Poll server coordinates for the community.
     * Requires a community token with the {@code manage} scope.
     */
    public LongPollServer getLongPollServer() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("group_id", Long.toString(groupId));

        JsonNode response = call("groups.getLongPollServer", params);
        LongPollCoords coords = treeToValue(response, LongPollCoords.class, "groups.getLongPollServer");
        if (coords.server() == null || coords.key() == null || coords.ts() == null) {
            throw new VkApiException(0, "groups.getLongPollServer returned no server/key/ts");
        }
        return new LongPollServer(coords.server(), coords.key(), coords.ts());
    }

    private <T> T treeToValue(JsonNode node, Class<T> type, String method) {
        try {
            return mapper.treeToValue(node, type);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("Malformed JSON response from " + method, e);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ApiError(
            @JsonProperty("error_code") int errorCode,
            @JsonProperty("error_msg") String errorMsg
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LongPollCoords(String server, String key, String ts) {}

    /**
     * Performs one Long Poll request and returns the raw JSON payload
     * ({@code {"ts": "...", "updates": [...]}} or {@code {"failed": N}}).
     */
    public JsonNode poll(String server, String key, String ts) {
        HttpUrl url = buildLongPollUrl(server, key, ts, longPollVersion);

        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", "grid-game-bot/1.0")
                .get()
                .build();
        String body = execute(request);

        try {
            return mapper.readTree(body);
        } catch (IOException e) {
            throw new UncheckedIOException("Malformed Long Poll response", e);
        }
    }

    /**
     * Result of {@link #getLongPollServer()}: the Long Poll server address,
     * key and initial ts.
     */
    public static final class LongPollServer {
        private final String server;
        private final String key;
        private final String ts;

        public LongPollServer(String server, String key, String ts) {
            this.server = server;
            this.key = key;
            this.ts = ts;
        }

        public String getServer() {
            return server;
        }

        public String getKey() {
            return key;
        }

        public String getTs() {
            return ts;
        }
    }
}