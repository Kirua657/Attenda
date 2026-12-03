package com.attenda.backend.common;

import java.sql.*;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

public final class Rows {
    private Rows() {}
    public static Map<String,Object> map(ResultSet rs) throws SQLException {
        Map<String,Object> out=new LinkedHashMap<>();ResultSetMetaData md=rs.getMetaData();
        for(int i=1;i<=md.getColumnCount();i++){
            String key=Input.camel(md.getColumnLabel(i));Object v=rs.getObject(i);
            if(v instanceof Timestamp t)v=t.toInstant().atOffset(ZoneOffset.UTC);
            else if(v instanceof java.sql.Date d)v=d.toLocalDate();else if(v instanceof Time t)v=t.toLocalTime();
            if(v!=null && (key.endsWith("Id") || key.equals("id")))v=v.toString();
            out.put(key,v);
        }return out;
    }
    public static List<Map<String,Object>> query(JdbcTemplate jdbc,String sql,Object...args){return jdbc.query(sql,(rs,n)->map(rs),args);}
    public static Map<String,Object> one(JdbcTemplate jdbc,String sql,Object...args){return query(jdbc,sql,args).stream().findFirst().orElseThrow(ApiException::missing);}
}
