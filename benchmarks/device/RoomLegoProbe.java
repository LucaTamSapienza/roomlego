import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Device-side HTTPS smoke check. No sign-in, photos, application state or response bodies. */
public final class RoomLegoProbe {
    public static void main(String[] args) throws Exception {
        KeyStore pins = KeyStore.getInstance(KeyStore.getDefaultType());
        pins.load(null, null);
        try (InputStream input = new FileInputStream(args[0])) {
            pins.setCertificateEntry("edge", CertificateFactory.getInstance("X.509").generateCertificate(input));
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(pins);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, factory.getTrustManagers(), null);
        String[] names = {"edge", "api", "vision"};
        for (int i = 0; i < names.length; i++) {
            HttpsURLConnection c = (HttpsURLConnection) new URL(args[i + 1] + "/health").openConnection();
            if (i == 0) c.setSSLSocketFactory(ssl.getSocketFactory());
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(65000);
            try {
                int status = c.getResponseCode();
                System.out.println(names[i] + " " + status);
                if (status != 200) throw new IllegalStateException(names[i]);
                if (i == 0) {
                    String frames = c.getHeaderField("X-RoomLego-Max-Frames");
                    System.out.println("max_frames " + frames);
                    if (!"16".equals(frames)) throw new IllegalStateException("legacy Edge");
                }
            } finally {
                c.disconnect();
            }
        }
    }
}
