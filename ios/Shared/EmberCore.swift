import Foundation
import EmberFFI

public enum EmberError: LocalizedError {
    case core(String)
    case encoding(String)

    public var errorDescription: String? {
        switch self {
        case .core(let m): return m
        case .encoding(let m): return m
        }
    }
}

public struct EmberTransport: Codable, Equatable {
    public let kind: String
    public let base_url: String
}

public struct EmberPairingPayload: Codable, Equatable {
    public let v: UInt32
    public let app: String
    public let device_id: String
    public let device_name: String
    public let circle_key_b64: String
    public let transport: EmberTransport
    public let legacy_hearth_v1: Bool
}

public struct EmberWatchedMemberMeta: Codable, Equatable, Identifiable {
    public var id: String { device_id }
    public var app: String
    public var device_id: String
    public var device_name: String
    public var relay_url: String
    public var offline_after_hours: UInt64
    public var last_seen_seq: UInt64
    public var legacy_hearth_v1: Bool
    public var mailbox_id: String
    public var last_notified_seq: UInt64
    public var notified_cold: Bool
}

public struct EmberAlertSummary: Codable, Equatable, Hashable {
    public let category: String
    public let urgent: Bool
    public let title: String
}

public struct EmberMemberView: Codable, Equatable, Identifiable {
    public var id: String { device_id }
    public let app: String
    public let device_id: String
    public let device_name: String
    public let status_color: String
    public let status_label: String
    public let headline: String
    public let cold: Bool
    public let last_seen_unix_secs: UInt64?
    public let age_label: String
    public let os_family: String?
    public let app_version: String?
    public let protection_active: Bool
    public let guardian_locked: Bool
    public let urgent_count: Int
    public let warning_count: Int
    public let alerts: [EmberAlertSummary]
    public let error: String?

    public var appDisplayName: String {
        app == "graphein" ? "Graphein" : "Hearth"
    }
}

/// Safe Swift wrapper around pure-Rust libember (`EmberFFI`).
public enum EmberCore {
    private static func takeString(_ ptr: UnsafeMutablePointer<CChar>?) -> String? {
        guard let ptr else { return nil }
        defer { ember_string_free(ptr) }
        return String(cString: ptr)
    }

    public static var defaultRelayURL: String {
        guard let ptr = ember_default_relay_url() else { return "https://ember.tirion.tools" }
        return String(cString: ptr)
    }

    public static func decodePairingCode(_ code: String) throws -> EmberPairingPayload {
        var errPtr: UnsafeMutablePointer<CChar>?
        guard let json = takeString(ember_decode_pairing_code_json(code.trimmingCharacters(in: .whitespacesAndNewlines), &errPtr)) else {
            throw EmberError.core(takeString(errPtr) ?? "Invalid pairing code")
        }
        if let e = takeString(errPtr), !e.isEmpty { throw EmberError.core(e) }
        return try JSONDecoder().decode(EmberPairingPayload.self, from: Data(json.utf8))
    }

    public static func deriveMailboxId(circleKeyB64: String, deviceId: String, legacyHearthV1: Bool) throws -> String {
        var errPtr: UnsafeMutablePointer<CChar>?
        guard let id = takeString(ember_derive_mailbox_id(circleKeyB64, deviceId, legacyHearthV1, &errPtr)) else {
            throw EmberError.core(takeString(errPtr) ?? "Failed to derive mailbox ID")
        }
        return id
    }

    public static func derivePushToken(circleKeyB64: String, deviceId: String) throws -> String {
        var errPtr: UnsafeMutablePointer<CChar>?
        guard let tok = takeString(ember_derive_push_token(circleKeyB64, deviceId, &errPtr)) else {
            throw EmberError.core(takeString(errPtr) ?? "Failed to derive push token")
        }
        return tok
    }

    public static func relayBoxURL(relayURL: String, mailboxId: String) throws -> String {
        var errPtr: UnsafeMutablePointer<CChar>?
        guard let url = takeString(ember_relay_box_url(relayURL, mailboxId, &errPtr)) else {
            throw EmberError.core(takeString(errPtr) ?? "Invalid relay URL")
        }
        return url
    }

    private struct WireWatchedMember: Codable {
        let app: String
        let device_id: String
        let device_name: String
        let circle_key_b64: String
        let transport: EmberTransport
        let offline_after_hours: UInt64
        let last_seen_seq: UInt64
        let legacy_hearth_v1: Bool
    }

    public static func evaluateMember(
        meta: EmberWatchedMemberMeta,
        circleKeyB64: String,
        envelopeJSON: String?,
        fetchError: String?,
        nowUnixSecs: UInt64
    ) throws -> (view: EmberMemberView, updatedSeq: UInt64) {
        let wire = WireWatchedMember(
            app: meta.app,
            device_id: meta.device_id,
            device_name: meta.device_name,
            circle_key_b64: circleKeyB64,
            transport: EmberTransport(kind: "relay", base_url: meta.relay_url),
            offline_after_hours: meta.offline_after_hours,
            last_seen_seq: meta.last_seen_seq,
            legacy_hearth_v1: meta.legacy_hearth_v1
        )
        let memberData = try JSONEncoder().encode(wire)
        guard let memberJSON = String(data: memberData, encoding: .utf8) else {
            throw EmberError.encoding("UTF-8 encoding failed")
        }

        var updatedPtr: UnsafeMutablePointer<CChar>?
        var errPtr: UnsafeMutablePointer<CChar>?
        let rawView: String? = memberJSON.withCString { mPtr in
            let call: (UnsafePointer<CChar>?, UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>? = { ePtr, fPtr in
                ember_evaluate_member_json(mPtr, ePtr, fPtr, nowUnixSecs, &updatedPtr, &errPtr)
            }
            if let env = envelopeJSON {
                return env.withCString { ePtr in
                    if let fe = fetchError {
                        return fe.withCString { fPtr in takeString(call(ePtr, fPtr)) }
                    }
                    return takeString(call(ePtr, nil))
                }
            } else if let fe = fetchError {
                return fe.withCString { fPtr in takeString(call(nil, fPtr)) }
            }
            return takeString(call(nil, nil))
        }

        let updatedJSON = takeString(updatedPtr)
        let errStr = takeString(errPtr)
        guard let viewJSON = rawView else {
            throw EmberError.core(errStr ?? "Evaluation failed")
        }

        let view = try JSONDecoder().decode(EmberMemberView.self, from: Data(viewJSON.utf8))
        var nextSeq = meta.last_seen_seq
        if let ujson = updatedJSON,
           let upd = try? JSONDecoder().decode(WireWatchedMember.self, from: Data(ujson.utf8)) {
            nextSeq = max(nextSeq, upd.last_seen_seq)
        }
        return (view, nextSeq)
    }
}
