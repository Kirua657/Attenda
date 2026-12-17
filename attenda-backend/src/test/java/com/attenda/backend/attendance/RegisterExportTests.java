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
        var rows = new ArrayList<Map<String,Object>>();
        for (int i=0; i<201; i++) rows.add(Map.of("lessonDate", java.time.LocalDate.of(2026,12,8),
            "periodNo",1,"courseCode","C1","subjectName","科目","studentNo","00123","displayName","=1+1",
            "lessonId","1","statusCode","PRESENT","attendanceState","FINALIZED","executionStatus","HELD"));
        var files = new HashMap<String,String>();
        Path workbook = dir.resolve("register.xlsx");
        try (var out=Files.newOutputStream(workbook); var book=new org.dhatim.fastexcel.Workbook(out,"Attenda","1.0")) {
            RegisterWorkbook.details(book,rows,"全期間");
        }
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
    @Test void periodKeepsIdentifiersAndSplitsSameDayPeriods(@TempDir Path dir) throws Exception {
        var rows = new ArrayList<Map<String,Object>>();
        for(int period=1;period<=2;period++) {
            var row=new HashMap<String,Object>();
            row.put("courseId","12"); row.put("lessonId",String.valueOf(period));
            row.put("studentId","5"); row.put("studentNo","001234"); row.put("displayName","山田 花子");
            row.put("lessonDate",java.time.LocalDate.of(2026,12,1)); row.put("periodNo",period);
            row.put("courseCode","C1"); row.put("subjectName","数学");
            row.put("executionStatus","HELD"); row.put("attendanceState","FINALIZED");
            row.put("statusCode",period==1?"PRESENT":"ABSENT");
            rows.add(row);
        }
        var reports=org.mockito.Mockito.mock(ReportingService.class);
        org.mockito.Mockito.when(reports.registerTotals(rows)).thenReturn(Map.of(
            "finalizedPeriods",2,"presentCount",1,"rawAbsentCount",1,"lateCount",0,"earlyLeaveCount",0,
            "approvedAbsenceCount",0,"specialAbsenceCount",0,"effectivePeriods",2,"convertedAbsentCount",1));
        var file=Files.write(dir.resolve("period.xlsx"),RegisterWorkbook.create(rows,false,reports,null,null));
        try(var zip=new ZipFile(file.toFile())) {
            var xmlReader=javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder();
            var cells=xmlReader.parse(zip.getInputStream(zip.getEntry("xl/sharedStrings.xml"))).getElementsByTagName("t");
            var values=new HashSet<String>();
            for(int i=0;i<cells.getLength();i++) values.add(cells.item(i).getTextContent());
            assertTrue(values.containsAll(List.of("001234","1限","2限","○","×")));
            for(int i=1;i<=3;i++) {
                String xml=new String(zip.getInputStream(zip.getEntry("xl/worksheets/sheet"+i+".xml")).readAllBytes(),StandardCharsets.UTF_8);
                assertTrue(xml.contains("fitToWidth=\"1\"") && xml.contains("fitToHeight=\"0\""));
                assertTrue(xml.contains("paperSize=\"9\""));
            }
        }
    }
}
