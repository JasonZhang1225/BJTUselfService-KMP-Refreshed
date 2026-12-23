package team.bjtuss.bjtuselfservice.windows.bootstrap;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Dependency-free Windows launcher. It authenticates a hotpatch slot with
 * Ed25519, checks every SHA-256 entry, performs two-strike rollback and only
 * then creates one URLClassLoader whose parent is the platform class loader.
 */
public final class WindowsBootstrapMain {
    public static final long DEFAULT_WAIT_PID_TIMEOUT_MILLIS = 15_000L;
    private static final String WAIT_PID_PREFIX = "--bjtu-wait-pid=";
    private static final String PROP_RUNTIME_FINGERPRINT = "bjtu.windows.runtime.fingerprint";
    private static final String PROP_APP_DIR = "bjtu.windows.app.dir";
    private static final String PROP_HOTPATCH_DIR = "bjtu.windows.hotpatch.dir";
    private static final String PROP_HOTPATCH_SLOT = "bjtu.windows.hotpatch.slot";
    private static final String PROP_BOOTSTRAP_API = "bjtu.windows.bootstrap.api";

    private WindowsBootstrapMain() {
    }

    public record LaunchPlan(
            String mode,
            String slotName,
            String mainClass,
            List<Path> classpath,
            String[] args,
            String runtimeFingerprint,
            Path appDir,
            Path hotpatchDir) {
        public static final String MODE_BASE = "base";
        public static final String MODE_HOTPATCH = "hotpatch";

        public LaunchPlan {
            classpath = List.copyOf(classpath);
            args = args == null ? new String[0] : args.clone();
        }
    }

    public static void main(String[] args) {
        Path appDir;
        try {
            appDir = resolveAppDir();
            repairJpackageAppPath(appDir, System.getProperty("jpackage.app-path"), currentProcessCommand());
        } catch (Throwable error) {
            System.err.println("BJTU bootstrap could not locate the application directory.");
            error.printStackTrace(System.err);
            System.exit(1);
            return;
        }
        ParsedArguments parsed = parseInternalArguments(args);
        if (parsed.waitForPid() != null) {
            waitForProcessExit(parsed.waitForPid(), DEFAULT_WAIT_PID_TIMEOUT_MILLIS);
        }
        try {
            Path updatesRoot = resolveUpdatesRoot();
            LaunchPlan plan = prepare(
                    appDir,
                    updatesRoot,
                    parsed.cleanArguments(),
                    HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64);
            launch(plan, updatesRoot);
        } catch (Throwable error) {
            System.err.println("BJTU bootstrap failed before the application could start.");
            error.printStackTrace(System.err);
            System.exit(1);
        }
    }

    /**
     * Prepares a launch plan, atomically maintaining boot attempt state. Tests
     * call this directly with a temporary base image and injected public key.
     */
    public static LaunchPlan prepare(
            Path appDir,
            Path updatesRoot,
            String[] args,
            String publicKeyBase64) throws IOException, HotpatchVerifier.VerificationException {
        Path baseAppDir = appDir.toAbsolutePath().normalize();
        Path updatesDir = updatesRoot.toAbsolutePath().normalize();
        Path hotpatchDir = updatesDir.resolve("hotpatch");
        if (!Files.isDirectory(baseAppDir, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Application directory is missing");
        }
        HotpatchManifestCodec.Manifest baseManifest = readBaseManifest(baseAppDir);
        // Base jars live in the MSI-protected install directory. Verify them as
        // well so a corrupt installation fails loudly instead of loading random bytes.
        HotpatchVerifier.validateEntries(baseAppDir, baseAppDir, baseManifest);
        LaunchPlan basePlan = basePlan(baseAppDir, hotpatchDir, baseManifest, args);
        // Setup must always use the verified migration code shipped in its own MSI.
        if (args != null && args.length > 0 && "--bjtu-migrate-install".equals(args[0])) return basePlan;
        if (!HotpatchManifestCodec.isUsableHotpatchPublicKey(publicKeyBase64)) {
            // No valid production trust configuration: never load, activate or clean
            // hotpatch slots; keep the verified MSI-owned base launchable instead.
            return basePlan;
        }
        Path activeFile = hotpatchDir.resolve("active.properties");
        if (!Files.isDirectory(hotpatchDir, LinkOption.NOFOLLOW_LINKS) || !Files.exists(activeFile, LinkOption.NOFOLLOW_LINKS)) {
            return basePlan;
        }

        Path lockPath = hotpatchDir.resolve(".bootstrap.lock");
        try (FileChannel lockChannel = FileChannel.open(
                lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = lockChannel.lock()) {
            if (!lock.isValid()) throw new IOException("Bootstrap state lock is not valid");
            HotpatchManifestCodec.ActiveState state;
            try {
                state = HotpatchManifestCodec.readActiveState(activeFile);
            } catch (IOException invalidState) {
                bestEffortFailureMarker(updatesDir, "", HotpatchManifestCodec.FAILURE_REASON_BOOT);
                safeDeleteTree(hotpatchDir.resolve("slots"));
                Files.deleteIfExists(activeFile);
                return basePlan;
            }
            if (state.activeSlot().isEmpty()) {
                return basePlan;
            }
            return decideWithActiveState(
                    baseAppDir, updatesDir, hotpatchDir, baseManifest, state, publicKeyBase64, args, basePlan);
        } catch (IOException | SecurityException | OverlappingFileLockException unavailable) {
            // The MSI image has already passed verification. Never load a slot without
            // the lock or treat an unavailable state store as a failed patch boot.
            return basePlan;
        }
    }

    private static HotpatchManifestCodec.Manifest readBaseManifest(Path appDir) throws IOException {
        byte[] bytes;
        try {
            bytes = HotpatchManifestCodec.readBoundedRegularFile(
                    appDir.resolve("base-manifest.txt"), HotpatchManifestCodec.MAX_MANIFEST_BYTES);
        } catch (IOException error) {
            throw new IOException("Base manifest is missing or unreadable", error);
        }
        HotpatchManifestCodec.Manifest manifest;
        try {
            manifest = HotpatchManifestCodec.parseManifest(bytes);
        } catch (IllegalArgumentException error) {
            throw new IOException("Base manifest is malformed", error);
        }
        for (HotpatchManifestCodec.Entry entry : manifest.entries()) {
            if (entry.isPatch()) {
                throw new IOException("Base manifest must only contain base entries");
            }
        }
        return manifest;
    }

    private static LaunchPlan decideWithActiveState(
            Path baseAppDir,
            Path updatesDir,
            Path hotpatchDir,
            HotpatchManifestCodec.Manifest baseManifest,
            HotpatchManifestCodec.ActiveState state,
            String publicKeyBase64,
            String[] args,
            LaunchPlan basePlan) throws IOException {
        Path slotsDir = hotpatchDir.resolve("slots");
        Path activeFile = hotpatchDir.resolve("active.properties");
        String activeSlot = state.activeSlot();
        Path activeSlotDir = safeSlotDir(slotsDir, activeSlot);
        boolean cli = args != null && args.length > 0 && "agent".equals(args[0]);
        // Leave a pending GUI rollback to the next GUI launch.
        if (cli && state.bootAttempts() >= 2) return basePlan;

        try {
            HotpatchManifestCodec.Manifest manifest = readVerifiedManifest(activeSlotDir, publicKeyBase64);
            String expectedSlotName = HotpatchManifestCodec.slotDirectoryName(manifest.tag(), manifest.build());
            if (!activeSlot.equals(expectedSlotName)) {
                throw new HotpatchVerifier.VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT,
                        "Active slot directory name does not match manifest tag and build");
            }
            if (!baseManifest.mainClass().equals(manifest.mainClass())) {
                throw new HotpatchVerifier.VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Active slot main class differs from base");
            }
            if (!baseManifest.runtimeFingerprint().equals(manifest.runtimeFingerprint())) {
                throw new HotpatchVerifier.VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_RUNTIME, "Active slot runtime fingerprint differs");
            }
            if (manifest.build() <= baseManifest.build()) {
                purgeSuperseded(baseAppDir, hotpatchDir, baseManifest, publicKeyBase64);
                return basePlan;
            }
            HotpatchVerifier.validateEntries(activeSlotDir, baseAppDir, manifest);
            if (state.bootAttempts() >= 2) {
                throw new HotpatchVerifier.VerificationException(
                        HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch slot crashed twice");
            }
            if (!cli) {
                HotpatchManifestCodec.ActiveState next = new HotpatchManifestCodec.ActiveState(
                        activeSlot, state.previousSlot(), state.bootAttempts() + 1);
                HotpatchManifestCodec.writeActiveStateAtomically(activeFile, next);
            }
            return hotpatchPlan(baseAppDir, hotpatchDir, manifest, activeSlot, args);
        } catch (HotpatchVerifier.VerificationException failure) {
            return fallbackFromFailedSlot(
                    baseAppDir, updatesDir, hotpatchDir, baseManifest, state,
                    failure.reason(), publicKeyBase64, args, basePlan, cli);
        }
    }

    private static HotpatchManifestCodec.Manifest readVerifiedManifest(Path slotDir, String publicKeyBase64)
            throws IOException, HotpatchVerifier.VerificationException {
        if (slotDir == null || !Files.isDirectory(slotDir, LinkOption.NOFOLLOW_LINKS)) {
            throw new HotpatchVerifier.VerificationException(
                    HotpatchManifestCodec.FAILURE_REASON_BOOT, "Hotpatch slot directory is missing");
        }
        return HotpatchVerifier.readAndVerifySignedManifest(slotDir, publicKeyBase64);
    }

    private static LaunchPlan fallbackFromFailedSlot(
            Path baseAppDir,
            Path updatesDir,
            Path hotpatchDir,
            HotpatchManifestCodec.Manifest baseManifest,
            HotpatchManifestCodec.ActiveState state,
            String reason,
            String publicKeyBase64,
            String[] args,
            LaunchPlan basePlan,
            boolean cli) throws IOException {
        Path slotsDir = hotpatchDir.resolve("slots");
        Path activeFile = hotpatchDir.resolve("active.properties");
        Path failedDir = safeSlotDir(slotsDir, state.activeSlot());
        bestEffortFailureMarker(updatesDir, HotpatchManifestCodec.tagFromSlotName(state.activeSlot()), reason);
        safeDeleteTree(failedDir);

        String previous = state.previousSlot();
        if (!previous.isEmpty() && !previous.equals(state.activeSlot())) {
            Path previousDir = safeSlotDir(slotsDir, previous);
            try {
                HotpatchManifestCodec.Manifest manifest = readVerifiedManifest(previousDir, publicKeyBase64);
                if (!previous.equals(HotpatchManifestCodec.slotDirectoryName(manifest.tag(), manifest.build()))
                        || !baseManifest.mainClass().equals(manifest.mainClass())
                        || !baseManifest.runtimeFingerprint().equals(manifest.runtimeFingerprint())
                        || manifest.build() <= baseManifest.build()) {
                    throw new HotpatchVerifier.VerificationException(
                            HotpatchManifestCodec.FAILURE_REASON_BOOT, "Previous slot is incompatible");
                }
                HotpatchVerifier.validateEntries(previousDir, baseAppDir, manifest);
                HotpatchManifestCodec.writeActiveStateAtomically(
                        activeFile, new HotpatchManifestCodec.ActiveState(previous, "", cli ? 0 : 1));
                pruneSlots(slotsDir, baseAppDir, baseManifest, manifest.build(), publicKeyBase64, previous);
                return hotpatchPlan(baseAppDir, hotpatchDir, manifest, previous, args);
            } catch (HotpatchVerifier.VerificationException ignoredFallback) {
                safeDeleteTree(previousDir);
            }
        }

        // No valid previous slot: return to the untouched MSI-owned base while
        // retaining any newer downloaded slot that is still waiting for activation.
        pruneSlots(slotsDir, baseAppDir, baseManifest, baseManifest.build(), publicKeyBase64, "");
        try {
            Files.deleteIfExists(activeFile);
        } catch (IOException ignoredDelete) {
            // A stale pointer is harmless: the next boot will simply retry fallback.
        }
        return basePlan;
    }

    private static void purgeSuperseded(
            Path baseAppDir,
            Path hotpatchDir,
            HotpatchManifestCodec.Manifest baseManifest,
            String publicKeyBase64) {
        pruneSlots(
                hotpatchDir.resolve("slots"), baseAppDir, baseManifest, baseManifest.build(), publicKeyBase64, "");
        try {
            Files.deleteIfExists(hotpatchDir.resolve("active.properties"));
        } catch (IOException ignored) {
            // Base is already newer than the stale signed slot, so launching base remains safe.
        }
    }

    /**
     * Removes obsolete slot directories while preserving the kept active slot
     * and any complete, signed slot that is strictly newer than the active
     * build (a downloaded patch waiting for the user to restart).
     */
    private static void pruneSlots(
            Path slotsDir,
            Path baseAppDir,
            HotpatchManifestCodec.Manifest baseManifest,
            int activeBuildFloor,
            String publicKeyBase64,
            String keepSlot) {
        if (!Files.isDirectory(slotsDir, LinkOption.NOFOLLOW_LINKS)) return;
        try (java.util.stream.Stream<Path> children = Files.list(slotsDir)) {
            for (Path child : children.toList()) {
                Path fileName = child.getFileName();
                String name = fileName == null ? "" : fileName.toString();
                if (!name.isEmpty() && name.equals(keepSlot)) continue;
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)
                        && HotpatchVerifier.isValidFutureSlot(
                                child, baseAppDir, baseManifest, activeBuildFloor, publicKeyBase64)) {
                    continue;
                }
                safeDeleteTree(child);
            }
        } catch (IOException ignored) {
            // Cleanup is best-effort; obsolete slots are retried on the next healthy boot.
        }
    }

    private static void bestEffortFailureMarker(Path updatesDir, String tag, String reason) {
        try {
            HotpatchManifestCodec.writeInstallFailure(updatesDir, tag, reason);
        } catch (IOException ignored) {
            // Rollback must not depend on the notification marker being writable.
        }
    }

    private static void safeDeleteTree(Path path) {
        try {
            HotpatchVerifier.deleteRecursively(path);
        } catch (IOException ignored) {
            // A locked obsolete slot is retried by the runtime health cleanup.
        }
    }

    private static Path safeSlotDir(Path slotsDir, String slot) {
        HotpatchManifestCodec.validateSlotName(slot);
        Path root = slotsDir.toAbsolutePath().normalize();
        Path child = root.resolve(slot).normalize();
        if (!root.equals(child.getParent())) {
            throw new IllegalArgumentException("Slot escapes slots directory");
        }
        return child;
    }

    private static LaunchPlan basePlan(
            Path appDir,
            Path hotpatchDir,
            HotpatchManifestCodec.Manifest baseManifest,
            String[] args) {
        List<Path> classpath = new ArrayList<>();
        classpath.add(appDir.resolve("windows-bootstrap.jar"));
        for (HotpatchManifestCodec.Entry entry : baseManifest.entries()) {
            classpath.add(appDir.resolve("libs").resolve(entry.name()));
        }
        return new LaunchPlan(
                LaunchPlan.MODE_BASE, "", baseManifest.mainClass(), classpath,
                args == null ? new String[0] : args, baseManifest.runtimeFingerprint(), appDir, hotpatchDir);
    }

    private static LaunchPlan hotpatchPlan(
            Path appDir,
            Path hotpatchDir,
            HotpatchManifestCodec.Manifest manifest,
            String slot,
            String[] args) {
        List<Path> classpath = new ArrayList<>();
        classpath.add(appDir.resolve("windows-bootstrap.jar"));
        for (HotpatchManifestCodec.Entry entry : manifest.entries()) {
            Path root = entry.isPatch()
                    ? hotpatchDir.resolve("slots").resolve(slot).resolve("jars")
                    : appDir.resolve("libs");
            classpath.add(root.resolve(entry.name()));
        }
        return new LaunchPlan(
                LaunchPlan.MODE_HOTPATCH, slot, manifest.mainClass(), classpath,
                args == null ? new String[0] : args, manifest.runtimeFingerprint(), appDir, hotpatchDir);
    }

    /**
     * Creates the single application class loader and invokes the real main
     * class. Public so lifecycle tests can verify that the loader is never
     * closed when the main thread returns.
     */
    public static void launch(LaunchPlan plan, Path updatesRoot) throws Throwable {
        Path hotpatchDir = updatesRoot.toAbsolutePath().normalize().resolve("hotpatch");
        System.setProperty(PROP_RUNTIME_FINGERPRINT, plan.runtimeFingerprint());
        System.setProperty(PROP_APP_DIR, plan.appDir().toString());
        System.setProperty(PROP_HOTPATCH_DIR, hotpatchDir.toString());
        System.setProperty(PROP_BOOTSTRAP_API, Integer.toString(HotpatchManifestCodec.BOOTSTRAP_API_VERSION));
        if (plan.slotName().isEmpty()) {
            System.clearProperty(PROP_HOTPATCH_SLOT);
        } else {
            System.setProperty(PROP_HOTPATCH_SLOT, plan.slotName());
        }

        URL[] urls = new URL[plan.classpath().size()];
        for (int i = 0; i < urls.length; i++) {
            urls[i] = plan.classpath().get(i).toUri().toURL();
        }
        Thread thread = Thread.currentThread();
        ClassLoader previousLoader = thread.getContextClassLoader();
        // The application URLClassLoader lives for the entire process: the main
        // thread may return immediately after waking an existing window while
        // non-daemon AWT threads, shutdown hooks and background cleanup threads
        // still load classes and resources from these jars. Closing it here
        // would break them, so the loader is intentionally left open until the
        // JVM exits.
        URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
        try {
            thread.setContextClassLoader(loader);
            Class<?> mainClass = Class.forName(plan.mainClass(), true, loader);
            Method main = mainClass.getMethod("main", String[].class);
            try {
                main.invoke(null, (Object) plan.args());
            } catch (InvocationTargetException wrapped) {
                Throwable cause = wrapped.getCause();
                throw cause == null ? wrapped : cause;
            }
        } finally {
            thread.setContextClassLoader(previousLoader);
        }
    }

    private static Path resolveAppDir() throws Exception {
        URI location = WindowsBootstrapMain.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        return resolveAppDir(
                System.getProperty("jpackage.app-path"),
                currentProcessCommand(),
                Paths.get(location));
    }

    public static Path resolveAppDir(String appPath, String processCommand, Path codeSourceLocation) throws IOException {
        Path executable = resolveLauncherExecutable(appPath, processCommand);
        if (executable != null) {
            Path installDir = executable.getParent();
            if (installDir != null) {
                Path candidate = installDir.resolve("app").normalize();
                if (Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) return candidate;
                if (Files.isDirectory(installDir, LinkOption.NOFOLLOW_LINKS)) return installDir;
            }
        }
        if (codeSourceLocation != null) {
            Path codeLocation = codeSourceLocation.toAbsolutePath().normalize();
            if (Files.isRegularFile(codeLocation)) {
                Path parent = codeLocation.getParent();
                if (parent != null) return parent;
            }
            if (Files.isDirectory(codeLocation)) return codeLocation;
        }
        throw new IOException("Cannot locate application directory");
    }

    /**
     * On non-CJK Windows (e.g. en-US CP1252), the jpackage native launcher encodes
     * -Djpackage.app-path via CP_ACP, turning Chinese launcher names into "?????".
     * When jpackage.app-path is set yet mangled/missing, repair it using the Win32
     * UTF-16 process image path so downstream migration/updater checks see the real exe.
     */
    public static Path repairJpackageAppPath(Path appDir, String currentAppPath, String processCommand) {
        if (currentAppPath == null || currentAppPath.isBlank()) return null;
        if (validLauncherPath(currentAppPath) != null) return null;
        Path actual = validLauncherPath(processCommand);
        if (actual == null) return null;
        Path normalizedAppDir = appDir.toAbsolutePath().normalize();
        Path actualDir = actual.getParent();
        if (actualDir == null) return null;
        if (!actualDir.equals(normalizedAppDir.getParent()) && !actualDir.equals(normalizedAppDir)) return null;
        System.setProperty("jpackage.app-path", actual.toString());
        return actual;
    }

    private static Path resolveLauncherExecutable(String rawAppPath, String processCommand) {
        Path direct = validLauncherPath(rawAppPath);
        if (direct != null) return direct;
        if (rawAppPath != null && !rawAppPath.isBlank()) {
            return validLauncherPath(processCommand);
        }
        return null;
    }

    private static Path validLauncherPath(String raw) {
        if (raw == null || raw.isBlank()) return null;
        Path candidate;
        try {
            candidate = Paths.get(raw.trim()).toAbsolutePath().normalize();
        } catch (InvalidPathException ignored) {
            return null;
        }
        Path fileName = candidate.getFileName();
        if (fileName == null) return null;
        String name = fileName.toString().toLowerCase(java.util.Locale.ROOT);
        if (!name.endsWith(".exe") || name.equals("java.exe") || name.equals("javaw.exe")) return null;
        return Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) ? candidate : null;
    }

    private static String currentProcessCommand() {
        try {
            return ProcessHandle.current().info().command().orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Path resolveUpdatesRoot() {
        String override = System.getProperty("bjtu.windows.updates.dir");
        if (override != null && !override.isBlank()) return Paths.get(override);
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData != null && !localAppData.isBlank())
                ? Paths.get(localAppData)
                : Paths.get(System.getProperty("user.home", "."));
        return base.resolve("BJTUselfServiceKMP").resolve("app-updates");
    }

    private record ParsedArguments(Long waitForPid, String[] cleanArguments) {
    }

    private static ParsedArguments parseInternalArguments(String[] args) {
        Long waitForPid = null;
        List<String> clean = new ArrayList<>();
        if (args != null) {
            for (String arg : args) {
                if (arg != null && arg.startsWith(WAIT_PID_PREFIX)) {
                    String raw = arg.substring(WAIT_PID_PREFIX.length());
                    try {
                        long parsed = Long.parseLong(raw);
                        if (parsed > 0) waitForPid = parsed;
                    } catch (NumberFormatException ignored) {
                        // Internal launcher flag is always consumed; malformed values are ignored.
                    }
                } else if (arg != null) {
                    clean.add(arg);
                }
            }
        }
        return new ParsedArguments(waitForPid, clean.toArray(String[]::new));
    }

    private static void waitForProcessExit(long pid, long timeoutMillis) {
        if (pid <= 0 || pid == ProcessHandle.current().pid()) return;
        Optional<ProcessHandle> old = ProcessHandle.of(pid);
        if (old.isEmpty() || !old.get().isAlive()) return;
        try {
            old.get().onExit().get(Math.max(0L, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ignored) {
            // Proceed after the bounded wait; the application's single-instance lock is still authoritative.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // A process that vanished between lookup and wait is already gone.
        }
    }
}
