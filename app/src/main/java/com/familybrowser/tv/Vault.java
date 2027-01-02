package com.familybrowser.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Saved user names and passwords. They are encrypted with a key that lives in the
 * TV's secure key store and can't be copied off the device.
 */
final class Vault {
    static final class Login {
        final String host, user, pass;      // host without "www."
        final boolean auto;                 // sign in by itself when the site shows it's signed out

        Login(String host, String user, String pass) {
            this(host, user, pass, false);
        }

        Login(String host, String user, String pass, boolean auto) {
            this.host = host;
            this.user = user;
            this.pass = pass;
            this.auto = auto;
        }
    }

    static final String PREFS = "vault";
    private static final String KEY = "family_browser_logins";
    private final SharedPreferences prefs;
    private final List<Login> logins = new ArrayList<>();
    private boolean readable = true;

    Vault(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String stored = prefs.getString("data", null);
        if (stored == null) return;
        try {
            String[] p = stored.split(":");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
            String json = new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                logins.add(new Login(o.getString("h"), o.getString("u"), o.getString("p"), o.optBoolean("a")));
            }
        } catch (Exception e) {
            readable = false;               // key lost (factory reset of the key store, for example)
        }
    }

    /** Sign-ins for exactly this site, most recently saved first. */
    List<Login> forHost(String host) {
        List<Login> out = new ArrayList<>();
        String plain = Hosts.plain(host);
        for (Login l : logins) if (l.host.equals(plain)) out.add(l);
        return out;
    }

    List<Login> all() {
        return new ArrayList<>(logins);
    }

    /** Saves or updates a sign-in; a changed password keeps the "sign in by itself" choice. */
    boolean save(String host, String user, String pass) {
        String plain = Hosts.plain(host);
        boolean auto = false;
        for (Login l : logins) if (l.host.equals(plain) && l.user.equals(user)) auto = l.auto;
        return save(plain, user, pass, auto);
    }

    boolean save(String host, String user, String pass, boolean auto) {
        String plain = Hosts.plain(host);
        remove(plain, user);
        logins.add(0, new Login(plain, user, pass, auto));
        return write();
    }

    /** The saved sign-in that should sign in by itself on this site, or null. */
    Login automatic(String host) {
        for (Login l : forHost(host)) if (l.auto) return l;
        return null;
    }

    void delete(Login login) {
        remove(login.host, login.user);
        write();
    }

    boolean isNever(String host) {
        return prefs.getBoolean("never:" + Hosts.plain(host), false);
    }

    void setNever(String host) {
        prefs.edit().putBoolean("never:" + Hosts.plain(host), true).apply();
    }

    /** False when older sign-ins exist but can't be decrypted any more. */
    boolean isReadable() {
        return readable;
    }

    private void remove(String plainHost, String user) {
        for (Iterator<Login> i = logins.iterator(); i.hasNext(); ) {
            Login l = i.next();
            if (l.host.equals(plainHost) && l.user.equals(user)) i.remove();
        }
    }

    private boolean write() {
        try {
            JSONArray array = new JSONArray();
            for (Login l : logins) array.put(new JSONObject().put("h", l.host).put("u", l.user).put("p", l.pass).put("a", l.auto));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] secret = c.doFinal(array.toString().getBytes(StandardCharsets.UTF_8));
            prefs.edit().putString("data", Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(secret, Base64.NO_WRAP)).apply();
            return true;
        } catch (GeneralSecurityException | JSONException | java.io.IOException e) {
            return false;
        }
    }

    private static SecretKey key() throws GeneralSecurityException, java.io.IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(KEY, null);
        if (key != null) return key;
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return g.generateKey();
    }
}
