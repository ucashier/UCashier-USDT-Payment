package ink.ucashier.sdk;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Minimal UCashier merchant open API client (Java 8+, no dependencies). Thread-safe.
 */
public class UcashierClient {

    public static final String TEST = "https://api-beta.ucashier.ink";
    public static final String RELEASE = "https://api.ucashier.ink";
    /** Respond with this after handling a callback. */
    public static final String NOTIFY_ACK = "{\"status\":\"success\"}";

    private static final Map<String, List<String>> SIGN_FIELDS = new HashMap<>();
    private static final List<String> ORDER_NOTIFY_FIELDS = Arrays.asList("appId", "orderNo", "merchantOrderNo",
            "network", "asset", "cryptoAmount", "paidCryptoAmount", "fee", "paidFee", "status", "createdAt", "completedAt");
    private static final List<String> WITHDRAW_NOTIFY_FIELDS = Arrays.asList("appId", "orderNo", "merchantOrderNo",
            "network", "asset", "cryptoAmount", "toAddress", "status", "createdAt", "completedAt");

    static {
        List<String> page = Arrays.asList("appId", "pageNo", "pageSize", "startTime", "endTime");
        SIGN_FIELDS.put("/api/public/order/apply",
                Arrays.asList("appId", "merchantOrderNo", "network", "asset", "amount", "currency", "notifyUrl"));
        SIGN_FIELDS.put("/api/public/withdraw/apply",
                Arrays.asList("appId", "merchantOrderNo", "network", "asset", "cryptoAmount", "toAddress", "notifyUrl"));
        SIGN_FIELDS.put("/api/public/order/filterquery", page);
        SIGN_FIELDS.put("/api/public/withdraw/filterquery", page);
    }

    private final String appId;
    private final String appSecret;
    private final String baseUrl;
    private int timeoutMillis = 60000;

    public UcashierClient(String appId, String appSecret, String baseUrl) {
        this.appId = appId;
        this.appSecret = appSecret;
        this.baseUrl = baseUrl;
    }

    public UcashierClient setTimeoutMillis(int timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
        return this;
    }

    /** params: merchantOrderNo, network, asset, amount, currency, notifyUrl, [redirectUrl, attach] */
    public Map<String, Object> createOrder(Map<String, String> params) {
        return call("/api/public/order/apply", params);
    }

    /**
     * params: merchantOrderNo, network, asset, cryptoAmount, toAddress, notifyUrl, [attach]
     * On NETWORK_ERROR the payout may already be on-chain: retry only with the same merchantOrderNo.
     */
    public Map<String, Object> createWithdraw(Map<String, String> params) {
        return call("/api/public/withdraw/apply", params);
    }

    /** Orders created in [startTime, endTime] (Unix seconds, &lt;= 7 days). */
    public Map<String, Object> queryOrders(long startTime, long endTime, int pageNo, int pageSize) {
        return call("/api/public/order/filterquery", page(startTime, endTime, pageNo, pageSize));
    }

    /** Payouts created in [startTime, endTime] (Unix seconds, &lt;= 7 days). */
    public Map<String, Object> queryWithdraws(long startTime, long endTime, int pageNo, int pageSize) {
        return call("/api/public/withdraw/filterquery", page(startTime, endTime, pageNo, pageSize));
    }

    /** body: raw request body. Returns the callback fields. */
    public Map<String, Object> verifyOrderNotify(String body) {
        return verify(body, ORDER_NOTIFY_FIELDS);
    }

    public Map<String, Object> verifyWithdrawNotify(String body) {
        return verify(body, WITHDRAW_NOTIFY_FIELDS);
    }

    /** Uppercase hex HMAC-MD5 of "k1=v1&amp;k2=v2" (keys in ASCII order, raw values). */
    public static String sign(Map<String, String> params, String secret) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
            text.append(text.length() == 0 ? "" : "&").append(e.getKey()).append('=').append(e.getValue());
        }
        try {
            Mac mac = Mac.getInstance("HmacMD5");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacMD5"));
            StringBuilder hex = new StringBuilder();
            for (byte b : mac.doFinal(text.toString().getBytes(StandardCharsets.UTF_8))) {
                hex.append(String.format("%02X", b & 0xFF));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> page(long startTime, long endTime, int pageNo, int pageSize) {
        Map<String, String> m = new HashMap<>();
        m.put("startTime", String.valueOf(startTime));
        m.put("endTime", String.valueOf(endTime));
        m.put("pageNo", String.valueOf(pageNo));
        m.put("pageSize", String.valueOf(pageSize));
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String path, Map<String, String> params) {
        Map<String, String> body = new LinkedHashMap<>(params);
        body.put("appId", appId);
        Map<String, String> signed = new HashMap<>();
        for (String f : SIGN_FIELDS.get(path)) {
            signed.put(f, body.containsKey(f) ? body.get(f) : "");
        }
        body.put("signature", sign(signed, appSecret));
        StringBuilder json = new StringBuilder();
        for (Map.Entry<String, String> e : body.entrySet()) {
            json.append(json.length() == 0 ? "{" : ",").append(Json.quote(e.getKey())).append(':').append(Json.quote(e.getValue()));
        }
        json.append('}');

        int status;
        String raw;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl + path).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(timeoutMillis);
            conn.setReadTimeout(timeoutMillis);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            // Cloudflare blocks the default Java UA.
            conn.setRequestProperty("User-Agent", "ucashier-sdk-java/1.0");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }
            status = conn.getResponseCode();
            raw = read(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
        } catch (IOException e) {
            throw new UcashierException("NETWORK_ERROR", e.toString(), "");
        }

        Object parsed;
        try {
            parsed = Json.parse(raw);
        } catch (RuntimeException e) {
            parsed = null;
        }
        Map<String, Object> env = parsed instanceof Map ? (Map<String, Object>) parsed : null;
        if (env == null || !(env.get("code") instanceof String)) {
            throw new UcashierException("HTTP_" + status, raw.length() > 512 ? raw.substring(0, 512) : raw, "");
        }
        if (!"100000".equals(env.get("code"))) {
            String msg = String.valueOf(env.get("message"));
            Object data = env.get("data");
            if (data instanceof String && !((String) data).isEmpty()) {
                msg += ": " + data;
            }
            throw new UcashierException((String) env.get("code"), msg, String.valueOf(env.get("requestId")));
        }
        return (Map<String, Object>) env.get("data");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> verify(String body, List<String> fields) {
        Object parsed;
        try {
            parsed = Json.parse(body);
        } catch (RuntimeException e) {
            parsed = null;
        }
        if (!(parsed instanceof Map)) {
            throw new UcashierException("INVALID_NOTIFY", "body is not a JSON object", "");
        }
        Map<String, Object> data = (Map<String, Object>) parsed;
        Map<String, String> signed = new HashMap<>();
        for (String f : fields) {
            signed.put(f, data.get(f) == null ? "" : String.valueOf(data.get(f)));
        }
        if (!appId.equals(signed.get("appId"))) {
            throw new UcashierException("INVALID_NOTIFY", "appId mismatch", "");
        }
        byte[] expected = sign(signed, appSecret).getBytes(StandardCharsets.UTF_8);
        byte[] actual = String.valueOf(data.get("signature")).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new UcashierException("INVALID_NOTIFY", "invalid signature", "");
        }
        return data;
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try (InputStream is = in) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            for (int n; (n = is.read(chunk)) != -1; ) {
                buf.write(chunk, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
