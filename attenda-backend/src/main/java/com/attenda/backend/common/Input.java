package com.attenda.backend.common;

import java.time.*;
import java.util.*;

/** Request fields are explicitly allow-listed; database identifiers never come from a request. */
public final class Input {
    private Input() {}
    public static void fields(Map<String,Object> body,String... allowed) {
        Set<String> names=Set.of(allowed);
        if(body==null || body.keySet().stream().anyMatch(k->!names.contains(k))) throw ApiException.bad("入力項目を確認してください。");
    }
    public static String text(Map<String,Object> b,String k,int max,boolean required) {
        Object v=b.get(k);
        if(v==null) { if(required)throw ApiException.bad(k+"は必須です。");return null; }
        if(!(v instanceof String s) || s.trim().length()>max || (required&&s.isBlank()))throw ApiException.bad(k+"を確認してください。");
        return ((String)v).trim();
    }
    public static Integer integer(Map<String,Object> b,String k,boolean required) {
        Object v=b.get(k);if(v==null){if(required)throw ApiException.bad(k+"は必須です。");return null;}
        if(!(v instanceof Number n) || n.doubleValue()!=n.longValue() || n.longValue()>Integer.MAX_VALUE || n.longValue()<Integer.MIN_VALUE)throw ApiException.bad(k+"は整数で入力してください。");
        return ((Number)v).intValue();
    }
    public static Boolean bool(Map<String,Object> b,String k,boolean required) {
        Object v=b.get(k);if(v==null){if(required)throw ApiException.bad(k+"は必須です。");return null;}
        if(!(v instanceof Boolean))throw ApiException.bad(k+"は真偽値で指定してください。");return (Boolean)v;
    }
    public static OffsetDateTime time(Map<String,Object> b,String k,boolean required) {
        String s=text(b,k,50,required);if(s==null)return null;
        try{return OffsetDateTime.parse(s);}catch(DateTimeException e){throw ApiException.bad(k+"は時差付き日時で指定してください。");}
    }
    public static LocalDate day(String s) {try{return LocalDate.parse(s);}catch(DateTimeException e){throw ApiException.bad("日付を確認してください。");}}
    public static long id(Object v) {
        if(!(v instanceof String s)||!s.matches("[1-9][0-9]{0,18}"))throw ApiException.bad("IDを確認してください。");
        try{return Long.parseLong((String)v);}catch(NumberFormatException e){throw ApiException.bad("IDを確認してください。");}
    }
    public static String snake(String s){return s.replaceAll("([a-z0-9])([A-Z])","$1_$2").toLowerCase(Locale.ROOT);}
    public static String camel(String s){StringBuilder b=new StringBuilder();boolean upper=false;for(char c:s.toCharArray()){if(c=='_'){upper=true;continue;}b.append(upper?Character.toUpperCase(c):c);upper=false;}return b.toString();}
}
