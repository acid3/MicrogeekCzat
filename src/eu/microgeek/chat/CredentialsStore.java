package eu.microgeek.chat;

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
 * Przechowuje login i hasło zaszyfrowane kluczem AES-256 wygenerowanym w Android Keystore.
 * Klucz nigdy nie opuszcza sprzętowego magazynu kluczy, a w SharedPreferences leży tylko
 * zaszyfrowany tekst (IV + dane, Base64).
 */
public class CredentialsStore {

    private static final String KEY_ALIAS = "microgeek_chat_credentials";
    private static final String PREFS_NAME = "chat_credentials";
    private static final String PREF_DATA = "payload";

    private final Context context;

    public CredentialsStore(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean has() {
        return prefs().getString(PREF_DATA, null) != null;
    }

    public void save(String login, String password) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] encrypted = cipher.doFinal((login + "\n" + password)
                    .getBytes(StandardCharsets.UTF_8));
            String payload = Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(encrypted, Base64.NO_WRAP);
            prefs().edit().putString(PREF_DATA, payload).apply();
        } catch (Exception e) {
            prefs().edit().remove(PREF_DATA).apply();
        }
    }

    /** Zwraca {login, hasło} albo null, jeśli nic nie zapisano lub nie da się odszyfrować. */
    public String[] load() {
        String payload = prefs().getString(PREF_DATA, null);
        if (payload == null) {
            return null;
        }
        try {
            String[] parts = payload.split(":");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            String plain = new String(
                    cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
            int split = plain.indexOf('\n');
            if (split < 0) {
                return null;
            }
            return new String[]{plain.substring(0, split), plain.substring(split + 1)};
        } catch (Exception e) {
            return null;
        }
    }

    /** Login bez hasła — do pokazania w okienku edycji. */
    public String savedLogin() {
        String[] data = load();
        return data == null ? "" : data[0];
    }

    public void clear() {
        prefs().edit().remove(PREF_DATA).apply();
    }

    private SecretKey key() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
