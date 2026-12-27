package com.tirion.ember;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Thread-safe watched-member store + relay evaluator + deduplicated notification trigger.
 * Circle Keys live strictly in AndroidKeyStore via KeyStoreVault; SharedPreferences holds
 * only non-secret device metadata and cached status views.
 */
public final class EmberRepository {
    private static final String PREFS_NAME = "ember_state";
    private static final String KEY_MEMBERS = "watched_members_json";
    private static final String KEY_VIEWS = "cached_views_json";
    private static final String KEY_SUB_ID = "push_sub_id";
    private static final String KEY_UP_ENDPOINT = "unifiedpush_endpoint";
    private static final String KEY_UP_DISTRIBUTOR = "unifiedpush_distributor";

    public static final class WatchedMember {
        public String app = "hearth";
        public String deviceId;
        public String deviceName;
        public String relayUrl;
        public long offlineAfterHours = 24;
        public long lastSeenSeq = 0;
        public boolean legacyHearthV1 = false;
        public String mailboxId;
        public long lastNotifiedSeq = 0;
        public boolean notifiedCold = false;
    }

    public static final class MemberCard {
        public String app = "hearth";
        public String deviceId;
        public String deviceName;
        public String statusColor = "yellow";
        public String statusLabel = "Waiting";
        public String headline = "Waiting for first check-in";
        public boolean cold = false;
        public String ageLabel = "";
        public int urgentCount = 0;
        public int warningCount = 0;
        public String error = "";
        public List<String> alertTitles = new ArrayList<>();
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final KeyStoreVault vault;

    public EmberRepository(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.vault = new KeyStoreVault(this.ctx);
    }

    public synchronized String getOrCreateSubId() {
        String existing = prefs.getString(KEY_SUB_ID, null);
        if (existing != null && existing.length() >= 32) return existing;
        byte[] raw = new byte[16];
        new SecureRandom().nextBytes(raw);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : raw) sb.append(String.format("%02x", b));
        String id = sb.toString();
        prefs.edit().putString(KEY_SUB_ID, id).apply();
        return id;
    }

    public synchronized String getUnifiedPushEndpoint() {
        return prefs.getString(KEY_UP_ENDPOINT, null);
    }

    public synchronized void setUnifiedPushEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isEmpty()) {
            prefs.edit().remove(KEY_UP_ENDPOINT).apply();
        } else {
            prefs.edit().putString(KEY_UP_ENDPOINT, endpoint).apply();
        }
    }

    public synchronized String getUnifiedPushDistributor() {
        return prefs.getString(KEY_UP_DISTRIBUTOR, null);
    }

    public synchronized void setUnifiedPushDistributor(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            prefs.edit().remove(KEY_UP_DISTRIBUTOR).apply();
        } else {
            prefs.edit().putString(KEY_UP_DISTRIBUTOR, pkg).apply();
        }
    }

    public synchronized List<WatchedMember> loadMembers() {
        List<WatchedMember> out = new ArrayList<>();
        String raw = prefs.getString(KEY_MEMBERS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                WatchedMember m = new WatchedMember();
                m.app = o.optString("app", "hearth");
                m.deviceId = o.optString("device_id", "");
                m.deviceName = o.optString("device_name", "");
                m.relayUrl = o.optString("relay_url", EmberNative.defaultRelayUrl());
                m.offlineAfterHours = o.optLong("offline_after_hours", 24);
                m.lastSeenSeq = o.optLong("last_seen_seq", 0);
                m.legacyHearthV1 = o.optBoolean("legacy_hearth_v1", false);
                m.mailboxId = o.optString("mailbox_id", "");
                m.lastNotifiedSeq = o.optLong("last_notified_seq", 0);
                m.notifiedCold = o.optBoolean("notified_cold", false);
                if (!m.deviceId.isEmpty()) out.add(m);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private synchronized void saveMembers(List<WatchedMember> members) {
        JSONArray arr = new JSONArray();
        for (WatchedMember m : members) {
            try {
                JSONObject o = new JSONObject();
                o.put("app", m.app);
                o.put("device_id", m.deviceId);
                o.put("device_name", m.deviceName);
                o.put("relay_url", m.relayUrl);
                o.put("offline_after_hours", m.offlineAfterHours);
                o.put("last_seen_seq", m.lastSeenSeq);
                o.put("legacy_hearth_v1", m.legacyHearthV1);
                o.put("mailbox_id", m.mailboxId != null ? m.mailboxId : "");
                o.put("last_notified_seq", m.lastNotifiedSeq);
                o.put("notified_cold", m.notifiedCold);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_MEMBERS, arr.toString()).apply();
    }

    public synchronized List<MemberCard> loadCachedCards() {
        List<MemberCard> out = new ArrayList<>();
        String raw = prefs.getString(KEY_VIEWS, null);
        if (raw != null) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(cardFromJson(o));
                }
                if (!out.isEmpty()) return out;
            } catch (Exception ignored) {}
        }
        for (WatchedMember m : loadMembers()) {
            MemberCard c = new MemberCard();
            c.app = m.app;
            c.deviceId = m.deviceId;
            c.deviceName = m.deviceName;
            out.add(c);
        }
        return out;
    }

    private synchronized void saveCachedCards(List<MemberCard> cards) {
        JSONArray arr = new JSONArray();
        for (MemberCard c : cards) {
            try {
                JSONObject o = new JSONObject();
                o.put("app", c.app);
                o.put("device_id", c.deviceId);
                o.put("device_name", c.deviceName);
                o.put("status_color", c.statusColor);
                o.put("status_label", c.statusLabel);
                o.put("headline", c.headline);
                o.put("cold", c.cold);
                o.put("age_label", c.ageLabel);
                o.put("urgent_count", c.urgentCount);
                o.put("warning_count", c.warningCount);
                o.put("error", c.error);
                JSONArray alerts = new JSONArray();
                for (String t : c.alertTitles) alerts.put(t);
                o.put("alert_titles", alerts);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_VIEWS, arr.toString()).apply();
    }

    /**
     * Decodes an ember-v1:... or legacy hearth-family-v1:... pairing code, stores the Circle Key
     * wrapped in AndroidKeyStore, and adds the member. Returns null on success or an error message.
     */
    public String addMember(String pairingCode, long offlineAfterHours) {
        String[] res = EmberNative.decodePairingCode(pairingCode == null ? "" : pairingCode.trim());
        if (res == null || res[0] == null) {
            return (res != null && res[1] != null) ? res[1] : "Invalid pairing code";
        }
        try {
            JSONObject p = new JSONObject(res[0]);
            String deviceId = p.getString("device_id");
            String deviceName = p.optString("device_name", "Family device");
            String app = p.optString("app", "hearth");
            String circleKey = p.getString("circle_key_b64");
            boolean legacy = p.optBoolean("legacy_hearth_v1", false);
            JSONObject tr = p.optJSONObject("transport");
            String relayUrl = tr != null ? tr.optString("base_url", EmberNative.defaultRelayUrl())
                    : EmberNative.defaultRelayUrl();

            String[] mb = EmberNative.deriveMailboxId(circleKey, deviceId, legacy);
            if (mb == null || mb[0] == null) {
                return (mb != null && mb[1] != null) ? mb[1] : "Could not derive mailbox ID";
            }

            vault.putCircleKey(deviceId, circleKey);

            WatchedMember m = new WatchedMember();
            m.app = app;
            m.deviceId = deviceId;
            m.deviceName = deviceName;
            m.relayUrl = relayUrl;
            m.offlineAfterHours = Math.max(1, Math.min(offlineAfterHours, 30L * 24L));
            m.lastSeenSeq = 0;
            m.legacyHearthV1 = legacy;
            m.mailboxId = mb[0];

            synchronized (this) {
                List<WatchedMember> list = loadMembers();
                list.removeIf(x -> x.deviceId.equals(deviceId));
                list.add(m);
                saveMembers(list);
            }

            // Register UnifiedPush doorbell if already connected.
            String ep = getUnifiedPushEndpoint();
            if (ep != null && !ep.isEmpty()) {
                String[] pt = EmberNative.derivePushToken(circleKey, deviceId);
                if (pt != null && pt[0] != null) {
                    EmberHttp.registerUnifiedPush(m.relayUrl, m.mailboxId, pt[0], getOrCreateSubId(), ep);
                }
            }
            return null;
        } catch (Exception e) {
            return e.getMessage() != null ? e.getMessage() : "Could not save family device";
        }
    }

    public void removeMember(String deviceId) {
        WatchedMember removed = null;
        String circleKey = vault.getCircleKey(deviceId);
        synchronized (this) {
            List<WatchedMember> list = loadMembers();
            for (WatchedMember m : list) {
                if (m.deviceId.equals(deviceId)) {
                    removed = m;
                    break;
                }
            }
            list.removeIf(m -> m.deviceId.equals(deviceId));
            saveMembers(list);

            List<MemberCard> cards = loadCachedCards();
            cards.removeIf(c -> c.deviceId.equals(deviceId));
            saveCachedCards(cards);
        }
        vault.removeCircleKey(deviceId);
        if (removed != null && removed.mailboxId != null && !removed.mailboxId.isEmpty() && circleKey != null) {
            String[] pt = EmberNative.derivePushToken(circleKey, deviceId);
            if (pt != null && pt[0] != null) {
                EmberHttp.unregisterPush(removed.relayUrl, removed.mailboxId, pt[0], getOrCreateSubId());
            }
        }
    }

    public void registerAllDoorbells(String endpoint) {
        setUnifiedPushEndpoint(endpoint);
        String subId = getOrCreateSubId();
        for (WatchedMember m : loadMembers()) {
            if (m.mailboxId != null && !m.mailboxId.isEmpty()) {
                String ck = vault.getCircleKey(m.deviceId);
                if (ck != null) {
                    String[] pt = EmberNative.derivePushToken(ck, m.deviceId);
                    if (pt != null && pt[0] != null) {
                        EmberHttp.registerUnifiedPush(m.relayUrl, m.mailboxId, pt[0], subId, endpoint);
                    }
                }
            }
        }
    }

    /**
     * Merges updated sequence/notification fields back into the CURRENT saved list under lock
     * so concurrent removeMember() calls can never be resurrected by an in-flight refresh.
     */
    private synchronized List<MemberCard> commitRefreshUpdates(List<WatchedMember> evaluated,
                                                               List<MemberCard> newCards) {
        List<WatchedMember> current = loadMembers();
        for (WatchedMember cur : current) {
            for (WatchedMember ev : evaluated) {
                if (cur.deviceId.equals(ev.deviceId)) {
                    cur.lastSeenSeq = Math.max(cur.lastSeenSeq, ev.lastSeenSeq);
                    cur.lastNotifiedSeq = Math.max(cur.lastNotifiedSeq, ev.lastNotifiedSeq);
                    cur.notifiedCold = ev.notifiedCold;
                    if (ev.mailboxId != null && !ev.mailboxId.isEmpty()) cur.mailboxId = ev.mailboxId;
                    break;
                }
            }
        }
        saveMembers(current);

        List<MemberCard> filtered = new ArrayList<>();
        for (MemberCard c : newCards) {
            for (WatchedMember cur : current) {
                if (cur.deviceId.equals(c.deviceId)) {
                    filtered.add(c);
                    break;
                }
            }
        }
        saveCachedCards(filtered);
        return filtered;
    }

    /**
     * Refreshes all watched members over ember-relay, evaluates them through libember,
     * persists anti-replay last_seen_seq, and triggers local OS alerts for new urgent or gone-cold events.
     */
    public List<MemberCard> refreshAll(boolean allowNotify) {
        List<WatchedMember> members = loadMembers();
        List<MemberCard> cards = new ArrayList<>();
        long nowSecs = System.currentTimeMillis() / 1000L;

        for (WatchedMember m : members) {
            cards.add(evaluateOne(m, nowSecs, allowNotify));
        }
        return commitRefreshUpdates(members, cards);
    }

    /**
     * Instant doorbell wake-up path: refreshes the single watched member whose mailbox_id matched
     * the content-free UnifiedPush ping, and fires an immediate high-priority alert if urgent.
     */
    public void refreshByMailboxId(String mailboxId) {
        if (mailboxId == null || mailboxId.isEmpty()) {
            refreshAll(true);
            return;
        }
        List<WatchedMember> members = loadMembers();
        long nowSecs = System.currentTimeMillis() / 1000L;
        for (WatchedMember m : members) {
            if (mailboxId.equals(m.mailboxId)) {
                MemberCard updated = evaluateOne(m, nowSecs, true);
                synchronized (this) {
                    List<WatchedMember> cur = loadMembers();
                    boolean stillPresent = false;
                    for (WatchedMember x : cur) {
                        if (x.deviceId.equals(m.deviceId)) {
                            x.lastSeenSeq = Math.max(x.lastSeenSeq, m.lastSeenSeq);
                            x.lastNotifiedSeq = Math.max(x.lastNotifiedSeq, m.lastNotifiedSeq);
                            x.notifiedCold = m.notifiedCold;
                            stillPresent = true;
                            break;
                        }
                    }
                    if (stillPresent) {
                        saveMembers(cur);
                        List<MemberCard> cards = loadCachedCards();
                        cards.removeIf(c -> c.deviceId.equals(m.deviceId));
                        cards.add(updated);
                        saveCachedCards(cards);
                    }
                }
                break;
            }
        }
    }

    private MemberCard evaluateOne(WatchedMember m, long nowSecs, boolean allowNotify) {
        String circleKey = vault.getCircleKey(m.deviceId);
        if (circleKey == null) {
            MemberCard c = new MemberCard();
            c.app = m.app;
            c.deviceId = m.deviceId;
            c.deviceName = m.deviceName;
            c.statusColor = "red";
            c.statusLabel = "Check failed";
            c.headline = "Key missing from Android Keystore";
            c.error = "Re-add this device's pairing code.";
            return c;
        }

        String envelopeJson = null;
        String fetchError = null;
        String[] mb = EmberNative.deriveMailboxId(circleKey, m.deviceId, m.legacyHearthV1);
        if (mb == null || mb[0] == null) {
            fetchError = (mb != null && mb[1] != null) ? mb[1] : "Failed to derive mailbox ID";
        } else {
            m.mailboxId = mb[0];
            String[] urlRes = EmberNative.relayBoxUrl(m.relayUrl, mb[0]);
            if (urlRes == null || urlRes[0] == null) {
                fetchError = (urlRes != null && urlRes[1] != null) ? urlRes[1] : "Invalid relay URL";
            } else {
                EmberHttp.Response resp = EmberHttp.request("GET", urlRes[0], null);
                if (resp.error != null) {
                    fetchError = resp.error;
                } else if (resp.status == 404) {
                    // Waiting for first check-in
                } else if (resp.status >= 200 && resp.status < 300) {
                    envelopeJson = resp.body;
                } else {
                    fetchError = "Relay returned HTTP " + resp.status;
                }
            }
        }

        try {
            JSONObject memberObj = new JSONObject();
            memberObj.put("app", m.app);
            memberObj.put("device_id", m.deviceId);
            memberObj.put("device_name", m.deviceName);
            memberObj.put("circle_key_b64", circleKey);
            JSONObject tr = new JSONObject();
            tr.put("kind", "relay");
            tr.put("base_url", m.relayUrl);
            memberObj.put("transport", tr);
            memberObj.put("offline_after_hours", m.offlineAfterHours);
            memberObj.put("last_seen_seq", m.lastSeenSeq);
            memberObj.put("legacy_hearth_v1", m.legacyHearthV1);

            String[] eval = EmberNative.evaluateMember(memberObj.toString(), envelopeJson, fetchError, nowSecs);
            if (eval == null || eval[0] == null) {
                MemberCard errCard = new MemberCard();
                errCard.app = m.app;
                errCard.deviceId = m.deviceId;
                errCard.deviceName = m.deviceName;
                errCard.statusColor = "red";
                errCard.statusLabel = "Check failed";
                errCard.headline = "Couldn't read status";
                errCard.error = (eval != null && eval[2] != null) ? eval[2] : "Evaluation failed";
                return errCard;
            }

            if (eval[1] != null) {
                JSONObject upd = new JSONObject(eval[1]);
                long newSeq = upd.optLong("last_seen_seq", m.lastSeenSeq);
                if (newSeq > m.lastSeenSeq) m.lastSeenSeq = newSeq;
            }

            MemberCard card = cardFromMemberViewJson(new JSONObject(eval[0]));
            if (allowNotify) {
                maybeNotify(m, card);
            }
            return card;
        } catch (Exception e) {
            MemberCard errCard = new MemberCard();
            errCard.app = m.app;
            errCard.deviceId = m.deviceId;
            errCard.deviceName = m.deviceName;
            errCard.statusColor = "red";
            errCard.statusLabel = "Check failed";
            errCard.error = e.getMessage() != null ? e.getMessage() : "Parse error";
            return errCard;
        }
    }

    private void maybeNotify(WatchedMember m, MemberCard card) {
        String appLabel = "graphein".equals(card.app) ? "Graphein" : "Hearth";
        String title = card.deviceName + " (" + appLabel + ")";

        if (card.cold) {
            if (!m.notifiedCold) {
                m.notifiedCold = true;
                String body = card.headline.isEmpty() ? "Device has gone cold." : card.headline;
                EmberNotifier.notifyAlert(ctx, m.deviceId, title + " — Gone cold", body, true);
            }
            return;
        }
        m.notifiedCold = false;

        if ("red".equals(card.statusColor) && m.lastSeenSeq > m.lastNotifiedSeq) {
            m.lastNotifiedSeq = m.lastSeenSeq;
            String body = card.headline;
            if (!card.alertTitles.isEmpty()) {
                body = card.headline + ": " + card.alertTitles.get(0);
            }
            EmberNotifier.notifyAlert(ctx, m.deviceId, title + " — Needs attention", body, true);
        }
    }

    private static MemberCard cardFromMemberViewJson(JSONObject o) {
        MemberCard c = new MemberCard();
        c.app = o.optString("app", "hearth");
        c.deviceId = o.optString("device_id", "");
        c.deviceName = o.optString("device_name", "Family device");
        c.statusColor = o.optString("status_color", "yellow");
        c.statusLabel = o.optString("status_label", "Waiting");
        c.headline = o.optString("headline", "");
        c.cold = o.optBoolean("cold", false);
        c.ageLabel = o.optString("age_label", "");
        c.urgentCount = o.optInt("urgent_count", 0);
        c.warningCount = o.optInt("warning_count", 0);
        c.error = o.isNull("error") ? "" : o.optString("error", "");
        JSONArray alerts = o.optJSONArray("alerts");
        if (alerts != null) {
            for (int i = 0; i < alerts.length() && i < 3; i++) {
                JSONObject a = alerts.optJSONObject(i);
                if (a != null) {
                    String t = a.optString("title", "");
                    if (!t.isEmpty()) c.alertTitles.add(t);
                }
            }
        }
        return c;
    }

    private static MemberCard cardFromJson(JSONObject o) {
        MemberCard c = new MemberCard();
        c.app = o.optString("app", "hearth");
        c.deviceId = o.optString("device_id", "");
        c.deviceName = o.optString("device_name", "Family device");
        c.statusColor = o.optString("status_color", "yellow");
        c.statusLabel = o.optString("status_label", "Waiting");
        c.headline = o.optString("headline", "");
        c.cold = o.optBoolean("cold", false);
        c.ageLabel = o.optString("age_label", "");
        c.urgentCount = o.optInt("urgent_count", 0);
        c.warningCount = o.optInt("warning_count", 0);
        c.error = o.optString("error", "");
        JSONArray alerts = o.optJSONArray("alert_titles");
        if (alerts != null) {
            for (int i = 0; i < alerts.length(); i++) {
                String t = alerts.optString(i, "");
                if (!t.isEmpty()) c.alertTitles.add(t);
            }
        }
        return c;
    }
}
