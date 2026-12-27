import Foundation

private final class NoRedirectDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }
}

/// Ephemeral TLS 1.2+ HTTP client shared between EmberApp and EmberNotificationService.
public enum EmberRelayClient {
    private static let maxBytes = 32 * 1024

    private static func makeSession() -> URLSession {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.tlsMinimumSupportedProtocolVersion = .TLSv12
        cfg.timeoutIntervalForRequest = 10
        cfg.timeoutIntervalForResource = 10
        return URLSession(configuration: cfg, delegate: NoRedirectDelegate(), delegateQueue: nil)
    }

    public static func fetchEnvelope(urlString: String) async -> (envelope: String?, error: String?) {
        guard let url = URL(string: urlString), url.scheme?.lowercased() == "https" else {
            return (nil, "Refused insecure relay URL")
        }
        var req = URLRequest(url: url)
        req.httpMethod = "GET"
        req.setValue("TirionEmber-iOS/0.1", forHTTPHeaderField: "User-Agent")
        req.setValue("application/json", forHTTPHeaderField: "Accept")

        let session = makeSession()
        defer { session.finishTasksAndInvalidate() }
        do {
            let (data, resp) = try await session.data(for: req)
            guard let http = resp as? HTTPURLResponse else { return (nil, "Non-HTTP response") }
            if http.statusCode == 404 { return (nil, nil) }
            if (300...399).contains(http.statusCode) { return (nil, "Redirect refused") }
            guard (200...299).contains(http.statusCode) else { return (nil, "Relay HTTP \(http.statusCode)") }
            guard data.count <= maxBytes else { return (nil, "Relay response too large") }
            return (String(data: data, encoding: .utf8), nil)
        } catch {
            return (nil, error.localizedDescription)
        }
    }

    public static func registerApnsDoorbell(relayURL: String, mailboxId: String, subId: String, apnsTokenHex: String) async {
        let base = relayURL.hasSuffix("/") ? String(relayURL.dropLast()) : relayURL
        guard let url = URL(string: "\(base)/v1/push/\(mailboxId)"), url.scheme?.lowercased() == "https" else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("TirionEmber-iOS/0.1", forHTTPHeaderField: "User-Agent")
        let payload: [String: String] = ["sub_id": subId, "kind": "apns", "token": apnsTokenHex]
        req.httpBody = try? JSONSerialization.data(withJSONObject: payload)
        let session = makeSession()
        defer { session.finishTasksAndInvalidate() }
        _ = try? await session.data(for: req)
    }

    public static func unregisterDoorbell(relayURL: String, mailboxId: String, subId: String) async {
        let base = relayURL.hasSuffix("/") ? String(relayURL.dropLast()) : relayURL
        guard let url = URL(string: "\(base)/v1/push/\(mailboxId)/\(subId)"), url.scheme?.lowercased() == "https" else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "DELETE"
        req.setValue("TirionEmber-iOS/0.1", forHTTPHeaderField: "User-Agent")
        let session = makeSession()
        defer { session.finishTasksAndInvalidate() }
        _ = try? await session.data(for: req)
    }
}

/// Shared App Group non-secret state (watched member metadata + push subscription ID).
public enum EmberSharedDefaults {
    private static let membersKey = "ember_watched_members_v1"
    private static let subIdKey = "ember_push_sub_id_v1"
    private static let apnsTokenKey = "ember_apns_token_v1"

    private static var defaults: UserDefaults {
        UserDefaults(suiteName: KeychainStore.appGroupId) ?? .standard
    }

    public static func loadMembers() -> [EmberWatchedMemberMeta] {
        guard let data = defaults.data(forKey: membersKey),
              let list = try? JSONDecoder().decode([EmberWatchedMemberMeta].self, from: data) else {
            return []
        }
        return list
    }

    public static func saveMembers(_ list: [EmberWatchedMemberMeta]) {
        if let data = try? JSONEncoder().encode(list) {
            defaults.set(data, forKey: membersKey)
        }
    }

    public static func getOrCreateSubId() -> String {
        if let existing = defaults.string(forKey: subIdKey), existing.count >= 32 {
            return existing
        }
        let id = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        defaults.set(id, forKey: subIdKey)
        return id
    }

    public static var apnsTokenHex: String? {
        get { defaults.string(forKey: apnsTokenKey) }
        set { defaults.set(newValue, forKey: apnsTokenKey) }
    }
}
