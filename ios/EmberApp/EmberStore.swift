import Foundation
import UserNotifications

@MainActor
final class EmberStore: ObservableObject {
    @Published var views: [EmberMemberView] = []
    @Published var isRefreshing = false
    @Published var statusMessage = ""
    @Published var apnsConnected = EmberSharedDefaults.apnsTokenHex != nil

    init() {
        views = EmberSharedDefaults.loadMembers().map { meta in
            EmberMemberView(
                app: meta.app,
                device_id: meta.device_id,
                device_name: meta.device_name,
                status_color: "yellow",
                status_label: "Waiting",
                headline: "Waiting for first check-in",
                cold: false,
                last_seen_unix_secs: nil,
                age_label: "",
                os_family: nil,
                app_version: nil,
                protection_active: false,
                guardian_locked: false,
                urgent_count: 0,
                warning_count: 0,
                alerts: [],
                error: nil
            )
        }
    }

    func addMember(pairingCode: String, offlineAfterHours: UInt64) async -> String? {
        do {
            let payload = try EmberCore.decodePairingCode(pairingCode)
            let mailboxId = try EmberCore.deriveMailboxId(
                circleKeyB64: payload.circle_key_b64,
                deviceId: payload.device_id,
                legacyHearthV1: payload.legacy_hearth_v1
            )
            try KeychainStore.saveCircleKey(payload.circle_key_b64, deviceId: payload.device_id)

            let meta = EmberWatchedMemberMeta(
                app: payload.app,
                device_id: payload.device_id,
                device_name: payload.device_name,
                relay_url: payload.transport.base_url,
                offline_after_hours: max(1, min(offlineAfterHours, 30 * 24)),
                last_seen_seq: 0,
                legacy_hearth_v1: payload.legacy_hearth_v1,
                mailbox_id: mailboxId,
                last_notified_seq: 0,
                notified_cold: false
            )
            EmberSharedDefaults.updateMembers { list in
                list.removeAll { $0.device_id == meta.device_id }
                list.append(meta)
            }

            if let token = EmberSharedDefaults.apnsTokenHex,
               let pushToken = try? EmberCore.derivePushToken(circleKeyB64: payload.circle_key_b64, deviceId: payload.device_id) {
                await EmberRelayClient.registerApnsDoorbell(
                    relayURL: meta.relay_url,
                    mailboxId: meta.mailbox_id,
                    pushToken: pushToken,
                    subId: EmberSharedDefaults.getOrCreateSubId(),
                    apnsTokenHex: token
                )
            }
            await refreshAll(allowNotify: false)
            return nil
        } catch {
            return error.localizedDescription
        }
    }

    func removeMember(deviceId: String) async {
        let circleKey = KeychainStore.loadCircleKey(deviceId: deviceId)
        var removed: EmberWatchedMemberMeta?
        EmberSharedDefaults.updateMembers { list in
            removed = list.first { $0.device_id == deviceId }
            list.removeAll { $0.device_id == deviceId }
        }
        KeychainStore.deleteCircleKey(deviceId: deviceId)
        views.removeAll { $0.device_id == deviceId }
        if let m = removed, let ck = circleKey,
           let pushToken = try? EmberCore.derivePushToken(circleKeyB64: ck, deviceId: m.device_id) {
            await EmberRelayClient.unregisterDoorbell(
                relayURL: m.relay_url,
                mailboxId: m.mailbox_id,
                pushToken: pushToken,
                subId: EmberSharedDefaults.getOrCreateSubId()
            )
        }
    }

    func onApnsToken(_ tokenHex: String) async {
        EmberSharedDefaults.apnsTokenHex = tokenHex
        apnsConnected = true
        let subId = EmberSharedDefaults.getOrCreateSubId()
        for m in EmberSharedDefaults.loadMembers() {
            if let ck = KeychainStore.loadCircleKey(deviceId: m.device_id),
               let pushToken = try? EmberCore.derivePushToken(circleKeyB64: ck, deviceId: m.device_id) {
                await EmberRelayClient.registerApnsDoorbell(
                    relayURL: m.relay_url,
                    mailboxId: m.mailbox_id,
                    pushToken: pushToken,
                    subId: subId,
                    apnsTokenHex: tokenHex
                )
            }
        }
    }

    func refreshAll(allowNotify: Bool) async {
        isRefreshing = true
        defer { isRefreshing = false }

        var members = EmberSharedDefaults.loadMembers()
        var nextViews: [EmberMemberView] = []
        let now = UInt64(Date().timeIntervalSince1970)

        for i in members.indices {
            let meta = members[i]
            guard let circleKey = KeychainStore.loadCircleKey(deviceId: meta.device_id) else {
                nextViews.append(EmberMemberView(
                    app: meta.app,
                    device_id: meta.device_id,
                    device_name: meta.device_name,
                    status_color: "red",
                    status_label: "Check failed",
                    headline: "Key missing from Keychain",
                    cold: false,
                    last_seen_unix_secs: nil,
                    age_label: "",
                    os_family: nil,
                    app_version: nil,
                    protection_active: false,
                    guardian_locked: false,
                    urgent_count: 0,
                    warning_count: 0,
                    alerts: [],
                    error: "Re-add this device's pairing code."
                ))
                continue
            }

            let boxURL = try? EmberCore.relayBoxURL(relayURL: meta.relay_url, mailboxId: meta.mailbox_id)
            let fetched = boxURL != nil
                ? await EmberRelayClient.fetchEnvelope(urlString: boxURL!)
                : (envelope: nil, error: "Invalid relay URL")

            if let eval = try? EmberCore.evaluateMember(
                meta: meta,
                circleKeyB64: circleKey,
                envelopeJSON: fetched.envelope,
                fetchError: fetched.error,
                nowUnixSecs: now
            ) {
                members[i].last_seen_seq = max(members[i].last_seen_seq, eval.updatedSeq)
                if allowNotify {
                    Self.maybeScheduleLocalNotification(meta: &members[i], view: eval.view)
                }
                nextViews.append(eval.view)
            }
        }

        let snapshotMembers = members
        EmberSharedDefaults.updateMembers { cur in
            for i in cur.indices {
                if let ev = snapshotMembers.first(where: { $0.device_id == cur[i].device_id }) {
                    cur[i].last_seen_seq = max(cur[i].last_seen_seq, ev.last_seen_seq)
                    cur[i].last_notified_seq = max(cur[i].last_notified_seq, ev.last_notified_seq)
                    cur[i].notified_cold = ev.notified_cold
                }
            }
        }
        let aliveIds = Set(EmberSharedDefaults.loadMembers().map(\.device_id))
        views = nextViews.filter { aliveIds.contains($0.device_id) }
        statusMessage = nextViews.isEmpty ? "No family devices yet." : "Checked \(nextViews.count) \(nextViews.count == 1 ? "device" : "devices")."
    }

    private static func maybeScheduleLocalNotification(meta: inout EmberWatchedMemberMeta, view: EmberMemberView) {
        let title = "\(view.device_name) (\(view.appDisplayName))"
        if view.cold {
            if !meta.notified_cold {
                meta.notified_cold = true
                postLocal(id: "cold-\(meta.device_id)", title: "\(title) — Gone cold", body: view.headline)
            }
            return
        }
        meta.notified_cold = false
        if view.status_color == "red" && meta.last_seen_seq > meta.last_notified_seq {
            meta.last_notified_seq = meta.last_seen_seq
            let body = view.alerts.first.map { "\(view.headline): \($0.title)" } ?? view.headline
            postLocal(id: "urgent-\(meta.device_id)-\(meta.last_seen_seq)", title: "\(title) — Needs attention", body: body)
        }
    }

    private static func postLocal(id: String, title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let req = UNNotificationRequest(identifier: id, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(req)
    }
}
