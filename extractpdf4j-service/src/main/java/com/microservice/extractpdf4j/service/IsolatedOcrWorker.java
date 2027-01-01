package com.microservice.extractpdf4j.service;

import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

/** Optional per-document JVM isolation. A deadline is enforced outside PDFBox and native OCR.
 * A separate JVM bounds Java heap; OS/container memory, CPU, PID and filesystem limits remain mandatory.
 */
final class IsolatedOcrWorker {
    static final int MAX_INPUT = 20 * 1024 * 1024;
    static final int MAX_OUTPUT = 16 * 1024 * 1024;
    private static final String MAIN = "com.microservice.extractpdf4j.service.IsolatedOcrMain";
    private final Duration timeout;
    private final int heapMiB;
    private final Path root;
    private final List<String> launcher;

    IsolatedOcrWorker(int seconds, int heapMiB) {
        this(Duration.ofSeconds(seconds), heapMiB, Path.of(System.getProperty("java.io.tmpdir")), javaLauncher());
    }

    // Explicit command injection is package-private for bounded, synthetic lifecycle tests only.
    IsolatedOcrWorker(Duration timeout, int heapMiB, Path root, List<String> launcher) {
        if (timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofMinutes(5)) > 0
                || heapMiB < 128 || heapMiB > 1024 || launcher.isEmpty()) {
            throw new IllegalArgumentException("Invalid isolated OCR worker configuration");
        }
        this.timeout = timeout;
        this.heapMiB = heapMiB;
        this.root = root.toAbsolutePath().normalize();
        this.launcher = List.copyOf(launcher);
    }

    /** Packaged Boot jars and normal classpath launches are both supported; executable paths are operator-owned. */
    private static List<String> javaLauncher() {
        Path executable = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        String[] entries = System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator));
        String classpath = String.join(File.pathSeparator, Arrays.stream(entries).map(e -> Path.of(e).toAbsolutePath().normalize().toString()).toList());
        var args = new ArrayList<String>();
        args.add(executable.toString());
        // Boot's PropertiesLauncher supplies the nested libraries and application classes.
        boolean boot = false;
        if (entries.length == 1 && Files.isRegularFile(Path.of(entries[0]))) {
            try (ZipFile zip = new ZipFile(entries[0])) {
                boot = zip.getEntry("org/springframework/boot/loader/launch/PropertiesLauncher.class") != null;
            } catch (IOException e) { throw new IllegalStateException("Cannot inspect service runtime", e); }
        }
        if (boot) args.add("-Dloader.main=" + MAIN);
        args.add("-cp"); args.add(classpath);
        args.add(boot ? "org.springframework.boot.loader.launch.PropertiesLauncher" : MAIN);
        return args;
    }

    byte[] run(MultipartFile file, DocumentOcrRequest request, boolean legacy) throws IOException {
        if (file == null || file.isEmpty() || file.getSize() > MAX_INPUT) throw new IOException("Invalid document size");
        // Experimental external model workers are not silently run outside this isolation policy.
        if (!legacy && (!request.content().equals("PRINTED") || request.neuralRecovery()))
            throw new IllegalArgumentException("Isolated mode supports printed OCR only");
        Path job = privateDirectory(root);
        Path nativeCache = null;
        Process process = null;
        var descendants = new HashSet<ProcessHandle>();
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            try (InputStream input = file.getInputStream(); OutputStream out = Files.newOutputStream(job.resolve("source"), StandardOpenOption.CREATE_NEW)) {
                byte[] chunk = new byte[8192]; int n; long total = 0;
                while ((n = input.read(chunk)) != -1) {
                    if ((total += n) > MAX_INPUT) throw new IOException("Invalid document size");
                    if (System.nanoTime() >= deadline) throw new OcrDeadlineExceededException();
                    out.write(chunk, 0, n);
                }
            }
            Properties settings = new Properties();
            settings.setProperty("legacy", Boolean.toString(legacy));
            if (!legacy) IsolatedOcrMain.encode(request, settings);
            try (OutputStream out = Files.newOutputStream(job.resolve("request"), StandardOpenOption.CREATE_NEW)) { settings.store(out, null); }
            var cmd = new ArrayList<String>();
            cmd.add(launcher.get(0));
            cmd.add("-Xmx" + heapMiB + "m"); cmd.add("-XX:ActiveProcessorCount=2"); cmd.add("-Djava.awt.headless=true");
            cmd.add("-Djava.io.tmpdir=" + job);
            // Keep upload scratch noexec, and the executable JavaCPP cache
            // separate, private and disposable for every isolated job.
            String nativeRoot = System.getProperty("extractpdf4j.service.nativeCacheRoot");
            if (nativeRoot != null) {
                nativeCache = privateDirectory(Path.of(nativeRoot));
                cmd.add("-Dorg.bytedeco.javacpp.cachedir=" + nativeCache);
            } else {
                cmd.add("-Dorg.bytedeco.javacpp.cachedir=" + job.resolve("native-cache"));
            }
            cmd.add("-Duser.home=" + job);
            for (String property : List.of("extractpdf4j.service.unicodeFont", "tesseract.bin")) {
                String value = System.getProperty(property);
                if (value != null) cmd.add("-D" + property + "=" + value);
            }
            cmd.addAll(launcher.subList(1, launcher.size())); cmd.add(job.toString());
            ProcessBuilder builder = new ProcessBuilder(cmd).directory(job.toFile());
            var env = builder.environment();
            env.keySet().removeIf(k -> !Set.of("PATH", "Path", "LANG", "LC_ALL", "LC_CTYPE", "TESSDATA_PREFIX", "SystemRoot", "SYSTEMROOT", "WINDIR", "LD_LIBRARY_PATH").contains(k));
            env.put("OMP_THREAD_LIMIT", "1");
            env.put("HOME", job.toString());
            // No input, request or subprocess text is copied to service logs.
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
            if (System.nanoTime() >= deadline) throw new OcrDeadlineExceededException();
            process = builder.start(); process.getOutputStream().close();
            while (true) {
                descendants.addAll(process.descendants().toList());
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new OcrDeadlineExceededException();
                if (process.waitFor(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS)) break;
            }
            if (process.exitValue() == 2) throw new IllegalArgumentException("Invalid document OCR settings");
            if (process.exitValue() != 0) {
                org.slf4j.LoggerFactory.getLogger(IsolatedOcrWorker.class).warn("Isolated document worker exit category {}", process.exitValue());
                throw new IOException("Isolated document processing failed");
            }
            Path result = job.resolve("result");
            if (!Files.isRegularFile(result, LinkOption.NOFOLLOW_LINKS) || Files.size(result) > MAX_OUTPUT) throw new IOException("Invalid worker output");
            try (InputStream in = Files.newInputStream(result, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = in.readNBytes(MAX_OUTPUT + 1);
                if (bytes.length > MAX_OUTPUT) throw new IOException("Output exceeds size budget");
                return bytes;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new IOException("Isolated document processing interrupted");
        } finally {
            if (process != null) terminate(process, descendants);
            try {
                try { if (nativeCache != null) cleanup(nativeCache); }
                finally { cleanup(job); }
            } catch (IOException failure) {
                org.slf4j.LoggerFactory.getLogger(IsolatedOcrWorker.class).warn("Isolated OCR temporary-directory cleanup failed ({})", failure.getClass().getSimpleName());
                throw new IOException("Isolated OCR temporary-directory cleanup failed");
            }
        }
    }

    private static Path privateDirectory(Path root) throws IOException {
        if (Files.getFileStore(root).supportsFileAttributeView("posix"))
            return Files.createTempDirectory(root, "ocr-job-", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        return Files.createTempDirectory(root, "ocr-job-");
    }

    private static void terminate(Process process, Set<ProcessHandle> known) {
        known.addAll(process.descendants().toList());
        // Kill the root before observed children so it cannot continue launching new tasks.
        if (process.isAlive()) process.destroyForcibly();
        for (ProcessHandle child : known) if (child.isAlive()) child.destroyForcibly();
        boolean interrupted = Thread.interrupted();
        try {
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            process.waitFor(2, TimeUnit.SECONDS);
            while (known.stream().anyMatch(ProcessHandle::isAlive) && System.nanoTime()<until) Thread.sleep(10);
        }
        catch (InterruptedException e) { interrupted = true; }
        finally { if (interrupted) Thread.currentThread().interrupt(); }
    }

    private static void cleanup(Path job) throws IOException {
        // On Windows, process termination can precede release of the directory
        // and file handles. Never put document contents in a shared retry queue.
        retryCleanup(() -> deletePrivateTree(job), Duration.ofSeconds(2));
    }

    private static void deletePrivateTree(Path job) throws IOException {
        if (Files.notExists(job, LinkOption.NOFOLLOW_LINKS)) return;
        List<Path> paths;
        try (var files = Files.walk(job)) {
            // Do not follow symlinks or delete outside the private job directory.
            paths = files.sorted(Comparator.reverseOrder()).toList();
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
        // Close traversal handles before deleting any directory (especially on Windows).
        for (Path path : paths) Files.deleteIfExists(path);
    }

    @FunctionalInterface
    interface CleanupAttempt { void run() throws IOException; }

    // Package-private for deterministic tests of transient and persistent I/O failures.
    static void retryCleanup(CleanupAttempt attempt, Duration budget) throws IOException {
        long until = System.nanoTime() + budget.toNanos();
        long delay = TimeUnit.MILLISECONDS.toNanos(25);
        boolean interrupted = Thread.interrupted();
        try {
            while (true) {
                try {
                    attempt.run();
                    return;
                } catch (IOException failure) {
                    long remaining = until - System.nanoTime();
                    if (remaining <= 0) throw failure; // still fail closed
                    try { TimeUnit.NANOSECONDS.sleep(Math.min(remaining, delay)); }
                    catch (InterruptedException e) { interrupted = true; }
                    delay = Math.min(delay * 2, TimeUnit.MILLISECONDS.toNanos(200));
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
