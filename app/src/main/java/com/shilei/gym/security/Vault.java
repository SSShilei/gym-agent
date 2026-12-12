package com.shilei.gym.security;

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

/** Only non-secret configuration and AES-GCM ciphertext live in preferences. */
public final class Vault {
    private static final String ALIAS = "gym.deepseek";
    private static final String STORE = "AndroidKeyStore";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private final SharedPreferences prefs;

    public Vault(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("private_cloud", Context.MODE_PRIVATE);
    }
    public boolean enabled() { return prefs.getBoolean("enabled", false) && hasKey(); }
    public boolean hasKey() { return prefs.contains("cipher"); }
    public String model() { return prefs.getString("model", "deepseek-flash"); }
    public String vision() { return prefs.getString("vision", "deepseek-flash"); }
    public long version() { return prefs.getLong("version", 0); }

    private static KeyStore store() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        return store;
    }

    public void configure(String key, String model, String vision, boolean enable) throws Exception {
        if (!model.matches("[a-zA-Z0-9_.-]{1,64}") || !vision.matches("[a-zA-Z0-9_.-]{0,64}"))
            throw new IllegalArgumentException("请检查模型名称");
        if (enable && key.isEmpty() && !hasKey()) throw new IllegalArgumentException("请先填写密钥");
        SharedPreferences.Editor editor = prefs.edit();
        if (!key.isEmpty()) {
            if (!key.matches("[!-~]{8,512}")) throw new IllegalArgumentException("请检查密钥格式");
            KeyStore ks = store();
            SecretKey secret = (SecretKey) ks.getKey(ALIAS, null);
            if (secret == null) {
                KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
                gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
                secret = gen.generateKey();
            }
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, secret);
            editor.putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP));
            editor.putString("cipher", Base64.encodeToString(
                    cipher.doFinal(key.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP));
        }
        if (!editor.putBoolean("enabled", enable).putString("model", model).putString("vision", vision)
                .putLong("version", version() + 1).commit()) throw new java.io.IOException();
    }
    public String unlock() throws Exception {
        if (!enabled()) throw new IllegalStateException("云端功能已关闭");
        Cipher cipher = Cipher.getInstance(TRANSFORM);
        cipher.init(Cipher.DECRYPT_MODE, store().getKey(ALIAS, null),
                new GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(prefs.getString("cipher", ""), Base64.NO_WRAP)),
                StandardCharsets.UTF_8);
    }
    public void forget() throws Exception {
        if (!prefs.edit().clear().putLong("version", version() + 1).commit()) throw new java.io.IOException();
        store().deleteEntry(ALIAS);
    }
}
