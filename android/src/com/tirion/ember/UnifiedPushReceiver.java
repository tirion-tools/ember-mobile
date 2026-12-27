package com.tirion.ember;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Receives UnifiedPush distributor events after authenticating the 128-bit distributor `token`
 * extra against our local subscription ID (blocking spoofed intents from co-resident apps):
 *   - NEW_ENDPOINT: registers the endpoint with ember-relay for every watched mailbox.
 *   - MESSAGE: content-free doorbell ping {"v":1,"mailbox_id":"<32-hex>"}; immediately fetches
 *     the encrypted envelope, decrypts locally via libember, and posts an urgent notification.
 */
public final class UnifiedPushReceiver extends BroadcastReceiver {
    private static final String ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT";
    private static final String ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE";
    private static final String ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED";

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    private static boolean tokenMatches(String expected, String provided) {
        if (expected == null || provided == null || expected.isEmpty()) return false;
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        final String action = intent.getAction();
        final String providedToken = intent.getStringExtra("token");
        final Context appCtx = context.getApplicationContext();
        final PendingResult pr = goAsync();

        if (ACTION_NEW_ENDPOINT.equals(action)) {
            final String endpoint = intent.getStringExtra("endpoint");
            EXEC.execute(() -> {
                try {
                    EmberRepository repo = new EmberRepository(appCtx);
                    if (!tokenMatches(repo.getOrCreateSubId(), providedToken)) return;
                    if (endpoint != null && !endpoint.isEmpty()) {
                        repo.registerAllDoorbells(endpoint);
                    }
                } finally {
                    pr.finish();
                }
            });
        } else if (ACTION_UNREGISTERED.equals(action)) {
            EXEC.execute(() -> {
                try {
                    EmberRepository repo = new EmberRepository(appCtx);
                    if (!tokenMatches(repo.getOrCreateSubId(), providedToken)) return;
                    repo.setUnifiedPushEndpoint(null);
                } finally {
                    pr.finish();
                }
            });
        } else if (ACTION_MESSAGE.equals(action)) {
            final byte[] rawBytes = intent.getByteArrayExtra("bytesMessage");
            final String strMsg = intent.getStringExtra("message");
            EXEC.execute(() -> {
                try {
                    EmberRepository repo = new EmberRepository(appCtx);
                    if (!tokenMatches(repo.getOrCreateSubId(), providedToken)) return;
                    String text = rawBytes != null
                            ? new String(rawBytes, StandardCharsets.UTF_8)
                            : (strMsg != null ? strMsg : "");
                    String mailboxId = null;
                    try {
                        JSONObject o = new JSONObject(text);
                        mailboxId = o.optString("mailbox_id", null);
                    } catch (Exception ignored) {}
                    repo.refreshByMailboxId(mailboxId);
                } finally {
                    pr.finish();
                }
            });
        } else {
            pr.finish();
        }
    }
}
