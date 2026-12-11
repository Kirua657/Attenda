package com.attenda.backend.attendance;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.nio.file.*;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RegisterExportTests {
    @Test void escapeCsvAndPreserveLeadingZeros() {
        byte[] csv = RegisterExport.csv(List.<String[]>of(new String[]{"00123", " =1+1", "A,\"B\""}));
        assertEquals("\uFEFF\"00123\",\"' =1+1\",\"A,\"\"B\"\"\"\r\n", new String(csv, StandardCharsets.UTF_8));
    }

    @Test void workbookUsesTextCellsAndIncludesEveryRow(@TempDir Path dir) throws IOException {
        var rows = new ArrayList<String[]>();
        rows.add(new String[]{"授業日","時限","授業コード","科目","学籍番号","氏名"});
        for (int i=0; i<201; i++) rows.add(new String[]{"2026-12-08","1","C1","科目","00123","=1+1"});
        var files = new HashMap<String,String>();
        Path workbook = Files.write(dir.resolve("register.xlsx"), RegisterExport.workbook(rows));
        try (var zip = new ZipFile(workbook.toFile())) {
            for (String name : List.of("xl/worksheets/sheet1.xml", "xl/sharedStrings.xml")) {
                try (var input = zip.getInputStream(zip.getEntry(name))) {
                    files.put(name, new String(input.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        String xml = files.get("xl/worksheets/sheet1.xml");
        assertTrue(xml.contains("A3:M204"));
        assertFalse(xml.contains("<f>"));
        String strings = files.get("xl/sharedStrings.xml");
        assertTrue(strings.contains(">00123<"));
        assertTrue(strings.contains(">=1+1<"));
    }
}
