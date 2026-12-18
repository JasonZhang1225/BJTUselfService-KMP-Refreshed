package team.bjtuss.bjtuselfservice.windows.bootstrap;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/** Signature-first manifest reading and complete local jar verification. */
public final class HotpatchVerifier {
    private HotpatchVerifier() {
    }

    public static final class VerificationException extends Exception {
        private static final long serialVersionUID = 1L;
        private final String reason;

        public VerificationException(String reason, String message) {
            super(message);
            this.reason = reason;
        }

        public VerificationException(String reason, String message, Throwable cause) {
            super(message, cause);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }

    /**
     * Reads the raw manifest and signature, authenticates the raw bytes first,
     * and only then parses the manifest text.
     */
    public static HotpatchManifestCodec.Manifest readAndVerifySignedManifest(
            Path slotDir, String publicKeyBase64) throws IOException, VerificationException {
        if (!Files.isDirectory(slotDir, LinkOption.NOFOLLOW_LINKS)) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch slot directory is missing");
        }
        byte[] manifestBytes;
        byte[] signature;
        try {
            manifestBytes = HotpatchManifestCodec.readBoundedRegularFile(
                    slotDir.resolve("manifest.txt"), HotpatchManifestCodec.MAX_MANIFEST_BYTES);
            signature = HotpatchManifestCodec.readBoundedRegularFile(
                    slotDir.resolve("manifest.sig"), HotpatchManifestCodec.SIGNATURE_BYTES);
        } catch (IOException error) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch manifest or signature is missing or invalid", error);
        }
        if (signature.length != HotpatchManifestCodec.SIGNATURE_BYTES) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, "Hotpatch signature has an invalid length");
        }
        if (!HotpatchManifestCodec.isUsableHotpatchPublicKey(publicKeyBase64)) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, "Hotpatch trust public key is not configured");
        }
        if (!HotpatchManifestCodec.verifyManifestSignature(manifestBytes, signature, publicKeyBase64)) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, "Hotpatch Ed25519 signature verification failed");
        }
        try {
            return HotpatchManifestCodec.parseManifest(manifestBytes);
        } catch (IllegalArgumentException error) {
            throw new VerificationException("hotpatch_invalid_manifest", "Signed hotpatch manifest is malformed", error);
        }
    }

    /** Verifies every patch/base entry against the bytes that will be loaded from disk. */
    public static void validateEntries(
            Path slotDir, Path baseAppDir, HotpatchManifestCodec.Manifest manifest)
            throws VerificationException {
        Path patchRoot = slotDir.resolve("jars").normalize();
        Path baseRoot = baseAppDir.resolve("libs").normalize();
        for (HotpatchManifestCodec.Entry entry : manifest.entries()) {
            Path root = entry.isPatch() ? patchRoot : baseRoot;
            Path file;
            try {
                file = root.resolve(entry.name()).normalize();
            } catch (RuntimeException error) {
                throw new VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Invalid hotpatch entry path", error);
            }
            if (!root.equals(file.getParent())) {
                throw new VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch entry escapes its root");
            }
            BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException error) {
                throw new VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch entry is missing", error);
            }
            if (!attributes.isRegularFile() || attributes.isSymbolicLink()
                    || attributes.size() != entry.size()) {
                throw new VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch entry has an unexpected size or type");
            }
            String actualHash;
            try {
                actualHash = HotpatchManifestCodec.sha256Hex(file);
            } catch (IOException error) {
                throw new VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch entry could not be read", error);
            }
            if (!entry.sha256().equals(actualHash)) {
                throw new VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch entry SHA-256 mismatch");
            }
        }
    }

    /**
     * Full validation used by the runtime updater before stage/activation and
     * by bootstrap tests. Bootstrap performs its own fallback decisions.
     */
    public static HotpatchManifestCodec.Manifest validateSlot(
            Path slotDir,
            Path baseAppDir,
            HotpatchManifestCodec.Manifest baseManifest,
            String expectedTag,
            Integer expectedBuild,
            String publicKeyBase64) throws IOException, VerificationException {
        HotpatchManifestCodec.Manifest manifest = readAndVerifySignedManifest(slotDir, publicKeyBase64);
        if (expectedTag != null && !expectedTag.equals(manifest.tag())) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch tag does not match its slot");
        }
        Path slotFileName = slotDir.toAbsolutePath().normalize().getFileName();
        String expectedSlotName = HotpatchManifestCodec.slotDirectoryName(manifest.tag(), manifest.build());
        if (slotFileName == null || !expectedSlotName.equals(slotFileName.toString())) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT,
                    "Hotpatch slot directory name does not match the signed tag and build");
        }
        if (!manifest.mainClass().equals(baseManifest.mainClass())) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch main class differs from the base");
        }
        if (!manifest.runtimeFingerprint().equals(baseManifest.runtimeFingerprint())) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_RUNTIME, "Hotpatch runtime fingerprint is incompatible");
        }
        if (manifest.build() <= baseManifest.build()) {
            throw new VerificationException("hotpatch_superseded", "Hotpatch build is not newer than the base");
        }
        if (expectedBuild != null && manifest.build() != expectedBuild) {
            throw new VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch build differs from release metadata");
        }
        validateEntries(slotDir, baseAppDir, manifest);
        return manifest;
    }

    /**
     * True when a slot directory is a complete signed slot for the same base
     * application and runtime whose build is strictly newer than both the base
     * and the highest already-active build. Used to retain downloaded patches
     * waiting for activation while obsolete slots are collected.
     */
    public static boolean isValidFutureSlot(
            Path slotDir,
            Path baseAppDir,
            HotpatchManifestCodec.Manifest baseManifest,
            int activeBuildFloor,
            String publicKeyBase64) {
        if (slotDir == null || baseAppDir == null || baseManifest == null) return false;
        try {
            HotpatchManifestCodec.Manifest manifest = readAndVerifySignedManifest(slotDir, publicKeyBase64);
            if (manifest.build() <= Math.max(baseManifest.build(), activeBuildFloor)) return false;
            if (!manifest.mainClass().equals(baseManifest.mainClass())) return false;
            if (!manifest.runtimeFingerprint().equals(baseManifest.runtimeFingerprint())) return false;
            Path fileName = slotDir.toAbsolutePath().normalize().getFileName();
            String expectedName = HotpatchManifestCodec.slotDirectoryName(manifest.tag(), manifest.build());
            if (fileName == null || !expectedName.equals(fileName.toString())) return false;
            validateEntries(slotDir, baseAppDir, manifest);
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    /** Deletes a directory tree without following symbolic links or junctions. */
    public static void deleteRecursively(Path root) throws IOException {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) throw exc;
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
