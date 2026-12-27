package com.tirion.ember;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.HttpsURLConnection;

/**
 * Strict TLS 1.2+ HTTP client for ember-relay (strictly HTTPS-only in production; loopback HTTP
 * allowed solely when host tests set `allowLoopbackForTests = true`; refuses 3xx redirects;
 * caps response body at 32 KiB).
 */
public final class EmberHttp {
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_RESPONSE_BYTES = 32 * 1024;
    static volatile boolean allowLoopbackForTests = false;

    public static final class Response {
        public final int status;
        public final String body;
        public final String error;

        public Response(int status, String body, String error) {
            this.status = status;
            this.body = body;
            this.error = error;
        }
    }

    private EmberHttp() {}

    public static Response request(String method, String urlStr, String jsonBody) {
        return request(method, urlStr, jsonBody, null);
    }

    public static Response request(String method, String urlStr, String jsonBody, String pushToken) {
        HttpURLConnection conn = null;
        try {
            URL url = URI.create(urlStr).toURL();
            String proto = url.getProtocol();
            boolean loopback = allowLoopbackForTests && "http".equalsIgnoreCase(proto)
                    && ("127.0.0.1".equals(url.getHost()) || "localhost".equals(url.getHost()));
            if (!"https".equalsIgnoreCase(proto) && !loopback) {
                return new Response(0, null, "Refused insecure relay URL");
            }
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) {
                ((HttpsURLConnection) conn).setHostnameVerifier(HttpsURLConnection.getDefaultHostnameVerifier());
            }
            conn.setRequestMethod(method);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "TirionEmber-Android/0.2");
            conn.setRequestProperty("Accept", "application/json");
            if (pushToken != null && !pushToken.isEmpty()) {
                conn.setRequestProperty("X-Push-Token", pushToken);
            }

            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
            }

            int status = conn.getResponseCode();
            if (status >= 300 && status <= 399) {
                return new Response(0, null, "Relay redirect refused (HTTP " + status + ")");
            }
            String body = "";
            if (status != 204 && status != 304) {
                InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                if (is != null) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    int total = 0;
                    while ((n = is.read(buf)) > 0) {
                        if (total + n > MAX_RESPONSE_BYTES) {
                            is.close();
                            return new Response(0, null, "Relay response too large");
                        }
                        baos.write(buf, 0, n);
                        total += n;
                    }
                    is.close();
                    body = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            return new Response(status, body, null);
        } catch (Exception e) {
            return new Response(0, null, e.getMessage() != null ? e.getMessage() : "Network error");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static Response registerUnifiedPush(String relayUrl, String mailboxId, String pushToken,
                                               String subId, String endpoint) {
        String cleanBase = relayUrl.endsWith("/") ? relayUrl.substring(0, relayUrl.length() - 1) : relayUrl;
        String url = cleanBase + "/v1/push/" + mailboxId;
        String payload = "{\"sub_id\":\"" + jsonEscape(subId) + "\",\"kind\":\"unifiedpush\",\"endpoint\":\""
                + jsonEscape(endpoint) + "\"}";
        return request("POST", url, payload, pushToken);
    }

    public static Response unregisterPush(String relayUrl, String mailboxId, String pushToken, String subId) {
        String cleanBase = relayUrl.endsWith("/") ? relayUrl.substring(0, relayUrl.length() - 1) : relayUrl;
        return request("DELETE", cleanBase + "/v1/push/" + mailboxId + "/" + subId, null, pushToken);
    }

    private static String jsonEscape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c >= 0x20) sb.append(c);
        }
        return sb.toString();
    }
}
