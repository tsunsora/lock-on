package app.lockon.rustlab;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Credentials never enter the Rust library, archive or backup files. */
final class SyncKeys {
    private static final String ALIAS = "lockon.lab.pairings.v1";
    private final SharedPreferences prefs;
    SyncKeys(Context context) { prefs = context.getSharedPreferences("desktop-pairs", Context.MODE_PRIVATE); }

    private static synchronized SecretKey key(boolean create) throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (keys.containsAlias(ALIAS)) return (SecretKey)keys.getKey(ALIAS,null);
        if (!create) throw new IOException("Re-pair this computer to restore access.");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    List<JSONObject> list() {
        ArrayList<JSONObject> result = new ArrayList<>();
        for (Object raw : prefs.getAll().values()) {
            try { result.add(new JSONObject((String)raw)); } catch(Exception ignored) { }
        }
        return result;
    }

    private static byte[] context(JSONObject peer) throws Exception {
        return (peer.getString("device") + "/" + peer.getString("id") + "/" + peer.getString("pin")).getBytes(StandardCharsets.UTF_8);
    }

    void pair(JSONObject peer,String token) throws Exception {
        if (token.length() < 16 || !token.matches("[A-Za-z0-9._+/=-]+")) throw new IOException("Invalid pairing response.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        cipher.updateAAD(context(peer));
        peer.put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP));
        peer.put("encrypted",Base64.encodeToString(cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
        if (!prefs.edit().putString(peer.getString("id"),peer.toString()).commit()) throw new IOException("Could not save pairing.");
    }

    // Only called after discovery has verified the stored ID and certificate.
    // The address can change without changing the credential's authenticated context.
    void rememberAddress(JSONObject peer,SyncTransport client) throws org.json.JSONException {
        if (client.host.equals(peer.optString("host")) && client.port==peer.optInt("port")) return;
        peer.put("host",client.host).put("port",client.port);
        prefs.edit().putString(peer.getString("id"),peer.toString()).apply();
    }

    String token(JSONObject peer) throws Exception {
        String id = peer.getString("id");
        JSONObject current = new JSONObject(prefs.getString(id,"{}"));
        if (!peer.getString("encrypted").equals(current.optString("encrypted"))) throw new IOException("Pairing is no longer active.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(peer.getString("iv"),Base64.NO_WRAP)));
        cipher.updateAAD(context(peer));
        return new String(cipher.doFinal(Base64.decode(peer.getString("encrypted"),Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }

    void forget(JSONObject peer) { prefs.edit().remove(peer.optString("id")).apply(); }
}
