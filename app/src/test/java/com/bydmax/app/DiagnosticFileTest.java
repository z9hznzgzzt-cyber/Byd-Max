package com.bydmax.app;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DiagnosticFileTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void savesExactUtf8AndPreservesExistingReport() throws Exception {
        String report = "Telemetria\nProteção · coração → 82%";
        File saved = DiagnosticFile.save(folder.getRoot(), "123", report);
        assertThrows(IOException.class, () -> DiagnosticFile.save(folder.getRoot(), "123", "outro"));
        assertArrayEquals(report.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(saved.toPath()));
        assertEquals(1, java.util.Objects.requireNonNull(folder.getRoot().list()).length);
    }

    @Test public void rejectsBlankBeforeCreatingFile() {
        assertThrows(IOException.class, () -> DiagnosticFile.save(folder.getRoot(), "123", " \n"));
        assertEquals(0, java.util.Objects.requireNonNull(folder.getRoot().list()).length);
    }

    @Test public void detectsEmptyAndSameLengthCorruption() throws Exception {
        File file = folder.newFile();
        byte[] data = {1, 2};
        assertThrows(IOException.class, () -> DiagnosticFile.verify(file, data));
        Files.write(file.toPath(), new byte[]{2, 1});
        assertThrows(IOException.class, () -> DiagnosticFile.verify(file, data));
    }
}
