package com.bydmax.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

final class DiagnosticFile {
    static File save(File folder, String stamp, String report) throws IOException {
        if (report == null || report.trim().isEmpty()) throw new IOException("Relatório vazio");
        if (folder == null) throw new IOException("Pasta indisponível");
        Files.createDirectories(folder.toPath());
        byte[] data = report.getBytes(StandardCharsets.UTF_8);
        File temp = File.createTempFile("diagnostico-", ".tmp", folder);
        try {
            try (FileOutputStream stream = new FileOutputStream(temp)) {
                stream.write(data);
                stream.getFD().sync();
            }
            verify(temp, data);
            File output = new File(folder, "bydmax-diagnostico-" + stamp + ".txt");
            Files.move(temp.toPath(), output.toPath());
            verify(output, data);
            return output;
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    static void verify(File file, byte[] expected) throws IOException {
        if (file.length() != expected.length || !Arrays.equals(expected, Files.readAllBytes(file.toPath())))
            throw new IOException("O arquivo salvo difere do relatório");
    }
}
