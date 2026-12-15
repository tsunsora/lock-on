package app.lockon.rustlab;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Locale;
import javax.net.ssl.*;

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
            if (status == 401) throw new IOException(path.equals("pair") ? "The pairing code expired or is incorrect." : "Access was revoked. Pair again.");
            if (status != 200) throw new IOException("Desktop declined this request (HTTP " + status + ").");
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
