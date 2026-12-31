package team.bjtuss.bjtuselfservice.windows.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.windows.bootstrap.WindowsBootstrapMain

/**
 * Regression for the process-wide application class loader: after the real
 * main method returns (single-instance wakeup branch), background threads
 * started by the app must still be able to load not-yet-loaded classes from
 * the loader. The old try-with-resources close() broke exactly this case.
 */
class WindowsBootstrapLoaderLifecycleTest {
    @Test
    fun launchKeepsApplicationClassLoaderOpenForBackgroundThreads() {
        val compiler = ToolProvider.getSystemJavaCompiler() ?: return
        HotpatchTestFixtures.withTemp { root ->
            val sourceDir = File(root, "src").apply { mkdirs() }
            val classesDir = File(root, "classes").apply { mkdirs() }
            val fixtureSource = File(sourceDir, "BootstrapLoaderFixture.java")
            fixtureSource.writeText(
                """
                import java.io.File;
                import java.io.IOException;
                import java.io.UncheckedIOException;
                import java.nio.file.Files;
                import java.nio.file.StandardCopyOption;

                public final class BootstrapLoaderFixture {
                    public static void main(String[] args) throws Exception {
                        final File signal = new File(args[0]);
                        final File result = new File(args[1]);
                        final String probeName = args[2];
                        final ClassLoader loader = Thread.currentThread().getContextClassLoader();
                        Thread worker = new Thread(() -> {
                            String outcome;
                            try {
                                long deadline = System.currentTimeMillis() + 8000L;
                                while (!signal.exists() && System.currentTimeMillis() < deadline) {
                                    Thread.sleep(20L);
                                }
                                if (!signal.exists()) throw new AssertionError("main did not return in time");
                                Class<?> probe = Class.forName(probeName, true, loader);
                                Object value = probe.getMethod("value").invoke(null);
                                outcome = "ok:" + value;
                            } catch (Throwable error) {
                                outcome = "error:" + error;
                            }
                            // The reader treats file existence as completion. Publish only after close.
                            try {
                                var pending = result.toPath().resolveSibling("result.tmp");
                                Files.writeString(pending, outcome);
                                Files.move(pending, result.toPath(), StandardCopyOption.ATOMIC_MOVE);
                            } catch (IOException error) {
                                throw new UncheckedIOException(error);
                            }
                        }, "bootstrap-loader-fixture-worker");
                        worker.setDaemon(true);
                        worker.start();
                    }
                }
                """.trimIndent(),
                Charsets.UTF_8,
            )
            val probeSource = File(sourceDir, "BootstrapProbeFixture.java")
            probeSource.writeText(
                """
                public final class BootstrapProbeFixture {
                    public static String value() {
                        return "loaded-after-main-returned";
                    }
                }
                """.trimIndent(),
                Charsets.UTF_8,
            )
            val diagnostics = ByteArrayOutputStream()
            val compileExit = compiler.run(
                null,
                null,
                diagnostics,
                "-d",
                classesDir.absolutePath,
                fixtureSource.absolutePath,
                probeSource.absolutePath,
            )
            assertEquals(0, compileExit, "javac fixture compilation failed: $diagnostics")
            val jar = File(root, "bootstrap-fixture.jar")
            JarOutputStream(jar.outputStream()).use { output ->
                listOf("BootstrapLoaderFixture.class", "BootstrapProbeFixture.class").forEach { name ->
                    output.putNextEntry(JarEntry(name))
                    output.write(File(classesDir, name).readBytes())
                    output.closeEntry()
                }
            }
            val signal = File(root, "signal")
            val result = File(root, "result.txt")
            val updatesRoot = File(root, "updates")
            val plan = WindowsBootstrapMain.LaunchPlan(
                WindowsBootstrapMain.LaunchPlan.MODE_BASE,
                "",
                "BootstrapLoaderFixture",
                listOf(jar.toPath()),
                arrayOf(signal.absolutePath, result.absolutePath, "BootstrapProbeFixture"),
                "a".repeat(64),
                File(root, "app").toPath(),
                File(root, "hotpatch").toPath(),
            )
            val propertyNames = listOf(
                "bjtu.windows.runtime.fingerprint",
                "bjtu.windows.app.dir",
                "bjtu.windows.hotpatch.dir",
                "bjtu.windows.bootstrap.api",
                "bjtu.windows.hotpatch.slot",
            )
            val previousProperties = propertyNames.associateWith { System.getProperty(it) }
            try {
                WindowsBootstrapMain.launch(plan, updatesRoot.toPath())
                // main has returned; the old try-with-resources closed the loader here.
                signal.writeText("go")
                val deadline = System.currentTimeMillis() + 8_000
                while (!result.isFile && System.currentTimeMillis() < deadline) Thread.sleep(20)
                assertTrue(result.isFile, "background thread did not finish")
                assertEquals("ok:loaded-after-main-returned", result.readText())
            } finally {
                propertyNames.forEach { name ->
                    val previous = previousProperties[name]
                    if (previous == null) System.clearProperty(name) else System.setProperty(name, previous)
                }
            }
        }
    }
}
