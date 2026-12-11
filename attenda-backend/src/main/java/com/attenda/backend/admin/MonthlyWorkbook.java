package com.attenda.backend.admin;

import java.io.*;
import java.time.LocalDate;
import java.util.*;
import org.dhatim.fastexcel.Workbook;

final class MonthlyWorkbook {
    private MonthlyWorkbook() {}
    private static String name(List<Map<String,Object>> rows,String idKey,String id,String field) {
        return rows.stream().filter(r->Objects.equals(r.get(idKey),id)).map(r->r.get(field).toString()).findFirst().orElse("未設定");
    }
    @SuppressWarnings("unchecked")
    static byte[] write(LocalDate first, Map<String,Object> data) throws IOException {
        var periods=(List<MonthlyController.Period>) data.get("periods");
        var draft=(MonthlyController.Draft)data.get("draft");
        var courses=(List<Map<String,Object>>)data.get("courses");
        var rooms=(List<Map<String,Object>>)data.get("rooms");
        var teachers=(List<Map<String,Object>>)data.get("teachers");
        var cells=new LinkedHashMap<String,String>();
        for(var row:(List<Map<String,Object>>)data.get("lessons")){
            var place=Boolean.TRUE.equals(row.get("online"))?"Web":Objects.toString(row.get("room"),"未設定");
            String text=(Boolean.TRUE.equals(row.get("cancelled"))?"【休講】":Boolean.TRUE.equals(row.get("isMakeup"))?"【補講】":"")
                +row.get("subjectName")+"　"+place+"　"+row.get("teacher")+" "+row.get("start")+"–"+row.get("finish");
            cells.merge(row.get("date")+"/"+row.get("period"),text,(a,b)->a+"\n"+b);
        }
        for(var slot:draft.slots()){
            String text="【下書き】"+name(courses,"courseId",slot.courseId(),"subjectName")+"　"
                +(slot.online()?"Web":name(rooms,"roomId",slot.roomId(),"name"))+"　"
                +name(teachers,"teacherId",slot.teacherId(),"name");
            cells.merge(slot.date()+"/"+slot.period(),text,(a,b)->a+"\n"+b);
        }
        var out=new ByteArrayOutputStream();
        try(var book=new Workbook(out,"Attenda","1.0")){
            SchoolTimetable.write(book,first,data);
            var sheet=book.newWorksheet("月間時間割");
            var keys=new ArrayList<String>();
            sheet.width(0,16);
            sheet.value(0,0,first.getYear()+"年"+first.getMonthValue()+"月");
            sheet.value(0,1,data.get("name")+"　"+(draft.slots().isEmpty()?"公開分":"下書き含む"));
            sheet.value(1,0,"日付");
            for(var p:periods){
                keys.add(String.valueOf(p.number()));
                sheet.value(1,keys.size(),p.number()+"限　"+p.start()+"–"+p.end());
            }
            if(cells.keySet().stream().anyMatch(k->k.endsWith("/null"))){
                keys.add("null");
                sheet.value(1,keys.size(),"臨時");
            }
            for(int i=1;i<=keys.size();i++) sheet.width(i,34);
            sheet.range(0,0,0,Math.max(1,keys.size())).style().bold().fontColor("FFFFFF").fillColor("17354C").set();
            sheet.range(1,0,1,keys.size()).style().bold().fillColor("D6EBEF").set();
            for(var d=first;d.getMonth()==first.getMonth();d=d.plusDays(1)){
                int row=d.getDayOfMonth()+1;
                sheet.value(row,0,d.getDayOfMonth()+"日（"+"月火水木金土日".charAt(d.getDayOfWeek().getValue()-1)+"）");
                int lines=1;
                for(int i=0;i<keys.size();i++){
                    var text=cells.get(d+"/"+keys.get(i));
                    if(text==null)continue;
                    lines=Math.max(lines,(int)text.lines().count());
                    sheet.value(row,i+1,text);
                }
                sheet.rowHeight(row,Math.min(400,45*lines));
                sheet.range(row,0,row,keys.size()).style().wrapText(true).fillColor(d.getDayOfWeek().getValue()>5?"E8EDF3":row%2==0?"F5FAFA":"FFFFFF").set();
            }
        }
        return out.toByteArray();
    }
}
