import Foundation
import UserNotifications

/// Intercepts content-free APNs doorbell pushes (`{"aps":{"mutable-content":1},"mailbox_id":"<32-hex>"}`),
/// fetches the encrypted envelope from ember-relay, decrypts it locally via `libember` + App Group
/// Keychain, and replaces the notification content with the calm plain-English alert in 1–2 seconds.
final class NotificationService: UNNotificationServiceExtension {
    private var contentHandler: ((UNNotificationContent) -> Void)?
    private var bestAttemptContent: UNMutableNotificationContent?

    override func didReceive(
        _ request: UNNotificationRequest,
        withContentHandler contentHandler: @escaping (UNNotificationContent) -> Void
    ) {
        self.contentHandler = contentHandler
        let content = (request.content.mutableCopy() as? UNMutableNotificationContent) ?? UNMutableNotificationContent()
        self.bestAttemptContent = content

        guard let mailboxId = request.content.userInfo["mailbox_id"] as? String else {
            contentHandler(content)
            return
        }

        Task {
            defer { contentHandler(content) }
            let members = EmberSharedDefaults.loadMembers()
            guard let meta = members.first(where: { $0.mailbox_id == mailboxId }) else { return }
            guard let circleKey = KeychainStore.loadCircleKey(deviceId: meta.device_id) else { return }
            guard let boxURL = try? EmberCore.relayBoxURL(relayURL: meta.relay_url, mailboxId: mailboxId) else { return }

            let fetched = await EmberRelayClient.fetchEnvelope(urlString: boxURL)
            let now = UInt64(Date().timeIntervalSince1970)
            guard let result = try? EmberCore.evaluateMember(
                meta: meta,
                circleKeyB64: circleKey,
                envelopeJSON: fetched.envelope,
                fetchError: fetched.error,
                nowUnixSecs: now
            ) else {
                content.title = "\(meta.device_name) (\(meta.app == "graphein" ? "Graphein" : "Hearth"))"
                content.subtitle = "Tamper warning"
                content.body = "Status check failed cryptographic verification."
                content.sound = .default
                return
            }

            EmberSharedDefaults.updateMembers { list in
                if let i = list.firstIndex(where: { $0.device_id == meta.device_id }) {
                    list[i].last_seen_seq = max(list[i].last_seen_seq, result.updatedSeq)
                    list[i].last_notified_seq = max(list[i].last_notified_seq, result.updatedSeq)
                }
            }

            let v = result.view
            content.title = "\(v.device_name) (\(v.appDisplayName))"
            if v.status_label == "Tamper warning" {
                content.subtitle = "Tamper warning"
                content.body = v.error ?? v.headline
            } else if v.cold {
                content.subtitle = "Gone cold"
                content.body = v.headline
            } else if let firstAlert = v.alerts.first {
                content.subtitle = v.status_label
                content.body = "\(v.headline): \(firstAlert.title)"
            } else {
                content.subtitle = v.status_label
                content.body = v.headline
            }
            content.sound = .default
        }
    }

    override func serviceExtensionTimeWillExpire() {
        if let contentHandler, let bestAttemptContent {
            contentHandler(bestAttemptContent)
        }
    }
}
