import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;
import java.util.HexFormat;
import java.util.jar.JarFile;

public final class SignManifest {
    public static void main(String[] args) throws Exception {
        var store = KeyStore.getInstance(Path.of(System.getenv("BJTU_ANDROID_KEYSTORE")).toFile(),
                System.getenv("BJTU_ANDROID_STORE_PASSWORD").toCharArray());
        var alias = System.getenv("BJTU_ANDROID_KEY_ALIAS");
        var cert = store.getCertificate(alias);
        var digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        if (!HexFormat.of().formatHex(digest).equals(args[0])) throw new SecurityException("Base signer mismatch");
        boolean revoke = args[1].endsWith(".revoke");
        if (revoke) {
            if (!args[2].endsWith("|0|revoke")) throw new SecurityException("Invalid withdrawal");
        } else verifyJar(args[1], cert);
        var signer = Signature.getInstance("SHA256withRSA");
        signer.initSign((PrivateKey) store.getKey(alias, System.getenv("BJTU_ANDROID_KEY_PASSWORD").toCharArray()));
        signer.update(args[2].getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var signature = signer.sign();
        signer.initVerify(cert);
        signer.update(args[2].getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        if (!signer.verify(signature)) throw new SecurityException("Invalid manifest");
        Files.writeString(Path.of(args[1] + (revoke ? "" : ".manifest")), args[2] + "\n" + Base64.getEncoder().encodeToString(signature));
    }

    private static void verifyJar(String path, java.security.cert.Certificate cert) throws Exception {
        try (var jar = new JarFile(path, true)) {
            for (var entry : jar.stream().toList()) {
                if (entry.isDirectory() || entry.getName().startsWith("META-INF/")) continue;
                try (var in = jar.getInputStream(entry)) {
                    in.transferTo(java.io.OutputStream.nullOutputStream());
                }
                var signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1 ||
                        !cert.equals(signers[0].getSignerCertPath().getCertificates().get(0))) {
                    throw new SecurityException("Invalid patch signer");
                }
            }
        }
    }
}
