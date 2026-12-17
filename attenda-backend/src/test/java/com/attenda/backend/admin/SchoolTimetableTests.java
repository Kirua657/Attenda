package com.attenda.backend.admin;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SchoolTimetableTests {
    @Test void handoutAndDetailedSheetPreserveHolidaysAndDrafts(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var first=LocalDate.of(2026,12,1);
        var sample=new HashMap<String,Object>();
        sample.put("name","S3A1");
        sample.put("group",Map.of("academicYear",2026,"departmentName","情報エキスパート学科","grade",3));
        sample.put("periods",List.of(new MonthlyController.Period(1,LocalTime.of(9,15),LocalTime.of(10,45))));
        sample.put("courses",List.of(Map.of("courseId","1","subjectName","卒業研究")));
        sample.put("rooms",List.of(Map.of("roomId","1","name","本館503")));
        sample.put("teachers",List.of(Map.of("teacherId","1","name","担当教員")));
        sample.put("draft",new MonthlyController.Draft(1,List.of(new MonthlyController.Slot(first,1,"1","1","1",false))));
        sample.put("lessons",List.of(
            Map.of("date",first,"period",2,"subjectName","ソフトウェアテストとデプロイメント","teacher","講師","start","11:00","finish","12:30","room","本館503"),
            Map.of("date",first,"subjectName","実践システム開発演習","teacher","講師","start","13:30","finish","15:00","online",true)));
        sample.put("events",List.of(Map.of("startsOn",first.plusDays(18),"endsOn",first.plusMonths(1),"eventName","冬期休暇","noClasses",true)));
        var files=new HashMap<String,String>();
        var path=java.nio.file.Files.write(dir.resolve("schedule.xlsx"),MonthlyWorkbook.write(first,sample));
        try(var zip=new ZipFile(path.toFile())){
            for(var entry:Collections.list(zip.entries())){
                try(var input=zip.getInputStream(entry)){
                    files.put(entry.getName(),new String(input.readAllBytes(),StandardCharsets.UTF_8));
                }
            }
        }
        var xml=javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder();
        var strings=xml.parse(new org.xml.sax.InputSource(new StringReader(files.get("xl/sharedStrings.xml")))).getDocumentElement().getTextContent();
        for(String text:List.of("昼休み","担当講師","下書き 卒業研究","本館503","冬期休暇","臨時","実践システム開発演習","S3A1"))
            assertTrue(strings.contains(text),text);
        var texts=xml.parse(new org.xml.sax.InputSource(new StringReader(files.get("xl/sharedStrings.xml")))).getElementsByTagName("si");
        var cells=xml.parse(new org.xml.sax.InputSource(new StringReader(files.get("xl/worksheets/sheet1.xml")))).getElementsByTagName("c");
        var values=new HashMap<String,String>();
        for(int i=0;i<cells.getLength();i++){
            var cell=(org.w3c.dom.Element)cells.item(i);
            if("s".equals(cell.getAttribute("t")))
                values.put(cell.getAttribute("r"),texts.item(Integer.parseInt(cell.getTextContent())).getTextContent());
        }
        assertEquals("下書き 卒業研究",values.get("C4"));
        assertEquals("ソフトウェアテストとデプロイメント",values.get("E4"));
        assertFalse(values.values().stream().anyMatch(v->v.matches("科目[0-9]+")));
        var workbook=xml.parse(new org.xml.sax.InputSource(new StringReader(files.get("xl/workbook.xml"))));
        assertEquals("学校様式",workbook.getElementsByTagName("sheet").item(0).getAttributes().getNamedItem("name").getNodeValue());
        assertTrue(files.get("xl/worksheets/sheet1.xml").contains("C22:K22"));
        assertTrue(files.containsKey("xl/worksheets/sheet2.xml"));
    }
}
