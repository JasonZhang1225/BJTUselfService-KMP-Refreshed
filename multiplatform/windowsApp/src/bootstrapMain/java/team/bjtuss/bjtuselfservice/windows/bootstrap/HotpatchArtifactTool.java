package team.bjtuss.bjtuselfservice.windows.bootstrap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Build-time helper; never invoked by the bootstrap launch path itself. */
public final class HotpatchArtifactTool {
    private static final String PRIVATE_KEY_ENV = "BJTU_WINDOWS_HOTPATCH_ED25519_PRIVATE_KEY";

    private HotpatchArtifactTool() {
    }

    public static void main(String[] args) {
        try {
            int code = run(args);
            if (code != 0) System.exit(code);
        } catch (Throwable error) {
            String message = error.getMessage();
            System.err.println("HotpatchArtifactTool: " + (message == null || message.isBlank() ? error.getClass().getSimpleName() : message));
            System.exit(1);
        }
    }

    public static int run(String[] args) throws Exception {
        if (args == null || args.length == 0) {
            throw new IllegalArgumentException("Missing command");
        }
        if (args.length == 2 && "--args-file".equals(args[0])) {
            List<String> lines = Files.readAllLines(Paths.get(args[1]), StandardCharsets.UTF_8);
            args = lines.toArray(new String[0]);
            if (args.length == 0) {
                throw new IllegalArgumentException("Missing command in args file");
            }
        }
        switch (args[0]) {
            case "write-base-manifest" -> {
                requireArgs(args, 8);
                Path appDir = Paths.get(args[1]).toAbsolutePath().normalize();
                Path cfgFile = Paths.get(args[2]).toAbsolutePath().normalize();
                Path output = Paths.get(args[3]).toAbsolutePath().normalize();
                String tag = args[4];
                String version = args[5];
                int build = Integer.parseInt(args[6]);
                String mainClass = args[7];
                String fingerprint = HotpatchManifestCodec.computeRuntimeFingerprint(appDir, cfgFile);
                List<HotpatchManifestCodec.Entry> entries = HotpatchManifestCodec.scanBaseJars(appDir.resolve("libs"));
                HotpatchManifestCodec.Manifest manifest = new HotpatchManifestCodec.Manifest(
                        HotpatchManifestCodec.MANIFEST_FORMAT, tag, version, build, fingerprint, mainClass, entries);
                byte[] bytes = HotpatchManifestCodec.serializeManifest(manifest);
                writeAtomically(output, bytes);
                System.out.println(fingerprint);
                return 0;
            }
            case "fingerprint" -> {
                requireArgs(args, 3);
                System.out.println(HotpatchManifestCodec.computeRuntimeFingerprint(
                        Paths.get(args[1]).toAbsolutePath().normalize(),
                        Paths.get(args[2]).toAbsolutePath().normalize()));
                return 0;
            }
            case "sign" -> {
                requireArgs(args, 3);
                if (!HotpatchManifestCodec.isUsableHotpatchPublicKey(HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64)) {
                    throw new IllegalArgumentException(
                            "Compiled Windows hotpatch public key is not a usable production key; refusing to sign");
                }
                String privateKey = System.getenv(PRIVATE_KEY_ENV);
                if (privateKey == null || privateKey.isBlank()) {
                    throw new IllegalArgumentException("Signing key environment variable is not configured: " + PRIVATE_KEY_ENV);
                }
                Path manifestPath = Paths.get(args[1]).toAbsolutePath().normalize();
                Path signaturePath = Paths.get(args[2]).toAbsolutePath().normalize();
                byte[] manifestBytes = HotpatchManifestCodec.readBoundedRegularFile(
                        manifestPath, HotpatchManifestCodec.MAX_MANIFEST_BYTES);
                byte[] signature = HotpatchManifestCodec.signManifest(manifestBytes, privateKey);
                if (!HotpatchManifestCodec.verifyManifestSignature(
                        manifestBytes, signature, HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64)) {
                    throw new IllegalArgumentException("Signing key does not match the public key compiled into HotpatchManifestCodec");
                }
                writeAtomically(signaturePath, signature);
                System.out.println("signed " + manifestBytes.length + " manifest bytes; signature verified with compiled public key");
                return 0;
            }
            case "verify" -> {
                requireArgs(args, 4);
                byte[] manifestBytes = HotpatchManifestCodec.readBoundedRegularFile(
                        Paths.get(args[1]), HotpatchManifestCodec.MAX_MANIFEST_BYTES);
                byte[] signature = HotpatchManifestCodec.readBoundedRegularFile(
                        Paths.get(args[2]), HotpatchManifestCodec.SIGNATURE_BYTES);
                if (!HotpatchManifestCodec.verifyManifestSignature(manifestBytes, signature, args[3])) {
                    System.err.println("signature verification failed");
                    return 1;
                }
                HotpatchManifestCodec.Manifest manifest = HotpatchManifestCodec.parseManifest(manifestBytes);
                System.out.println("ok tag=" + manifest.tag() + " build=" + manifest.build()
                        + " runtime=" + manifest.runtimeFingerprint() + " entries=" + manifest.entries().size());
                return 0;
            }
            case "print-default-public-key" -> {
                requireArgs(args, 1);
                System.out.println(HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64);
                return 0;
            }
            default -> throw new IllegalArgumentException("Unknown command");
        }
    }

    private static void requireArgs(String[] args, int expected) {
        if (args.length != expected) {
            throw new IllegalArgumentException("Unexpected argument count for " + args[0]);
        }
    }

    private static void writeAtomically(Path target, byte[] bytes) throws IOException {
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, ".hotpatch-tool-", ".tmp");
        try {
            Files.write(temp, bytes);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
