package com.attenda.backend.admin;

import java.time.LocalDate;
import java.util.*;
import org.dhatim.fastexcel.*;

/** Class handout. Keep the complete timing and temporary periods on the detail tab. */
final class SchoolTimetable {
    private SchoolTimetable() {}
    private record Entry(String subject, String place, String teacher, String prefix) {}
    private static final int[] COL = {2,4,7,9};

    private static void span(Worksheet sheet,int row,int from,int to,String value) {
        sheet.range(row,from,row,to).merge();
        sheet.value(row,from,value);
    }

    private static String lookup(List<Map<String,Object>> source, String key, String id, String field) {
        return source.stream().filter(r->Objects.equals(r.get(key),id))
            .map(r->Objects.toString(r.get(field),"未設定")).findFirst().orElse("未設定");
    }

    @SuppressWarnings("unchecked")
    static void write(Workbook book, LocalDate first, Map<String,Object> data) {
        var sheet=book.newWorksheet("学校様式");
        var group=(Map<String,Object>)data.get("group");
        var draft=(MonthlyController.Draft)data.get("draft");
        var periods=(List<MonthlyController.Period>)data.get("periods");
        var entries=new LinkedHashMap<String,List<Entry>>();
        for(var l:(List<Map<String,Object>>)data.get("lessons")){
            String prefix=Boolean.TRUE.equals(l.get("cancelled"))?"休講 ":Boolean.TRUE.equals(l.get("isMakeup"))?"補講 ":"";
            String room=Boolean.TRUE.equals(l.get("online"))?"Web":Objects.toString(l.get("room"),"未設定");
            entries.computeIfAbsent(l.get("date")+"/"+l.get("period"),k->new ArrayList<>())
                .add(new Entry(l.get("subjectName").toString(),room,Objects.toString(l.get("teacher"),"未設定"),prefix));
        }
        for(var s:draft.slots()){
            String subject=lookup((List<Map<String,Object>>)data.get("courses"),"courseId",s.courseId(),"subjectName");
            String place=s.online()?"Web":lookup((List<Map<String,Object>>)data.get("rooms"),"roomId",s.roomId(),"name");
            String teacher=lookup((List<Map<String,Object>>)data.get("teachers"),"teacherId",s.teacherId(),"name");
            entries.computeIfAbsent(s.date()+"/"+s.period(),k->new ArrayList<>()).add(new Entry(subject,place,teacher,"下書き "));
        }
        var teachers=new LinkedHashMap<String,Set<String>>();
        for(var list:entries.values())for(var e:list){
            teachers.computeIfAbsent(e.subject(),k->new LinkedHashSet<>()).add(e.teacher());
        }
        sheet.paperSize(PaperSize.A4_PAPER);
        sheet.pageOrientation("portrait");
        sheet.setFitToPage(true);
        sheet.fitToWidth((short)1);
        sheet.fitToHeight((short)1);
        int[] widths={7,6,20,11,20,11,13,20,11,20,11};
        for(int i=0;i<widths.length;i++)sheet.width(i,widths[i]);
        span(sheet,0,0,10,group.get("academicYear")+"年度　"+Objects.toString(group.get("departmentName"),"")
            +"　"+group.get("grade")+"学年　時間割");
        span(sheet,1,0,1,first.getMonthValue()+"月");
        span(sheet,1,2,5,"クラス　"+data.get("name"));
        span(sheet,1,6,8,"担任　");
        span(sheet,1,9,10,draft.slots().isEmpty()?"公開分":"下書き含む");
        sheet.value(2,0,"日付");sheet.value(2,1,"曜日");sheet.value(2,6,"昼休み\n利用教室");
        for(int i=0;i<4;i++){
            int p=i+1;
            String time=periods.stream().filter(t->t.number()==p).map(t->t.start()+"～"+t.end()).findFirst().orElse("");
            sheet.value(2,COL[i],p+"限目\n"+time);
            sheet.value(2,COL[i]+1,"教室");
        }
        sheet.rowHeight(0,27);sheet.rowHeight(1,23);sheet.rowHeight(2,36);
        sheet.range(0,0,2,10).style().bold().horizontalAlignment("center").verticalAlignment("center").wrapText(true).borderStyle("thin").set();
        var events=(List<Map<String,Object>>)data.get("events");
        int row=3;
        for(var d=first;d.getMonth()==first.getMonth();d=d.plusDays(1),row++){
            sheet.value(row,0,d.getDayOfMonth()+"日");
            sheet.value(row,1,"月火水木金土日".substring(d.getDayOfWeek().getValue()-1,d.getDayOfWeek().getValue()));
            var closed=new ArrayList<String>();
            for(var event:events) if(Boolean.TRUE.equals(event.get("noClasses")) && !d.isBefore((LocalDate)event.get("startsOn"))
                    && !d.isAfter((LocalDate)event.get("endsOn"))) closed.add(event.get("eventName").toString());
            int lines=1;
            boolean occupied=false;
            for(int i=0;i<4;i++){
                var list=entries.get(d+"/"+(i+1));
                if(list==null)continue;
                occupied=true;
                var topics=new StringJoiner("\n");var rooms=new StringJoiner("\n");
                int topicLines=0;
                for(var e:list){
                    String title=e.prefix()+e.subject();
                    topics.add(title);
                    rooms.add(e.place());
                    // Reserve room for wrapped names as well as simultaneous classes.
                    int units=title.codePoints().map(cp->cp<128?1:2).sum();
                    topicLines+=Math.max(1,(units+16)/17);
                }
                sheet.value(row,COL[i],topics.toString());sheet.value(row,COL[i]+1,rooms.toString());
                lines=Math.max(lines,Math.max(list.size()*2,topicLines));
            }
            if(!occupied && !closed.isEmpty())span(sheet,row,2,10,String.join("、",closed));
            String fill=!closed.isEmpty()?"FDEDE8":d.getDayOfWeek().getValue()>5?"D9D9D9":"FFFFFF";
            sheet.rowHeight(row,Math.min(400,17*lines));
            sheet.range(row,0,row,10).style().borderStyle("thin").horizontalAlignment("center").verticalAlignment("center").wrapText(true).fillColor(fill).set();
        }
        int head=row++;
        span(sheet,head,0,1,"略称");span(sheet,head,2,5,"科目名");span(sheet,head,6,8,"使用テキスト");span(sheet,head,9,10,"担当講師");
        for(var item:teachers.entrySet()){
            span(sheet,row,0,1,item.getKey().equals("卒業研究")?"卒研":"");span(sheet,row,2,5,item.getKey());span(sheet,row,6,8,"");
            span(sheet,row,9,10,String.join("、",item.getValue()));
            sheet.rowHeight(row++,32);
        }
        sheet.range(head,0,row-1,10).style().wrapText(true).verticalAlignment("center").borderStyle("thin").set();
        sheet.range(head,0,head,10).style().bold().set();
        var agenda=new StringJoiner("\n");
        for(var e:events)agenda.add(e.get("startsOn")+" ～ "+e.get("endsOn")+"　"+e.get("eventName"));
        boolean extra=entries.keySet().stream().anyMatch(k->!k.matches(".*/[1-4]"));
        span(sheet,row,0,5,"行事予定\n"+agenda);
        span(sheet,row,6,10,"お知らせ\n"+(extra?"臨時・枠外の授業があります。":"")+"個別の授業時刻は「月間時間割」を参照してください。");
        sheet.range(row,0,row,10).style().fillColor("D7F8F7").wrapText(true).verticalAlignment("top").borderStyle("thin").set();
        sheet.rowHeight(row,Math.min(400,Math.max(58,20+events.size()*22)));
    }
}
