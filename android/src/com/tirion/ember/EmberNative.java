package com.tirion.ember;

/**
 * JNI interface to pure-Rust libember (libember_jni.so).
 */
public final class EmberNative {
    static {
        System.loadLibrary("ember_jni");
    }

    private EmberNative() {}

    public static native String defaultRelayUrl();

    public static native String sanitizeTitle(String raw);

    /** Returns String[]{ pairingPayloadJson, error } */
    public static native String[] decodePairingCode(String code);

    /** Returns String[]{ mailboxIdHex, error } */
    public static native String[] deriveMailboxId(String circleKeyB64, String deviceId, boolean legacyHearthV1);

    /** Returns String[]{ pushTokenB64Url, error } */
    public static native String[] derivePushToken(String circleKeyB64, String deviceId);

    /** Returns String[]{ boxUrl, error } */
    public static native String[] relayBoxUrl(String relayUrl, String mailboxId);

    /** Returns String[]{ memberViewJson, updatedMemberJson, error } */
    public static native String[] evaluateMember(String memberJson, String envelopeJson, String fetchError,
                                                 long nowUnixSecs);
}
