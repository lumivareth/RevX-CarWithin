package com.example.carwithin;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/** App-private, rotating connection diagnostics. */
final class DiagnosticJournal {
    private static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_FAULTS = 6;
    private static final String NAME = "carwithin-diagnostics.log";
    private static final String ATTEMPT = "motoplay-last-attempt.txt";
    private static final String FAILURE = "motoplay-last-failure.txt";
    private static final String ACTIVE_PROJECTION = "carwithin-active-projection.txt";
    private static final String FAULT_PREFIX = "carwithin-fault-";
    private static final Pattern FAULT_FILE = Pattern.compile(FAULT_PREFIX + "[0-9]{19}\\.log");
    private static final Pattern URL = Pattern.compile("(?i)https?://[^\\s，；]+" );
    private static final Pattern MAC = Pattern.compile("(?i)(?<![a-f0-9])(?:[a-f0-9]{2}:){5}[a-f0-9]{2}(?![a-f0-9])");
    private static final Pattern SECRET = Pattern.compile("(?i)(\\b(?:pwd|password|passphrase|psk|token|huid|serial|sn|vin|encryptedHUID)\\b[\\s\"']*[:=]\\s*)(?:\"[^\"]*\"|'[^']*'|[^\\s,，；}]+)");

    private static final Pattern INSTRUMENT_NAME = Pattern.compile("(?i)\\b((?:DIRECT-[a-z0-9]{2}-)?(?:CFMOTO|MotoPlay)[-_]|ZEEHO-|TL-DASH-|DIRECT-9c4h)[a-z0-9_-]{3,32}\\b");

    private DiagnosticJournal() {}

    static String sanitize(String raw) {
        String text = raw.replaceAll("[\\p{Cntrl}]+", " ").trim();
        text = URL.matcher(text).replaceAll("[链接已隐藏]");
        text = MAC.matcher(text).replaceAll("[MAC 已隐藏]");
        text = SECRET.matcher(text).replaceAll("$1[已隐藏]");
        text = INSTRUMENT_NAME.matcher(text).replaceAll("$1[已隐藏]");
        return text.substring(0, Math.min(text.length(), 1600));
    }

    static synchronized void append(File directory, String safeMessage) throws IOException {
        byte[] line = (Instant.now() + " " + safeMessage + "\n").getBytes(StandardCharsets.UTF_8);
        File active = new File(directory, NAME);
        if (active.length() + line.length > MAX_BYTES) {
            Files.move(active.toPath(), new File(directory, NAME + ".1").toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.write(active.toPath(), line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    static synchronized void startRun(File directory, String message) throws IOException {
        String previous = activeProjection(directory);
        if (previous != null) {
            recordFault(directory, "PROJECTION_INTERRUPTED", "上次投屏未正常结束 · " + previous);
            endProjection(directory, previous);
        }
        append(directory, sanitize(message));
    }

    static synchronized void beginProjection(File directory, String session) throws IOException {
        saveSummary(directory, ACTIVE_PROJECTION, session.getBytes(StandardCharsets.UTF_8));
    }

    static synchronized void endProjection(File directory, String session) throws IOException {
        if (session.equals(activeProjection(directory))) {
            Files.deleteIfExists(new File(directory, ACTIVE_PROJECTION).toPath());
        }
    }

    private static String activeProjection(File directory) throws IOException {
        File active = new File(directory, ACTIVE_PROJECTION);
        return active.isFile() ? new String(Files.readAllBytes(active.toPath()), StandardCharsets.UTF_8) : null;
    }

    static synchronized void recordCrash(File directory, String message) throws IOException {
        String session = activeProjection(directory);
        recordFault(directory, "APP_CRASH", (session == null ? "" : "会话 [" + session + "] · ") + message);
        if (session != null) endProjection(directory, session);
    }

    static synchronized void recordFault(File directory, String code, String message) throws IOException {
        String fault = sanitize(code);
        Instant now = Instant.now();
        append(directory, "故障 [" + fault + "] · " + sanitize(message));
        File[] retained = faultFiles(directory);
        long id = now.toEpochMilli();
        if (retained.length > 0) {
            String newest = retained[retained.length - 1].getName();
            id = Math.max(id, Long.parseLong(newest.substring(FAULT_PREFIX.length(), newest.length() - 4)) + 1);
        }
        File snapshot = new File(directory, FAULT_PREFIX + String.format(Locale.ROOT, "%019d.log", id));
        File pending = new File(directory, "carwithin-fault.tmp");
        try (FileOutputStream output = new FileOutputStream(pending)) {
            output.write(("故障 · " + fault + " · " + now + "\n").getBytes(StandardCharsets.UTF_8));
            copyLiveLogs(directory, output);
            output.getFD().sync();
        }
        moveIntoPlace(pending, snapshot);
        for (int index = 0; index <= retained.length - MAX_FAULTS; index++) {
            Files.deleteIfExists(retained[index].toPath());
        }
    }

    private static File[] faultFiles(File directory) throws IOException {
        File[] files = directory.listFiles((parent, name) -> FAULT_FILE.matcher(name).matches());
        if (files == null) throw new IOException("无法读取诊断目录");
        Arrays.sort(files);
        return files;
    }

    static synchronized void appendAttempt(File directory, String safeMessage, String summary, boolean failed) throws IOException {
        StringJoiner safeSummary = new StringJoiner("\n");
        for (String line : summary.split("\n")) safeSummary.add(sanitize(line));
        byte[] contents = safeSummary.toString().getBytes(StandardCharsets.UTF_8);
        saveSummary(directory, ATTEMPT, contents);
        if (failed) {
            saveSummary(directory, FAILURE, contents);
            recordFault(directory, "MOTOPLAY", safeMessage);
        } else append(directory, safeMessage);
    }

    private static void saveSummary(File directory, String name, byte[] contents) throws IOException {
        File snapshot = new File(directory, name);
        File pending = new File(directory, name + ".tmp");
        Files.write(pending.toPath(), contents);
        moveIntoPlace(pending, snapshot);
    }

    private static void moveIntoPlace(File pending, File snapshot) throws IOException {
        try {
            Files.move(pending.toPath(), snapshot.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException error) {
            Files.move(pending.toPath(), snapshot.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void copyTo(File directory, OutputStream output) throws IOException {
        ByteArrayOutputStream export = new ByteArrayOutputStream();
        collectExport(directory, export);
        export.writeTo(output);
    }

    private static synchronized void collectExport(File directory, OutputStream output) throws IOException {
        File snapshot = new File(directory, ATTEMPT);
        if (snapshot.isFile()) {
            byte[] latest = Files.readAllBytes(snapshot.toPath());
            output.write("最近一次 MotoPlay 连接尝试\n".getBytes(StandardCharsets.UTF_8));
            output.write(latest);
            File failure = new File(directory, FAILURE);
            if (failure.isFile()) {
                byte[] failed = Files.readAllBytes(failure.toPath());
                if (!Arrays.equals(latest, failed)) {
                    output.write("\n\n最近一次 MotoPlay 连接失败\n".getBytes(StandardCharsets.UTF_8));
                    output.write(failed);
                }
            }
            output.write("\n\n连接日志\n".getBytes(StandardCharsets.UTF_8));
        }
        File[] faults = faultFiles(directory);
        if (faults.length > 0) {
            output.write("\n自动保留的故障快照\n".getBytes(StandardCharsets.UTF_8));
            for (File fault : faults) {
                output.write('\n');
                Files.copy(fault.toPath(), output);
            }
            output.write("\n当前滚动日志\n".getBytes(StandardCharsets.UTF_8));
        }
        copyLiveLogs(directory, output);
    }

    private static void copyLiveLogs(File directory, OutputStream output) throws IOException {
        for (String name : new String[]{NAME + ".1", NAME}) {
            File log = new File(directory, name);
            if (log.isFile()) Files.copy(log.toPath(), output);
        }
    }
}
