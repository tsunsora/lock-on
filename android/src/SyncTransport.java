package app.lockon.rustlab;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.*;
import org.json.*;

/** The desktop uses a private self-signed certificate. Only a public /hello
 * may learn a new pin. No request can send a secret until the pin is known. */
final class SyncTransport {
    private static final int LIMIT = 24 * 1024 * 1024;
    final String host;
    final int port;
    private volatile String fingerprint;
    private volatile HttpsURLConnection active;

    // Interrupting a scheduled task alone does not unblock Android's HTTP reads.
    // Disconnect the captured request off the UI thread, never a later request.
    void disconnectPending(java.util.concurrent.Executor executor) {
        HttpsURLConnection pending=active;
        if (pending!=null) executor.execute(pending::disconnect);
    }

    SyncTransport(String host, int port, String pin) throws IOException {
        if (host.isEmpty() || host.length() > 253 || !host.matches("[a-zA-Z0-9._:%-]+")
                || port < 1 || port > 65535 || !pin.matches("([0-9a-f]{64})?"))
            throw new IOException("Check the computer address, port and fingerprint.");
        this.host = host;
        this.port = port;
        this.fingerprint = pin;
    }

    String pin() { return fingerprint; }

    // Windows can forget a phone without changing its own ID or certificate.
    // In that case another invitation is how the user repairs the pairing.
    static boolean canWatch(String device,String hostId,String pin,List<JSONObject> saved) {
        if (hostId.equals(device) || !pin.matches("[0-9a-f]{64}")) return false;
        for (JSONObject peer:saved) {
            if (hostId.equals(peer.optString("id")) && device.equals(peer.optString("device")))
                return pin.equals(peer.optString("pin"));
        }
        return true;
    }

    static JSONObject reply(String path,String text) throws IOException,JSONException {
        if (text!=null) return new JSONObject(text);
        // HTTP 204 means the poll timed out or the desktop accepted the answer.
        if (path.equals("shares/answer") || path.equals("mirror/requests/answer") || path.equals("invites/decline")
                || path.startsWith("shares?") || path.startsWith("mirror/requests?")
                || path.startsWith("invites?")) return null;
        throw new IOException("Desktop did not return a response.");
    }

    enum Outcome { SAVED, DECLINED, INCOMPLETE }
    static void verifyOffer(JSONObject offer,JSONObject current,boolean shares) throws IOException {
        String id=shares?"shareId":"requestId",sender=shares?"senderId":"hostDeviceId";
        if (current==null || offer.optString(id).isEmpty()
                || !offer.optString(id).equals(current.optString(id))
                || !offer.optString(sender).equals(current.optString(sender))
                || (!shares && !offer.optString("mode").equals(current.optString("mode"))))
            throw new IOException("The request expired or was canceled. Check the computer for a new request.");
    }
    static JSONObject answer(String device,JSONObject offer,boolean shares,Outcome outcome)
            throws JSONException {
        boolean done=outcome==Outcome.SAVED;
        JSONObject result=new JSONObject().put("deviceId",device);
        if (!shares) return result.put("requestId",offer.getString("requestId")).put("done",done);
        JSONObject response=new JSONObject().put("accepted",done).put("saved",done?offer.getJSONArray("decks").length():0);
        if (outcome==Outcome.INCOMPLETE) response.put("incomplete",true);
        return result.put("shareId",offer.getString("shareId")).put("response",response);
    }

    static String declined(int status,InputStream stream) {
        String fallback="Desktop declined this request (HTTP " + status + ").";
        if (stream==null) return fallback;
        try (InputStream in=stream) {
            if (status!=422) return fallback;
            // These errors include actionable conflict, expiry and validation messages.
            byte[] bytes=new byte[1024];
            int used=0;
            while (used<bytes.length) {
                int n=in.read(bytes,used,bytes.length-used);
                if (n<0) break;
                used+=n;
            }
            String reason=new JSONObject(new String(bytes,0,used,StandardCharsets.UTF_8)).optString("message","").trim();
            if (reason.isEmpty() || reason.length()>256 || reason.matches("(?s).*\\p{Cntrl}.*")) return fallback;
            return "Computer reported “"+reason+"”";
        } catch (IOException | JSONException ignored) { return fallback; }
    }

    static String digest(byte[] bytes) throws GeneralSecurityException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder text = new StringBuilder(64);
        for (byte b : hash) text.append(String.format(Locale.ROOT, "%02x", b & 255));
        return text.toString();
    }

    String number(String nonce) throws GeneralSecurityException {
        String h = digest((fingerprint + ":" + nonce).getBytes(StandardCharsets.UTF_8));
        long v = Long.parseLong(h.substring(0,12), 16) % 1000000L;
        return String.format(Locale.ROOT,"%03d %03d",v/1000,v%1000);
    }

    String request(String path, String token, String json) throws Exception {
        final boolean bootstrap = fingerprint.isEmpty();
        if (bootstrap && (!path.equals("hello") || !token.isEmpty() || json != null))
            throw new IOException("Connect and verify the desktop first.");
        InetAddress address = InetAddress.getByName(host);
        if (!address.isLoopbackAddress() && !address.isSiteLocalAddress() &&
                !address.isLinkLocalAddress() && !(address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc))
            throw new IOException("Use a local Wi-Fi address for this computer.");
        byte[] body = json == null ? null : json.getBytes(StandardCharsets.UTF_8);
        if (body != null && body.length > LIMIT) throw new IOException("Transfer exceeds 24 MiB.");
        URL url = new URL("https", address.getHostAddress(), port, "/v1/" + path);
        HttpsURLConnection connection = (HttpsURLConnection)url.openConnection(Proxy.NO_PROXY);
        try {
            active=connection;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            X509TrustManager trust = new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                    throw new CertificateException("Client certificates are not supported.");
                }
                public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                    if (chain == null || chain.length == 0) throw new CertificateException("Missing desktop certificate.");
                    try {
                        String observed = digest(chain[0].getEncoded());
                        if (bootstrap && fingerprint.isEmpty()) fingerprint = observed;
                        if (!observed.equals(fingerprint)) throw new CertificateException("Desktop certificate changed.");
                    } catch (GeneralSecurityException ex) { throw new CertificateException(ex); }
                }
            };
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{trust}, null);
            connection.setSSLSocketFactory(context.getSocketFactory());
            // The certificate is bound to the pairing, not an IP that may change.
            connection.setHostnameVerifier((name,session) -> {
                try { return digest(session.getPeerCertificates()[0].getEncoded()).equals(fingerprint); }
                catch (Exception ex) { return false; }
            });
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(path.startsWith("invites?") ? 30000 : path.equals("hello") ? 8000 : 75000);
            connection.setRequestProperty("Connection","close");
            connection.setRequestProperty("Accept","application/json");
            if (!token.isEmpty()) connection.setRequestProperty("Authorization","Bearer " + token);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type","application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream stream = connection.getOutputStream()) { stream.write(body); }
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int status = connection.getResponseCode();
            if (status == 204) return null;
            if (status == 401) throw new IOException(path.equals("pair") ? "The pairing code expired or is incorrect." : "Access was revoked. Pair again using Scan QR code or Pair manually.");
            if (status == 413 && path.equals("share")) throw new IOException("Send fewer decks at once. Copies must fit within 4 MiB.");
            if (status != 200) throw new IOException(declined(status,connection.getErrorStream()));
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (out.size() + count > LIMIT) throw new IOException("Desktop response exceeds 24 MiB.");
                    out.write(buffer,0,count);
                }
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString();
            }
        } finally { active=null; connection.disconnect(); }
    }
}
