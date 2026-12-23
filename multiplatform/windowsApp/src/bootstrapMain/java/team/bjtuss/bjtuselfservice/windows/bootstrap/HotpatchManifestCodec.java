package team.bjtuss.bjtuselfservice.windows.bootstrap;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure java.base codec and cryptographic helpers shared by the bootstrap,
 * Windows runtime updater, artifact tool and tests.
 *
 * <p>All integers are decimal, hashes are lowercase SHA-256 hex and text is
 * UTF-8 without a BOM. Signed manifests must be authenticated before
 * {@link #parseManifest(byte[])} is called.</p>
 */
public final class HotpatchManifestCodec {
    public static final String MANIFEST_FORMAT = "bjtu-win-hotpatch-v1";
    public static final String ACTIVE_FORMAT = "bjtu-win-hotpatch-active-v1";
    public static final int BOOTSTRAP_API_VERSION = 1;
    public static final int MAX_MANIFEST_BYTES = 256 * 1024;
    public static final int MAX_ACTIVE_BYTES = 16 * 1024;
    public static final int SIGNATURE_BYTES = 64;
    public static final int MAX_ENTRIES = 512;

    /**
     * Production Ed25519 public key (X.509 SPKI, Base64) trusted by both the
     * bootstrap and the in-app hotpatch updater. The matching private key is
     * only configured as the BJTU_WINDOWS_HOTPATCH_ED25519_PRIVATE_KEY Actions
     * secret inside the guarded production-release signing step.
     */
    public static final String DEFAULT_PUBLIC_KEY_BASE64 =
            "MCowBQYDK2VwAyEAJisUM9DH56WK+fWHsCR14LeB7uB0O4CghCHQNUPJHrE=";

    /**
     * Obsolete public RFC 8032 test vector that older development builds
     * compiled in. It is never trusted: verification with it always fails and
     * a build whose configured default equals it disables hotpatches.
     */
    public static final String LEGACY_TEST_PUBLIC_KEY_BASE64 =
            "MCowBQYDK2VwAyEA11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=";

    /** Complete DER prefix of an RFC 8410 Ed25519 SubjectPublicKeyInfo. */
    private static final byte[] ED25519_SPKI_PREFIX = {
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
    };

    public static final String FAILURE_REASON_SIGNATURE = "hotpatch_signature_invalid";
    public static final String FAILURE_REASON_RUNTIME = "hotpatch_runtime_mismatch";
    public static final String FAILURE_REASON_BOOT = "hotpatch_boot_crash";

    private static final Pattern TAG_PATTERN = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Pattern VERSION_PATTERN = Pattern.compile("[A-Za-z0-9._+-]+");
    private static final Pattern JAR_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*\\.jar");
    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern SLOT_BUILD_SUFFIX = Pattern.compile("^(.*)-b([0-9]+)$");
    private static final Pattern MAIN_CLASS_PATTERN = Pattern.compile(
            "(?:[A-Za-z_$][A-Za-z0-9_$]*\\.)*[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Set<String> HEADER_KEYS = Set.of(
            "format", "tag", "version", "build", "runtimeFingerprint", "mainClass");

    private HotpatchManifestCodec() {
    }

    public record Entry(String kind, String name, long size, String sha256) {
        public static final String KIND_PATCH = "patch";
        public static final String KIND_BASE = "base";

        public Entry {
            if (!KIND_PATCH.equals(kind) && !KIND_BASE.equals(kind)) {
                throw new IllegalArgumentException("Unsupported manifest entry kind");
            }
            validateJarName(name);
            if (size <= 0) {
                throw new IllegalArgumentException("Jar size must be positive");
            }
            if (sha256 == null || !SHA256_PATTERN.matcher(sha256).matches()) {
                throw new IllegalArgumentException("Invalid jar SHA-256");
            }
        }

        public boolean isPatch() {
            return KIND_PATCH.equals(kind);
        }

        public String serializeValue() {
            return kind + "|" + name + "|" + size + "|" + sha256;
        }
    }

    public record Manifest(
            String format,
            String tag,
            String version,
            int build,
            String runtimeFingerprint,
            String mainClass,
            List<Entry> entries) {

        public Manifest {
            if (!MANIFEST_FORMAT.equals(format)) {
                throw new IllegalArgumentException("Unsupported manifest format");
            }
            validateSlotName(tag);
            validateVersion(version);
            if (build < 0) {
                throw new IllegalArgumentException("Build must not be negative");
            }
            validateSha256(runtimeFingerprint, "runtimeFingerprint");
            validateMainClass(mainClass);
            if (entries == null || entries.isEmpty() || entries.size() > MAX_ENTRIES) {
                throw new IllegalArgumentException("Invalid manifest entry count");
            }
            List<Entry> copy = new ArrayList<>(entries.size());
            Set<String> names = new HashSet<>();
            for (Entry entry : entries) {
                Entry safe = Objects.requireNonNull(entry, "entry");
                if (!names.add(safe.name())) {
                    throw new IllegalArgumentException("Duplicate manifest jar name");
                }
                copy.add(safe);
            }
            entries = Collections.unmodifiableList(copy);
        }

        public List<Entry> patchEntries() {
            return entries.stream().filter(Entry::isPatch).toList();
        }

        public List<Entry> baseEntries() {
            return entries.stream().filter(e -> !e.isPatch()).toList();
        }
    }

    public record ActiveState(String activeSlot, String previousSlot, int bootAttempts) {
        public ActiveState {
            if (activeSlot == null) activeSlot = "";
            if (previousSlot == null) previousSlot = "";
            if (!activeSlot.isEmpty()) validateSlotName(activeSlot);
            if (!previousSlot.isEmpty()) validateSlotName(previousSlot);
            if (activeSlot.isEmpty() && !previousSlot.isEmpty()) {
                throw new IllegalArgumentException("Previous slot requires an active slot");
            }
            if (!activeSlot.isEmpty() && activeSlot.equals(previousSlot)) {
                throw new IllegalArgumentException("Active and previous slots must differ");
            }
            if (bootAttempts < 0) {
                throw new IllegalArgumentException("bootAttempts must not be negative");
            }
        }

        public static ActiveState empty() {
            return new ActiveState("", "", 0);
        }
    }

    public static byte[] serializeManifest(Manifest manifest) {
        Objects.requireNonNull(manifest, "manifest");
        validateSlotName(manifest.tag());
        validateVersion(manifest.version());
        if (manifest.build() < 0) throw new IllegalArgumentException("Invalid build");
        validateSha256(manifest.runtimeFingerprint(), "runtimeFingerprint");
        validateMainClass(manifest.mainClass());
        if (manifest.entries().isEmpty() || manifest.entries().size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid manifest entry count");
        }
        Set<String> names = new HashSet<>();
        StringBuilder builder = new StringBuilder(256 + manifest.entries().size() * 96);
        builder.append("format=").append(MANIFEST_FORMAT).append('\n');
        builder.append("tag=").append(manifest.tag()).append('\n');
        builder.append("version=").append(manifest.version()).append('\n');
        builder.append("build=").append(manifest.build()).append('\n');
        builder.append("runtimeFingerprint=").append(manifest.runtimeFingerprint()).append('\n');
        builder.append("mainClass=").append(manifest.mainClass()).append('\n');
        int index = 0;
        for (Entry entry : manifest.entries()) {
            Objects.requireNonNull(entry, "entry");
            if (!names.add(entry.name())) throw new IllegalArgumentException("Duplicate manifest jar name");
            builder.append("entry.").append(index++).append('=').append(entry.serializeValue()).append('\n');
        }
        byte[] bytes = builder.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_MANIFEST_BYTES) throw new IllegalArgumentException("Manifest is too large");
        return bytes;
    }

    /**
     * Strictly parses an already-authenticated manifest. Callers must verify
     * the Ed25519 signature over the original bytes before invoking this.
     */
    public static Manifest parseManifest(byte[] bytes) {
        String text = decodeUtf8Strict(bytes, MAX_MANIFEST_BYTES);
        if (text.indexOf('\r') >= 0 || text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("Manifest contains unsupported control characters");
        }
        Map<String, String> headers = new HashMap<>();
        Map<Integer, Entry> entries = new HashMap<>();
        for (String line : text.split("\n", -1)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int equals = line.indexOf('=');
            if (equals <= 0) throw new IllegalArgumentException("Malformed manifest line");
            String key = line.substring(0, equals);
            String value = line.substring(equals + 1);
            if (key.startsWith("entry.")) {
                String indexText = key.substring("entry.".length());
                if (indexText.isEmpty() || !indexText.chars().allMatch(c -> c >= '0' && c <= '9')
                        || (indexText.length() > 1 && indexText.charAt(0) == '0')) {
                    throw new IllegalArgumentException("Invalid manifest entry index");
                }
                int index;
                try {
                    index = Integer.parseInt(indexText);
                } catch (NumberFormatException error) {
                    throw new IllegalArgumentException("Invalid manifest entry index");
                }
                if (index >= MAX_ENTRIES || entries.containsKey(index)) {
                    throw new IllegalArgumentException("Duplicate or excessive manifest entry");
                }
                entries.put(index, parseEntry(value));
            } else {
                if (!HEADER_KEYS.contains(key) || headers.put(key, value) != null) {
                    throw new IllegalArgumentException("Duplicate or unknown manifest key");
                }
            }
        }
        if (!headers.keySet().equals(HEADER_KEYS) || entries.isEmpty() || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Manifest is incomplete");
        }
        int build;
        try {
            build = Integer.parseInt(headers.get("build"));
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid manifest build");
        }
        List<Entry> ordered = new ArrayList<>(entries.size());
        for (int index = 0; index < entries.size(); index++) {
            Entry entry = entries.get(index);
            if (entry == null) throw new IllegalArgumentException("Manifest entries are not contiguous");
            ordered.add(entry);
        }
        return new Manifest(
                headers.get("format"),
                headers.get("tag"),
                headers.get("version"),
                build,
                headers.get("runtimeFingerprint"),
                headers.get("mainClass"),
                ordered);
    }

    private static Entry parseEntry(String value) {
        String[] parts = value.split("\\|", -1);
        if (parts.length != 4) throw new IllegalArgumentException("Malformed manifest entry");
        long size;
        try {
            size = Long.parseLong(parts[2]);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Malformed manifest entry size");
        }
        return new Entry(parts[0], parts[1], size, parts[3]);
    }

    private static String decodeUtf8Strict(byte[] bytes, int maxBytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > maxBytes) {
            throw new IllegalArgumentException("Manifest size is invalid");
        }
        if (bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF) {
            throw new IllegalArgumentException("UTF-8 BOM is not allowed");
        }
        try {
            CharBuffer decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes));
            return decoded.toString();
        } catch (CharacterCodingException error) {
            throw new IllegalArgumentException("Manifest is not valid UTF-8");
        }
    }

    public static void validateSlotName(String value) {
        if (value == null || value.isEmpty() || value.length() > 128
                || !TAG_PATTERN.matcher(value).matches() || ".".equals(value) || "..".equals(value)) {
            throw new IllegalArgumentException("Invalid hotpatch slot or tag name");
        }
    }

    /**
     * Physical slot directory name: {@code <signed tag>-b<build>}. Every build
     * of the same release tag gets its own directory so a newer hotpatch never
     * overwrites the currently active or previous rollback slot.
     */
    public static String slotDirectoryName(String tag, int build) {
        validateSlotName(tag);
        if (build < 0) throw new IllegalArgumentException("Slot build must not be negative");
        String name = tag + "-b" + build;
        validateSlotName(name);
        return name;
    }

    /** Recovers the signed release tag from a physical slot directory name for failure markers. */
    public static String tagFromSlotName(String slotName) {
        validateSlotName(slotName);
        Matcher matcher = SLOT_BUILD_SUFFIX.matcher(slotName);
        if (!matcher.matches()) return slotName;
        String tag = matcher.group(1);
        return tag.isEmpty() ? slotName : tag;
    }

    public static void validateVersion(String value) {
        if (value == null || value.isEmpty() || value.length() > 64 || !VERSION_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid manifest version");
        }
    }

    public static void validateJarName(String name) {
        if (name == null || name.length() > 255 || !JAR_PATTERN.matcher(name).matches()
                || ".".equals(name) || "..".equals(name)) {
            throw new IllegalArgumentException("Invalid jar filename");
        }
    }

    public static void validateMainClass(String value) {
        if (value == null || value.isEmpty() || value.length() > 256 || !MAIN_CLASS_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid main class");
        }
    }

    public static void validateSha256(String value, String label) {
        if (value == null || !SHA256_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + label);
        }
    }

    public static byte[] serializeActiveState(ActiveState state) {
        Objects.requireNonNull(state, "state");
        String text = "format=" + ACTIVE_FORMAT + "\n"
                + "activeSlot=" + state.activeSlot() + "\n"
                + "previousSlot=" + state.previousSlot() + "\n"
                + "bootAttempts=" + state.bootAttempts() + "\n";
        return text.getBytes(StandardCharsets.UTF_8);
    }

    public static ActiveState parseActiveState(byte[] bytes) {
        String text = decodeUtf8Strict(bytes, MAX_ACTIVE_BYTES);
        if (text.indexOf('\r') >= 0 || text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("Unsupported active state characters");
        }
        Map<String, String> values = new HashMap<>();
        for (String line : text.split("\n", -1)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int equals = line.indexOf('=');
            if (equals <= 0) throw new IllegalArgumentException("Malformed active state line");
            String key = line.substring(0, equals);
            if (!Set.of("format", "activeSlot", "previousSlot", "bootAttempts").contains(key)
                    || values.put(key, line.substring(equals + 1)) != null) {
                throw new IllegalArgumentException("Unknown or duplicated active state key");
            }
        }
        if (!ACTIVE_FORMAT.equals(values.get("format"))
                || !values.containsKey("activeSlot") || !values.containsKey("previousSlot")
                || !values.containsKey("bootAttempts")) {
            throw new IllegalArgumentException("Incomplete active state");
        }
        int attempts;
        try {
            attempts = Integer.parseInt(values.get("bootAttempts"));
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid boot attempt count");
        }
        return new ActiveState(values.get("activeSlot"), values.get("previousSlot"), attempts);
    }

    public static ActiveState readActiveState(Path file) throws IOException {
        byte[] bytes = readBoundedRegularFile(file, MAX_ACTIVE_BYTES);
        try {
            return parseActiveState(bytes);
        } catch (IllegalArgumentException error) {
            throw new IOException("Invalid active state: " + error.getMessage(), error);
        }
    }

    public static void writeActiveStateAtomically(Path file, ActiveState state) throws IOException {
        Objects.requireNonNull(file, "file");
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        byte[] bytes = serializeActiveState(state);
        Path temp = Files.createTempFile(parent, ".active-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                channel.write(ByteBuffer.wrap(bytes));
                channel.force(true);
            }
            atomicReplace(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Writes the same marker shape read by WindowsSetupUpdater/WindowsHotpatchUpdater. */
    public static void writeInstallFailure(Path updatesRoot, String tag, String reason) throws IOException {
        Objects.requireNonNull(updatesRoot, "updatesRoot");
        Files.createDirectories(updatesRoot);
        String safeTag = sanitizeMarkerValue(tag);
        String safeReason = sanitizeMarkerValue(reason);
        if (safeReason.isEmpty()) safeReason = "unknown";
        byte[] bytes = ("tag=" + safeTag + "\nreason=" + safeReason + "\n")
                .getBytes(StandardCharsets.UTF_8);
        Path marker = updatesRoot.resolve("install-failed");
        Path temp = Files.createTempFile(updatesRoot, ".install-failed-", ".tmp");
        try {
            Files.write(temp, bytes, StandardOpenOption.TRUNCATE_EXISTING);
            atomicReplace(temp, marker);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String sanitizeMarkerValue(String value) {
        if (value == null) return "";
        return value.replace("\r", " ").replace("\n", " ").trim();
    }

    private static void atomicReplace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException error) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static byte[] readBoundedRegularFile(Path file, int maxBytes) throws IOException {
        Objects.requireNonNull(file, "file");
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IOException("Not a regular file: " + file.getFileName());
        }
        if (attributes.size() < 0 || attributes.size() > maxBytes) {
            throw new IOException("File exceeds allowed size: " + file.getFileName());
        }
        try (InputStream input = Files.newInputStream(file, StandardOpenOption.READ)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.min(attributes.size(), 8192));
            byte[] buffer = new byte[8192];
            int total = 0;
            while (true) {
                int read = input.read(buffer);
                if (read == -1) break;
                total += read;
                if (total > maxBytes) throw new IOException("File exceeds allowed size: " + file.getFileName());
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    public static String sha256Hex(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    public static String sha256Hex(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IOException("Not a regular file: " + file.getFileName());
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file, StandardOpenOption.READ)) {
                byte[] buffer = new byte[64 * 1024];
                while (true) {
                    int read = input.read(buffer);
                    if (read == -1) break;
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String compactKey(String base64) {
        if (base64 == null) throw new IllegalArgumentException("Key is missing");
        String compact = base64.replaceAll("\\s+", "");
        if (compact.isEmpty() || compact.length() > 4096) throw new IllegalArgumentException("Invalid key length");
        return compact;
    }

    private static byte[] decodeKey(String base64) {
        String compact = compactKey(base64);
        try {
            return Base64.getDecoder().decode(compact);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Invalid Base64 key");
        }
    }

    /** True when the key is a structural Ed25519 SPKI that is not the obsolete test vector. */
    public static boolean isUsableHotpatchPublicKey(String base64) {
        if (base64 == null) return false;
        try {
            String compact = compactKey(base64);
            if (compact.equals(LEGACY_TEST_PUBLIC_KEY_BASE64)) return false;
            byte[] encoded = Base64.getDecoder().decode(compact);
            if (encoded.length != ED25519_SPKI_PREFIX.length + 32) return false;
            for (int i = 0; i < ED25519_SPKI_PREFIX.length; i++) {
                if (encoded[i] != ED25519_SPKI_PREFIX[i]) return false;
            }
            return true;
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    /** Returns the compiled production trust key, or null when it is missing/invalid/obsolete. */
    public static String trustedDefaultPublicKeyOrNull() {
        return isUsableHotpatchPublicKey(DEFAULT_PUBLIC_KEY_BASE64) ? DEFAULT_PUBLIC_KEY_BASE64 : null;
    }

    public static byte[] signManifest(byte[] manifestBytes, String privateKeyBase64) {
        if (manifestBytes == null || manifestBytes.length == 0 || manifestBytes.length > MAX_MANIFEST_BYTES) {
            throw new IllegalArgumentException("Invalid manifest bytes");
        }
        try {
            PrivateKey key = KeyFactory.getInstance("Ed25519")
                    .generatePrivate(new PKCS8EncodedKeySpec(decodeKey(privateKeyBase64)));
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(key);
            signature.update(manifestBytes);
            byte[] signed = signature.sign();
            if (signed.length != SIGNATURE_BYTES) throw new GeneralSecurityException("Unexpected Ed25519 signature length");
            return signed;
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            throw new IllegalArgumentException("Invalid Ed25519 private key or signature operation");
        }
    }

    public static boolean verifyManifestSignature(byte[] manifestBytes, byte[] signatureBytes, String publicKeyBase64) {
        if (manifestBytes == null || manifestBytes.length == 0 || manifestBytes.length > MAX_MANIFEST_BYTES
                || signatureBytes == null || signatureBytes.length != SIGNATURE_BYTES) {
            return false;
        }
        try {
            if (compactKey(publicKeyBase64).equals(LEGACY_TEST_PUBLIC_KEY_BASE64)) return false;
            PublicKey key = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(decodeKey(publicKeyBase64)));
            Signature signature = Signature.getInstance("Ed25519");
            signature.initVerify(key);
            signature.update(manifestBytes);
            return signature.verify(signatureBytes);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            return false;
        }
    }

    /**
     * Computes the deterministic runtime fingerprint described by the Windows
     * hotpatch plan. Only native runtime files and non-version JVM options are
     * included; the bootstrap jar and build timestamps are excluded.
     */
    public static String computeRuntimeFingerprint(Path appDir, Path cfgFile) throws IOException {
        Objects.requireNonNull(appDir, "appDir");
        Objects.requireNonNull(cfgFile, "cfgFile");
        // In a jpackage app image the runtime is a sibling of the app directory
        // (installRoot/app + installRoot/runtime). Test fixtures may place it inside appDir.
        Path runtimeRoot = Files.isRegularFile(appDir.resolve("runtime/release"))
                ? appDir
                : appDir.getParent();
        if (runtimeRoot == null) throw new IOException("jpackage runtime directory is missing");
        MessageDigest digest = sha256Digest();
        updateFingerprintField(digest, "format", "bjtu-win-runtime-fingerprint-v1");
        updateFingerprintField(digest, "bootstrapApiVersion", Integer.toString(BOOTSTRAP_API_VERSION));
        for (String relative : List.of(
                "runtime/release",
                "runtime/bin/server/jvm.dll",
                "runtime/lib/modules",
                "skiko-windows-x64.dll",
                "icudtl.dat")) {
            Path base = relative.startsWith("runtime/") ? runtimeRoot : appDir;
            Path file = base.resolve(relative.replace('/', java.io.File.separatorChar));
            updateFingerprintField(digest, "file", relative);
            updateFingerprintField(digest, "sha256", sha256Hex(file));
        }
        List<String> options = readJavaOptions(cfgFile);
        for (String option : options) {
            updateFingerprintField(digest, "javaOption", option);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Reads [JavaOptions] from a jpackage cfg in file order, excluding the app version property. */
    public static List<String> readJavaOptions(Path cfgFile) throws IOException {
        String text = Files.readString(cfgFile, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
        List<String> options = new ArrayList<>();
        boolean inJavaOptions = false;
        boolean sawSection = false;
        for (String rawLine : text.split("\n", -1)) {
            String line = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inJavaOptions = "[JavaOptions]".equalsIgnoreCase(trimmed);
                if (inJavaOptions) sawSection = true;
                continue;
            }
            if (!inJavaOptions || trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            if (!trimmed.startsWith("java-options=")) continue;
            String option = trimmed.substring("java-options=".length());
            if (option.startsWith("-Djpackage.app-version=")) continue;
            if (option.indexOf('\r') >= 0 || option.indexOf('\n') >= 0) {
                throw new IOException("Invalid Java option in cfg");
            }
            options.add(option);
        }
        if (!sawSection) throw new IOException("cfg does not contain [JavaOptions]");
        return options;
    }

    private static void updateFingerprintField(MessageDigest digest, String label, String value) {
        if (label.indexOf('=') >= 0 || label.indexOf('\n') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Invalid fingerprint field");
        }
        byte[] bytes = (label + "=" + value + "\n").getBytes(StandardCharsets.UTF_8);
        digest.update(bytes);
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    /** Sorted jar entries for a base app/libs directory. */
    public static List<Entry> scanBaseJars(Path libsDir) throws IOException {
        if (!Files.isDirectory(libsDir, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Base libs directory is missing");
        }
        List<Path> files = new ArrayList<>();
        try (var stream = Files.list(libsDir)) {
            stream.forEach(files::add);
        }
        files.sort(Comparator.comparing(path -> path.getFileName().toString()));
        List<Entry> entries = new ArrayList<>();
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (!name.endsWith(".jar")) continue;
            validateJarName(name);
            BasicFileAttributes attr = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attr.isRegularFile() || attr.isSymbolicLink()) {
                throw new IOException("Non-regular jar in base libs: " + name);
            }
            entries.add(new Entry(Entry.KIND_BASE, name, attr.size(), sha256Hex(file)));
        }
        if (entries.isEmpty()) throw new IOException("No jars found in base libs");
        return entries;
    }
}
