package com.example.carwithin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class DiagnosticJournalTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void redactsCredentialsAndIdentifiersWithoutRemovingNetworkError() {
        String line = DiagnosticJournal.sanitize("192.168.0.1:10930 refused\nMAC aa:11:bb:22:cc:33 pwd=secret " +
                "\"HUID\":\"private serial\" https://example.test/?ssid=hidden&pwd=secret2");
        assertTrue(line.contains("192.168.0.1:10930 refused"));
        assertFalse(line.contains("aa:11:bb:22:cc:33"));
        assertFalse(line.contains("secret"));
        assertFalse(line.contains("private serial"));
        assertFalse(line.contains("https://"));
        assertFalse(line.contains("\n"));
        String deviceNames = DiagnosticJournal.sanitize("CFMOTO-XXXXXX ZEEHO-AABBCC TL-DASH-ABC123");
        assertEquals("CFMOTO-[已隐藏] ZEEHO-[已隐藏] TL-DASH-[已隐藏]", deviceNames);
    }

    @Test public void exportKeepsCurrentAndPreviousInTimeOrder() throws Exception {
        File store = temporary.newFolder();
        for (int i = 0; i < 410; i++) {
            DiagnosticJournal.append(store, "event-" + i + " " + "a".repeat(1500));
        }
        ByteArrayOutputStream export = new ByteArrayOutputStream();
        DiagnosticJournal.copyTo(store, export);
        String text = export.toString(StandardCharsets.UTF_8);
        assertFalse(text.contains("event-0 "));
        assertTrue(text.indexOf("event-300 ") < text.indexOf("event-409 "));
        assertTrue(text.contains("event-300 "));
        assertTrue(text.contains("event-409 "));
        assertTrue(export.size() <= 512 * 1024);
    }

    @Test public void exportKeepsRecentFailureAfterAnotherAttemptAndRedactsSecrets() throws Exception {
        File store = temporary.newFolder();
        DiagnosticJournal.appendAttempt(store, "attempt-A", "old summary", false);
        DiagnosticJournal.appendAttempt(store, "attempt-B", "attempt-B failed\npwd=hidden-secret", true);
        DiagnosticJournal.appendAttempt(store, "attempt-C", "attempt-C connected", false);

        ByteArrayOutputStream export = new ByteArrayOutputStream();
        DiagnosticJournal.copyTo(store, export);
        String text = export.toString(StandardCharsets.UTF_8);
        assertTrue(text.startsWith("最近一次 MotoPlay 连接尝试\nattempt-C connected\n"));
        assertTrue(text.contains("最近一次 MotoPlay 连接失败\nattempt-B failed\n"));
        assertTrue(text.contains("故障 · MOTOPLAY"));
        assertFalse(text.contains("old summary"));
        assertFalse(text.contains("hidden-secret"));
        assertTrue(text.indexOf("连接日志") < text.indexOf("attempt-A"));
    }

    @Test public void automaticallyFreezesFaultContextAcrossJournalRotation() throws Exception {
        File store = temporary.newFolder();
        DiagnosticJournal.append(store, "screen-off-before-fault");
        DiagnosticJournal.recordFault(store, "INSTRUMENT_TCP", "read stopped pwd=fault-secret");
        for (int i = 0; i < 410; i++) {
            DiagnosticJournal.append(store, "later-" + i + " " + "a".repeat(1500));
        }

        ByteArrayOutputStream export = new ByteArrayOutputStream();
        DiagnosticJournal.copyTo(store, export);
        String text = export.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("screen-off-before-fault"));
        assertTrue(text.contains("INSTRUMENT_TCP"));
        assertTrue(text.indexOf("screen-off-before-fault") < text.indexOf("later-409 "));
        assertFalse(text.contains("fault-secret"));
    }

    @Test public void nextLaunchSavesAnInterruptedProjectionBeforeStartingTheNewLog() throws Exception {
        File store = temporary.newFolder();
        DiagnosticJournal.startRun(store, "runtime-start-first");
        DiagnosticJournal.beginProjection(store, "projection-first");
        DiagnosticJournal.append(store, "last-background-event");
        DiagnosticJournal.startRun(store, "runtime-start-second");
        DiagnosticJournal.startRun(store, "runtime-start-third");

        ByteArrayOutputStream export = new ByteArrayOutputStream();
        DiagnosticJournal.copyTo(store, export);
        String text = export.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("上次投屏未正常结束 · projection-first"));
        assertTrue(text.indexOf("last-background-event") < text.indexOf("runtime-start-second"));
        assertEquals(1, store.listFiles((directory, name) -> name.startsWith("carwithin-fault-")).length);
    }

    @Test public void aCleanStopDoesNotCreateAnInterruptedSessionSnapshot() throws Exception {
        File store = temporary.newFolder();
        DiagnosticJournal.beginProjection(store, "projection-stopped");
        DiagnosticJournal.endProjection(store, "projection-stopped");
        DiagnosticJournal.startRun(store, "runtime-restarted");

        assertEquals(0, store.listFiles((directory, name) -> name.startsWith("carwithin-fault-")).length);
    }

    @Test public void aSavedCrashKeepsItsProjectionIdWithoutADuplicateOnRelaunch() throws Exception {
        File store = temporary.newFolder();
        DiagnosticJournal.beginProjection(store, "crashed-projection");
        DiagnosticJournal.recordCrash(store, "java.lang.IllegalStateException");
        DiagnosticJournal.startRun(store, "runtime-restarted");

        File[] snapshots = store.listFiles((directory, name) -> name.startsWith("carwithin-fault-"));
        assertEquals(1, snapshots.length);
        String text = java.nio.file.Files.readString(snapshots[0].toPath());
        assertTrue(text.contains("APP_CRASH"));
        assertTrue(text.contains("crashed-projection"));
        assertTrue(text.contains("java.lang.IllegalStateException"));
    }

    @Test public void preservesTheNewestSixFaultsAndPrunesOnlyOlderSnapshots() throws Exception {
        File store = temporary.newFolder();
        for (int i = 0; i < 8; i++) {
            DiagnosticJournal.recordFault(store, "FAULT_" + i, "diagnostic");
        }
        File[] snapshots = store.listFiles((directory, name) -> name.startsWith("carwithin-fault-"));
        assertEquals(6, snapshots.length);
        java.util.Arrays.sort(snapshots);
        assertTrue(java.nio.file.Files.readString(snapshots[0].toPath()).startsWith("故障 · FAULT_2"));
        assertTrue(java.nio.file.Files.readString(snapshots[5].toPath()).startsWith("故障 · FAULT_7"));
    }

    @Test public void aBlockedExportCannotPreventNewFaultsFromBeingSaved() throws Exception {
        File store = temporary.newFolder();
        DiagnosticJournal.append(store, "previous-projection-event");
        CountDownLatch exporting = new CountDownLatch(1);
        CountDownLatch releaseExport = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> export = workers.submit(() -> {
                DiagnosticJournal.copyTo(store, new OutputStream() {
                    @Override public void write(int value) throws IOException {
                        exporting.countDown();
                        try {
                            releaseExport.await();
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                            throw new IOException(error);
                        }
                    }
                });
                return null;
            });
            assertTrue(exporting.await(2, TimeUnit.SECONDS));
            Future<?> fault = workers.submit(() -> {
                DiagnosticJournal.recordFault(store, "INSTRUMENT_TCP", "new fault during export");
                return null;
            });
            fault.get(2, TimeUnit.SECONDS);
            releaseExport.countDown();
            export.get(2, TimeUnit.SECONDS);
        } finally {
            releaseExport.countDown();
            workers.shutdownNow();
        }
    }
}
