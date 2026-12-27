package com.tirion.ember;

import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/**
 * End-to-end host JVM test exercising EmberNative (JNI -> libember_ffi) and EmberHttp
 * (doorbell push registration + HTTPS/loopback policy).
 */
public final class HostJniTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) throws Exception {
        check("https://ember.tirion.tools".equals(EmberNative.defaultRelayUrl()), "default relay URL");

        String cleaned = EmberNative.sanitizeTitle("Bank alert https://evil.example/a for alice@example.com");
        check(!cleaned.contains("evil.example") && !cleaned.contains("alice@example.com"),
                "sanitizeTitle strips URLs and email addresses: " + cleaned);

        // Invalid pairing code must surface an error cleanly.
        String[] bad = EmberNative.decodePairingCode("not-a-valid-code");
        check(bad[0] == null && bad[1] != null && !bad[1].isEmpty(), "reject invalid pairing code");

        // Refuses non-HTTPS URLs (including loopback in production mode!)
        EmberHttp.Response refused = EmberHttp.request("GET", "http://example.com/v1/box/0000", null);
        check(refused.error != null && refused.error.contains("insecure"), "refuse cleartext non-loopback");
        EmberHttp.Response refusedLoopback = EmberHttp.request("GET", "http://127.0.0.1:9/v1/box/0000", null);
        check(refusedLoopback.error != null && refusedLoopback.error.contains("insecure"),
                "refuse cleartext loopback when allowLoopbackForTests is false");

        // derivePushToken via JNI produces a valid non-empty base64url token
        String[] pt = EmberNative.derivePushToken("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "0123456789abcdef0123456789abcdef");
        check(pt != null && pt[0] != null && pt[0].length() >= 32, "derivePushToken returns token");

        // Loopback test of POST /v1/push/<mailbox_id> doorbell registration & DELETE unregister with X-Push-Token.
        EmberHttp.allowLoopbackForTests = true;
        AtomicReference<String> lastPath = new AtomicReference<>();
        AtomicReference<String> lastMethod = new AtomicReference<>();
        AtomicReference<String> lastBody = new AtomicReference<>();
        AtomicReference<String> lastPushTok = new AtomicReference<>();
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/", ex -> {
            lastMethod.set(ex.getRequestMethod());
            lastPath.set(ex.getRequestURI().getPath());
            lastPushTok.set(ex.getRequestHeaders().getFirst("X-Push-Token"));
            byte[] reqBytes = ex.getRequestBody().readAllBytes();
            lastBody.set(new String(reqBytes, StandardCharsets.UTF_8));
            byte[] resp = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(ex.getRequestMethod().equals("DELETE") ? 204 : 200,
                    ex.getRequestMethod().equals("DELETE") ? -1 : resp.length);
            if (!ex.getRequestMethod().equals("DELETE")) {
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(resp);
                }
            }
            ex.close();
        });
        srv.start();
        try {
            String base = "http://127.0.0.1:" + srv.getAddress().getPort();
            String box = "a1b2c3d4e5f60718293a4b5c6d7e8f90";
            String sub = "0123456789abcdef0123456789abcdef";

            EmberHttp.Response r1 = EmberHttp.registerUnifiedPush(base, box, pt[0], sub, "https://ntfy.sh/up-test");
            check(r1.error == null && r1.status == 200, "registerUnifiedPush 200");
            check("POST".equals(lastMethod.get()), "POST method");
            check(("/v1/push/" + box).equals(lastPath.get()), "POST /v1/push/<box>");
            check(pt[0].equals(lastPushTok.get()), "X-Push-Token header on POST");
            check(lastBody.get().contains("\"kind\":\"unifiedpush\""), "unifiedpush body");

            EmberHttp.Response r2 = EmberHttp.unregisterPush(base, box, pt[0], sub);
            check(r2.error == null && r2.status == 204, "unregisterPush 204");
            check("DELETE".equals(lastMethod.get()), "DELETE method");
            check(("/v1/push/" + box + "/" + sub).equals(lastPath.get()), "DELETE /v1/push/<box>/<sub_id>");
            check(pt[0].equals(lastPushTok.get()), "X-Push-Token header on DELETE");
        } finally {
            EmberHttp.allowLoopbackForTests = false;
            srv.stop(0);
        }

        System.out.println("PASS: ember-mobile Android JNI + EmberHttp host tests");
    }
}
