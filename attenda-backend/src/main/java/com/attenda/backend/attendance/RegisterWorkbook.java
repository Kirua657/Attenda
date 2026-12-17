package com.attenda.backend.attendance;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.dhatim.fastexcel.*;
import com.attenda.backend.common.ApiException;

/** Read-only snapshots of the attendance register. No Excel formulas or external links. */
final class RegisterWorkbook {
    private static final String NAVY="17354C", TEAL="086C70", STRIPE="F2F6F8", GRAY="E8EDF1",
        GREEN="DDF3E8", RED="FCE0E0", YELLOW="FFF1C9", BLUE="DCEEFF";
    private static final int BLOCK=12;
    private static final ZoneId JST=ZoneId.of("Asia/Tokyo");
    private final Workbook book;
    private final ReportingService reports;
    private final String range;

    private RegisterWorkbook(Workbook book, ReportingService reports, LocalDate from, LocalDate until) {
        this.book=book;
        this.reports=reports;
        range=from==null && until==null ? "全期間" : Objects.toString(from,"開始日指定なし")+" ～ "+Objects.toString(until,"終了日指定なし");
        book.setGlobalDefaultFont("メイリオ",10);
    }

    static byte[] create(List<Map<String,Object>> rows, boolean single, ReportingService reports,
                         LocalDate from, LocalDate until) throws IOException {
        var out=new ByteArrayOutputStream();
        try (var book=new Workbook(out,"Attenda","1.0")) {
            var writer=new RegisterWorkbook(book,reports,from,until);
            if (single) writer.lesson(rows);
            else writer.periodReport(rows);
        }
        return out.toByteArray();
    }

    static String period(Map<String,Object> row) {
        return row.get("periodNo")==null ? "臨時" : row.get("periodNo")+"限";
    }

    private static String subject(Map<String,Object> row) {
        return row.get("subjectName")+"　（"+row.get("courseCode")+"）";
    }

    private static String state(Map<String,Object> row) {
        if ("CANCELLED".equals(row.get("executionStatus"))) return "休講";
        return switch (row.get("attendanceState").toString()) {
            case "FINALIZED" -> "確定済み";
            case "NOT_STARTED" -> "未開始";
            default -> "暫定";
        };
    }

    private static String label(Map<String,Object> row) {
        String status=RegisterExport.status(row);
        if (!status.equals("出席")) return status;
        boolean late=Boolean.TRUE.equals(row.get("isLate")), early=Boolean.TRUE.equals(row.get("isEarlyLeave"));
        return late ? (early ? "遅刻・早退" : "遅刻") : early ? "早退" : status;
    }

    private static String fill(String label) {
        return switch (label) {
            case "出席" -> GREEN;
            case "欠課" -> RED;
            case "遅刻","早退","遅刻・早退" -> YELLOW;
            case "公認欠席","特別欠席" -> BLUE;
            default -> GRAY;
        };
    }

    private static String symbol(String label) {
        return switch (label) {
            case "出席" -> "○";
            case "欠課" -> "×";
            case "遅刻" -> "遅";
            case "早退" -> "早";
            case "遅刻・早退" -> "遅早";
            case "公認欠席" -> "公";
            case "特別欠席" -> "特";
            case "未登録" -> "未";
            case "教員確認中" -> "確";
            case "休講" -> "休";
            default -> "－";
        };
    }

    private Worksheet sheet(String name, int freeze, int header, int... widths) {
        var s=book.newWorksheet(name);
        setup(s,freeze,header,widths);
        return s;
    }

    private static void setup(Worksheet s,int freeze,int header,int... widths) {
        s.hideGridLines();
        s.pageOrientation("landscape");
        s.paperSize(PaperSize.A4_PAPER);
        s.setFitToPage(true);
        s.fitToWidth((short)1);
        s.fitToHeight((short)0);
        s.leftMargin(.25f); s.rightMargin(.25f);
        s.topMargin(.35f); s.bottomMargin(.35f);
        s.repeatRows(0,header);
        s.freezePane(freeze,header+1);
        for (int c=0;c<widths.length;c++) s.width(c,widths[c]);
    }

    private static void band(Worksheet s,int row,int last,String text) {
        boolean title=row==0;
        s.range(row,0,row,last).merge();
        s.value(row,0,"  "+text);
        var style=s.range(row,0,row,last).style().verticalAlignment("center").wrapText(true)
            .fillColor(title?NAVY:STRIPE).fontColor(title?"FFFFFF":NAVY).fontSize(title?14:10);
        if (title) style.bold();
        style.set();
        s.rowHeight(row,(title?30:21)*Math.max(1,Math.ceil(text.length()/(title?53.0:70))));
    }

    private static void header(Worksheet s,int row,int count,String... labels) {
        for (int i=0;i<labels.length;i++) s.value(row,i,labels[i]);
        s.range(row,0,row,labels.length-1).style().fillColor(TEAL).fontColor("FFFFFF").bold()
            .verticalAlignment("center").horizontalAlignment("center").wrapText(true).set();
        s.rowHeight(row,32);
        if(count>0) s.setAutoFilter(row,0,row+count,labels.length-1);
    }

    private static void line(Worksheet s,int row,int last,int height) {
        s.rowHeight(row,height);
        s.range(row,0,row,last).style().verticalAlignment("center").horizontalAlignment("center")
            .fillColor(row%2==0?"FFFFFF":STRIPE).fontColor(NAVY).set();
    }

    private static void id(Worksheet s,int row,int col,Object value) {
        s.value(row,col,Objects.toString(value,"—"));
        s.style(row,col).format("@").wrapText(true).set();
    }

    private static int personHeight(Map<String,Object> person) {
        int lines=Math.max((person.get("displayName").toString().length()+7)/8,
            (person.get("studentNo").toString().length()+11)/12);
        return Math.min(400,16*lines);
    }

    private static void student(Worksheet s,int row,Map<String,Object> person) {
        s.value(row,0,Objects.toString(person.get("className"),"—"));
        if (person.get("attendanceNo") instanceof Number no) {
            s.value(row,1,no);
            s.style(row,1).format("00").set();
        }
        id(s,row,2,person.get("studentNo"));
        s.value(row,3,person.get("displayName").toString());
        s.style(row,3).horizontalAlignment("left").bold().wrapText(true).set();
    }

    private static void stamp(Worksheet s,int row,int col,Object instant) {
        if (instant==null) return;
        s.value(row,col,OffsetDateTime.parse(instant.toString()).atZoneSameInstant(JST).toLocalDateTime());
        s.style(row,col).format("yyyy/mm/dd hh:mm:ss").set();
    }

    private static List<List<Map<String,Object>>> roster(List<Map<String,Object>> rows) {
        var students=new ArrayList<>(group(rows,"studentId").values());
        students.sort(Comparator.comparing((List<Map<String,Object>> list)->Objects.toString(list.getLast().get("className"),"〜"))
            .thenComparingInt(list->list.getLast().get("attendanceNo") instanceof Number n?n.intValue():Integer.MAX_VALUE)
            .thenComparing(list->list.getLast().get("studentNo").toString()));
        return students;
    }

    private static Map<Object,List<Map<String,Object>>> group(List<Map<String,Object>> rows,String key) {
        return rows.stream().collect(Collectors.groupingBy(r->r.get(key),LinkedHashMap::new,Collectors.toList()));
    }

    private void lesson(List<Map<String,Object>> rows) {
        var first=rows.getFirst();
        var s=sheet("授業出席簿",4,6,14,13,17,23,17,26,26,13,12);
        band(s,0,8,"授業出席簿　　"+subject(first));
        String classes=rows.stream().map(r->Objects.toString(r.get("className"),"所属未設定")).distinct().sorted().collect(Collectors.joining("・"));
        s.value(1,0,(LocalDate)first.get("lessonDate"));
        s.style(1,0).format("yyyy/mm/dd").set();
        s.value(1,1,period(first));
        s.range(1,2,1,6).merge();
        s.value(1,2,classes);
        s.value(1,7,state(first));
        s.value(1,8,rows.size());
        s.style(1,8).format("\"履修 \"0\"人\"").set();
        s.range(1,0,1,8).style().fontColor(NAVY).fillColor(STRIPE).horizontalAlignment("center")
            .verticalAlignment("center").wrapText(true).set();
        s.rowHeight(1,23*Math.ceil(classes.length()/40.0));
        var counts=new LinkedHashMap<String,Integer>();
        for (var r:rows) {
            counts.merge(RegisterExport.status(r),1,Integer::sum);
            if (Boolean.TRUE.equals(r.get("isLate"))) counts.merge("遅刻",1,Integer::sum);
            if (Boolean.TRUE.equals(r.get("isEarlyLeave"))) counts.merge("早退",1,Integer::sum);
        }
        String[] categories={"出席","欠課","遅刻","早退","公認欠席","特別欠席","未登録","教員確認中","未開始"};
        for (int i=0;i<categories.length;i++) {
            String k=categories[i];
            s.value(2,i,k);
            s.value(3,i,counts.getOrDefault(k,0));
            s.range(2,i,3,i).style().horizontalAlignment("center").verticalAlignment("center").fillColor(fill(k)).fontColor(NAVY).set();
            s.style(3,i).fontSize(14).bold().set();
        }
        s.rowHeight(2,22); s.rowHeight(3,25);
        band(s,4,8,"登録時点の人数。遅刻・早退は出欠区分と重複するため、各欄の合計は履修者数と一致しない場合があります。");
        s.rowHeight(5,5);
        header(s,6,rows.size(),"クラス","出席番号","学籍番号","氏名","出席区分","初回登録（日本時間）","退出（日本時間）","遅刻","早退");
        int i=7;
        for (var r:roster(rows)) {
            var p=r.getFirst();
            line(s,i,8,personHeight(p));
            student(s,i,p);
            String text=label(p);
            s.value(i,4,text);
            s.style(i,4).fillColor(fill(text)).bold().set();
            stamp(s,i,5,p.get("registeredAt"));
            stamp(s,i,6,p.get("leftAt"));
            flags(s,i,7,p);
            i++;
        }
    }

    private static void flags(Worksheet s,int row,int col,Map<String,Object> r) {
        for (String key:List.of("isLate","isEarlyLeave")) {
            if(Boolean.TRUE.equals(r.get(key))) {
                s.value(row,col,"あり");
                s.style(row,col).fillColor(YELLOW).set();
            }
            col++;
        }
    }

    private void periodReport(List<Map<String,Object>> rows) {
        var courses=group(rows,"courseId");
        String scope=range+"　｜　"+(courses.size()==1 ? subject(rows.getFirst()) : courses.size()+"科目");
        var summary=sheet("学生別出席状況",4,4,12,13,16,21,11,11,11,11,11,12,12,12,12,13);
        band(summary,0,13,"学生別出席状況　　"+scope);
        band(summary,1,13,"実施・確定済みの授業のみ集計。公認・特別欠席は対象時限から除外。遅刻・早退は出欠の内訳です。");
        band(summary,2,13,"出席率は科目ごとの換算欠課を合算して算出。対象時限がない場合は「—」。所属・番号は最終履修日時点です。");
        summary.rowHeight(3,5);
        var students=roster(rows);
        header(summary,4,students.size(),"クラス","出席番号","学籍番号","氏名","授業数","出席","欠課","遅刻","早退","公認欠席","特別欠席","対象時限","換算欠課","出席率");
        String[] keys={"finalizedPeriods","presentCount","rawAbsentCount","lateCount","earlyLeaveCount",
            "approvedAbsenceCount","specialAbsenceCount","effectivePeriods","convertedAbsentCount"};
        int i=5;
        for (var list:students) {
            var totals=new int[keys.length];
            // Conversion remainders must never carry over between courses.
            for (var course:group(list,"courseId").values()) {
                var stats=reports.registerTotals(course);
                for (int k=0;k<keys.length;k++) totals[k]+=((Number)stats.get(keys[k])).intValue();
            }
            line(summary,i,13,Math.max(18,personHeight(list.getLast())));
            student(summary,i,list.getLast());
            for(int k=0;k<keys.length;k++) summary.value(i,4+k,totals[k]);
            rate(summary,i,13,totals[7],totals[8]);
            i++;
        }
        int sheetNumber=0;
        for (var course:courses.values()) {
            var dates=group(course,"lessonId").values().stream().map(List::getFirst).toList();
            var people=roster(course);
            int blocks=(dates.size()+BLOCK-1)/BLOCK;
            if ((long)people.size()*dates.size()>150000)
                throw ApiException.bad("出席簿が大きすぎます。科目・期間を絞り込んでください。");
            var totals=people.stream().map(reports::registerTotals).toList();
            for (int block=0;block<blocks;block++) {
                var slice=dates.subList(block*BLOCK,Math.min((block+1)*BLOCK,dates.size()));
                matrix(++sheetNumber,slice,people,totals,(block+1)+" / "+blocks);
            }
        }
        details(book,rows,scope);
    }

    private static void rate(Worksheet s,int row,int col,int effective,int converted) {
        if (effective==0) s.value(row,col,"—");
        else {
            s.value(row,col,Math.max(0,effective-converted)/(double)effective);
            s.style(row,col).format("0.0%").bold().set();
        }
    }

    private void matrix(int number,List<Map<String,Object>> dates,List<List<Map<String,Object>>> people,
                        List<Map<String,Object>> totals,String page) {
        int last=6+dates.size();
        int[] widths=Arrays.copyOf(new int[]{11,9,14,18,9,9,10},last+1);
        Arrays.fill(widths,7,widths.length,Math.max(8,80/dates.size()));
        var s=sheet("科目別出席簿 "+number,4,6,widths);
        band(s,0,last,"科目別出席簿　　"+subject(dates.getFirst()));
        band(s,1,last,range+"　｜　"+dates.getFirst().get("lessonDate")+" ～ "+dates.getLast().get("lessonDate")
            +"　｜　"+page+"　｜　集計は指定期間全体の確定分。空欄は履修対象外。");
        band(s,2,last,"○ 出席　× 欠課　遅 遅刻　早 早退　遅早 両方　公 公認欠席　特 特別欠席　未 未登録　確 確認中　－ 未開始　休 休講");
        String[] fields={"クラス","番号","学籍番号","氏名","対象\n時限","換算\n欠課","出席率"};
        for(int c=0;c<fields.length;c++) {
            s.range(4,c,6,c).merge();
            s.value(4,c,fields[c]);
        }
        s.rowHeight(3,5);
        s.range(4,0,6,last).style().fillColor(TEAL).fontColor("FFFFFF").horizontalAlignment("center")
            .verticalAlignment("center").wrapText(true).set();
        s.rowHeight(4,20); s.rowHeight(5,18); s.rowHeight(6,20);
        var columns=new HashMap<Object,Integer>();
        int c=7;
        for (var d:dates) {
            columns.put(d.get("lessonId"),c);
            s.value(4,c,(LocalDate)d.get("lessonDate"));
            s.style(4,c).format("mm/dd").set();
            s.value(5,c,period(d));
            s.value(6,c,state(d).replace("確定済み","確定"));
            s.style(6,c).fontSize(9).fillColor("確定済み".equals(state(d))?"DDF3E8":GRAY).fontColor(NAVY).set();
            c++;
        }
        for (int n=0;n<people.size();n++) {
            int i=n+7;
            line(s,i,last,personHeight(people.get(n).getLast()));
            student(s,i,people.get(n).getLast());
            var result=totals.get(n);
            int effective=(int)result.get("effectivePeriods"),converted=(int)result.get("convertedAbsentCount");
            s.value(i,4,effective); s.value(i,5,converted);
            rate(s,i,6,effective,converted);
            for(var p:people.get(n)) {
                Integer col=columns.get(p.get("lessonId"));
                if(col==null) continue;
                String text=label(p);
                s.value(i,col,symbol(text));
                s.style(i,col).fillColor(fill(text)).bold().set();
            }
        }
    }

    static void details(Workbook book,List<Map<String,Object>> rows,String scope) {
        var s=book.newWorksheet("詳細記録");
        setup(s,2,2,14,8,15,21,13,15,12,8,8,22,22,12,10);
        band(s,0,12,"詳細記録　　"+scope);
        band(s,1,12,"全 "+rows.size()+" 件　｜　未開始・未確定・休講を含む履修者別の記録。時刻は日本時間。");
        header(s,2,rows.size(),RegisterExport.COLUMNS);
        int i=3;
        for(var p:rows) {
            var fields=RegisterExport.values(p);
            int lines=Math.max((fields[3].length()+9)/10,(fields[2].length()+11)/12);
            lines=Math.max(lines,(fields[5].length()+6)/7);
            lines=Math.max(lines,(fields[4].length()+10)/11);
            line(s,i,12,Math.min(400,Math.max(20,lines*16)));
            s.value(i,0,(LocalDate)p.get("lessonDate"));
            s.style(i,0).format("yyyy/mm/dd").set();
            if (p.get("periodNo") instanceof Number period) s.value(i,1,period);
            else s.value(i,1,fields[1]);
            for(int col=2;col<=6;col++) {
                if(col==4) id(s,i,col,fields[col]);
                else s.value(i,col,fields[col]);
            }
            s.range(i,2,i,3).style().wrapText(true).horizontalAlignment("left").set();
            s.style(i,5).wrapText(true).horizontalAlignment("left").set();
            s.style(i,6).fillColor(fill(label(p))).set();
            flags(s,i,7,p);
            stamp(s,i,9,p.get("registeredAt"));
            stamp(s,i,10,p.get("leftAt"));
            s.value(i,11,fields[11]);
            id(s,i,12,fields[12]);
            i++;
        }
    }
}
