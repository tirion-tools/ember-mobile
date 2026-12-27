package com.tirion.ember;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM vault for watched family members' Circle Keys.
 * Circle Keys are never written in plaintext to disk or SharedPreferences.
 */
public final class KeyStoreVault {
    private static final String KEY_ALIAS = "com.tirion.ember.vault.v1";
    private static final String PREFS_NAME = "ember_vault_wrapped";
    private static final String KEY_PREFIX = "ck:";
    private static final int GCM_TAG_BITS = 128;

    private final SharedPreferences prefs;

    public KeyStoreVault(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        gen.init(spec);
        return gen.generateKey();
    }

    public void putCircleKey(String deviceId, String circleKeyB64) throws Exception {
        SecretKey key = getOrCreateKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        byte[] ct = cipher.doFinal(circleKeyB64.getBytes(StandardCharsets.UTF_8));
        String packed = Base64.encodeToString(iv, Base64.NO_WRAP) + "."
                + Base64.encodeToString(ct, Base64.NO_WRAP);
        prefs.edit().putString(KEY_PREFIX + deviceId, packed).apply();
    }

    public String getCircleKey(String deviceId) {
        String packed = prefs.getString(KEY_PREFIX + deviceId, null);
        if (packed == null) return null;
        int dot = packed.indexOf('.');
        if (dot <= 0 || dot >= packed.length() - 1) return null;
        try {
            byte[] iv = Base64.decode(packed.substring(0, dot), Base64.NO_WRAP);
            byte[] ct = Base64.decode(packed.substring(dot + 1), Base64.NO_WRAP);
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] pt = cipher.doFinal(ct);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public void removeCircleKey(String deviceId) {
        prefs.edit().remove(KEY_PREFIX + deviceId).apply();
    }
}
