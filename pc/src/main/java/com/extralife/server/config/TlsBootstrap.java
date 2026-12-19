package com.extralife.server.config;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;

/**
 * Genera (una sola vez) un certificado TLS autofirmado RSA-3072 válido 20 años.
 * El móvil fija (pinning) la huella SHA-256 que recibe en el QR de emparejamiento,
 * por lo que no hace falta ninguna autoridad de certificación.
 */
public final class TlsBootstrap {

    public static final String ALIAS = "extralife";

    public record Result(Path keystore, String password, String fingerprint) {
    }

    private TlsBootstrap() {
    }

    public static Result ensureKeystore(Path tlsDir) {
        try {
            Files.createDirectories(tlsDir);
            Path ks = tlsDir.resolve("server.p12");
            Path pw = tlsDir.resolve("keystore.pass");
            if (Files.exists(ks) && Files.exists(pw)) {
                String password = Files.readString(pw, StandardCharsets.UTF_8).trim();
                KeyStore store = KeyStore.getInstance("PKCS12");
                try (InputStream in = Files.newInputStream(ks)) {
                    store.load(in, password.toCharArray());
                }
                return new Result(ks, password, fingerprint(store.getCertificate(ALIAS)));
            }
            byte[] rnd = new byte[24];
            new SecureRandom().nextBytes(rnd);
            String password = Base64.getUrlEncoder().withoutPadding().encodeToString(rnd);

            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(3072);
            KeyPair kp = kpg.generateKeyPair();

            String host;
            try {
                host = InetAddress.getLocalHost().getHostName();
            } catch (Exception e) {
                host = "extralife";
            }
            X500Name subject = new X500Name("CN=ExtraLife " + host + ",O=ExtraLife");
            Instant now = Instant.now();
            X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                    subject,
                    new BigInteger(128, new SecureRandom()),
                    Date.from(now.minus(Duration.ofDays(1))),
                    Date.from(now.plus(Duration.ofDays(365L * 20))),
                    subject,
                    kp.getPublic());
            builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
            builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[]{
                    new GeneralName(GeneralName.dNSName, "localhost"),
                    new GeneralName(GeneralName.dNSName, host),
                    new GeneralName(GeneralName.iPAddress, "127.0.0.1")
            }));
            ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(kp.getPrivate());
            X509Certificate cert = new JcaX509CertificateConverter().getCertificate(builder.build(signer));

            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            store.setKeyEntry(ALIAS, kp.getPrivate(), password.toCharArray(), new Certificate[]{cert});
            try (OutputStream out = Files.newOutputStream(ks)) {
                store.store(out, password.toCharArray());
            }
            Files.writeString(pw, password, StandardCharsets.UTF_8);
            return new Result(ks, password, fingerprint(cert));
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo preparar el certificado TLS", e);
        }
    }

    public static String fingerprint(Certificate cert) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        return HexFormat.of().formatHex(digest);
    }
}
