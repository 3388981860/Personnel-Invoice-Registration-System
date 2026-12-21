package com.xinyu.invoice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 考勤：从钉钉拉打卡数据，算今日看板。
 *
 * 只读，不写钉钉。数据缓存到 attendance_daily 表，5 分钟内不重复拉。
 */
@Service
public class AttendanceService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int CACHE_MINUTES = 5;

    private final JdbcTemplate jdbc;
    private final DingTalkService ding;
    private final WorkdayCalendarService calendar;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8)).build();

    public AttendanceService(JdbcTemplate jdbc, DingTalkService ding,
                             WorkdayCalendarService calendar) {
        this.jdbc = jdbc;
        this.ding = ding;
        this.calendar = calendar;
    }

    /** 今日看板 */
    public Map<String, Object> today(boolean force) throws Exception {
        LocalDate date = LocalDate.now();
        // 以工作日日历为准（法定节假日也算休息）
        boolean weekend = !calendar.isWorkday(date);
        // 只有「手动刷新」或「今天还没有任何记录」才去调钉钉，其余读本地缓存省配额
        if (force || noDataToday(date)) {
            sync(date);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        java.util.Set<String> exempt = exemptIds();
        int checked = 0, late = 0, absent = 0, leave = 0;
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT * FROM attendance_daily WHERE work_date = ? ORDER BY name", date.toString())) {
            if (exempt.contains(str(r.get("dt_userid")))) {
                continue;                       // 免考勤的人不统计
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("name", r.get("name"));
            one.put("on_duty", r.get("on_duty"));
            one.put("off_duty", r.get("off_duty"));
            one.put("on_result", label(str(r.get("on_result"))));
            one.put("off_result", label(str(r.get("off_result"))));
            one.put("address", r.get("address"));
            one.put("has_leave", num(r.get("has_leave")) > 0);

            String status;
            if (num(r.get("has_leave")) > 0) {
                status = "leave";
            } else if (r.get("on_duty") == null || str(r.get("on_duty")).isEmpty()) {
                status = weekend ? "rest" : "absent";
            } else if (str(r.get("on_result")).contains("Late")) {
                status = "late";
            } else {
                status = "normal";
            }
            one.put("status", status);

            if ("leave".equals(status)) {
                leave++;
            } else if ("late".equals(status)) {
                late++;
                checked++;
            } else if ("absent".equals(status)) {
                absent++;
            } else if ("normal".equals(status)) {
                checked++;
            }
            rows.add(one);
        }

// 排序：正常 → 迟到 → 未打卡 → 请假 → 休息，同组按姓名
        rows.sort((a, b) -> {
            int oa = statusOrder(String.valueOf(a.get("status")));
            int ob = statusOrder(String.valueOf(b.get("status")));
            if (oa != ob) {
                return Integer.compare(oa, ob);
            }
            return String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name")));
        });

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", date.toString());
        out.put("weekday", "周" + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1));
        out.put("weekend", weekend);
        out.put("total", rows.size());
        out.put("checked", checked);
        out.put("late", late);
        out.put("absent", absent);
        out.put("leave", leave);
        out.put("rows", rows);
        out.put("synced_at", lastSync(date));
        return out;
    }

    // ---------------------------------------------------------------- 同步

    /** 拉某一天的打卡，写进缓存表 */
    public int sync(LocalDate date) throws Exception {
        String tok = ding.accessToken();
        List<Map<String, Object>> members = ding.directory();
        String day = date.toString();
        String now = LocalDateTime.now().format(TS);
        int ok = 0, fail = 0;

        for (Map<String, Object> m : members) {
            String dtId = str(m.get("userid"));
            String name = str(m.get("name"));
            if (dtId.isEmpty()) {
                continue;
            }
            try {
                JsonNode r = postJson("https://oapi.dingtalk.com/topapi/attendance/getupdatedata?access_token=" + tok,
                        Map.of("userid", dtId, "work_date", day), tok);
                JsonNode result = r.path("result");

                String onDuty = null, offDuty = null, onResult = "", offResult = "", address = "";
                for (JsonNode a : result.path("attendance_result_list")) {
                    String type = a.path("check_type").asText("");
                    String t = a.path("user_check_time").asText("");
                    String res = a.path("time_result").asText("");
                    String addr = a.path("user_address").asText("");
                    if ("OnDuty".equals(type) && (onDuty == null || t.compareTo(onDuty) < 0)) {
                        onDuty = t;
                        onResult = res;
                    }
                    if ("OffDuty".equals(type) && (offDuty == null || t.compareTo(offDuty) > 0)) {
                        offDuty = t;
                        offResult = res;
                    }
                    if (!addr.isEmpty() && address.isEmpty()) {
                        address = addr;
                    }
                }
                int[] kinds = approvalKinds(result.path("approve_list"));
                jdbc.update("INSERT OR REPLACE INTO attendance_daily"
                                + " (work_date, dt_userid, name, on_duty, off_duty, on_result,"
                                + "  off_result, address, has_leave, has_fix, approval_note, updated_at)"
                                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                        day, dtId, name, onDuty, offDuty, onResult, offResult, address,
                        kinds[0], kinds[1], approvalNote(result.path("approve_list")), now);
                ok++;
            } catch (Exception e) {
                fail++;
                log.debug("拉考勤失败 {}：{}", name, e.getMessage());
            }
        }
        log.info("考勤同步 {}：成功 {} 人，失败 {} 人", day, ok, fail);
        return ok;
    }

/** 拉某一个人某一天的打卡（月度同步用，外部逐个调） */
/** 免考勤的钉钉 userid 集合 */
public java.util.Set<String> exemptIds() {
    java.util.Set<String> out = new java.util.HashSet<>();
    for (Map<String, Object> r : jdbc.queryForList("SELECT dt_userid FROM attendance_exempt")) {
        out.add(str(r.get("dt_userid")));
    }
    return out;
}


    public void syncOne(LocalDate date, String dtUserId, String name) throws Exception {
        String tok = ding.accessToken();
        String day = date.toString();
        String now = LocalDateTime.now().format(TS);
        JsonNode r = postJson("https://oapi.dingtalk.com/topapi/attendance/getupdatedata?access_token=" + tok,
                Map.of("userid", dtUserId, "work_date", day), tok);
        JsonNode result = r.path("result");

        String onDuty = null, offDuty = null, onResult = "", offResult = "", address = "";
        for (JsonNode a : result.path("attendance_result_list")) {
            String type = a.path("check_type").asText("");
            String t = a.path("user_check_time").asText("");
            String res = a.path("time_result").asText("");
            String addr = a.path("user_address").asText("");
            if ("OnDuty".equals(type) && (onDuty == null || t.compareTo(onDuty) < 0)) {
                onDuty = t;
                onResult = res;
            }
            if ("OffDuty".equals(type) && (offDuty == null || t.compareTo(offDuty) > 0)) {
                offDuty = t;
                offResult = res;
            }
            if (!addr.isEmpty() && address.isEmpty()) {
                address = addr;
            }
        }
        // 打卡流水（一天可能有好几条：上班、重复打卡、下班…）
        java.util.List<Map<String, Object>> punches = new java.util.ArrayList<>();
        for (JsonNode a : result.path("attendance_result_list")) {
            Map<String, Object> p = new java.util.LinkedHashMap<>();
            String type = a.path("check_type").asText("");
            p.put("type", "OnDuty".equals(type) ? "上班" : "OffDuty".equals(type) ? "下班" : type);
            p.put("time", a.path("user_check_time").asText(""));
            p.put("result", a.path("time_result").asText(""));
            p.put("address", a.path("user_address").asText(""));
            p.put("base", a.path("base_check_time").asText(""));
            punches.add(p);
        }
        punches.sort(java.util.Comparator.comparing(x -> str(x.get("time"))));
        String punchesJson;
        try {
            punchesJson = json.writeValueAsString(punches);
        } catch (Exception e) {
            punchesJson = "[]";
        }

        int[] kinds = approvalKinds(result.path("approve_list"));
        jdbc.update("INSERT OR REPLACE INTO attendance_daily"
                        + " (work_date, dt_userid, name, on_duty, off_duty, on_result,"
                        + "  off_result, address, has_leave, has_fix, approval_note, punches, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                day, dtUserId, name, onDuty, offDuty, onResult, offResult, address,
                kinds[0], kinds[1], approvalNote(result.path("approve_list")), punchesJson, now);
    }

    /**
     * 把某段时间的请假记录同步进 attendance_daily。
     *
     * 走钉钉的「请假状态」接口，不依赖审批流是谁审的：
     * 只要这段时间里请过假，对应日期就标成 has_leave=1，审批说明写「请假」。
     *
     * @return {leaves: 请假条数, marked: 标记的天数}
     */
    public Map<String, Object> syncLeave(LocalDate from, LocalDate to) {
        java.util.List<Map<String, Object>> members = ding.directory();
        java.util.List<String> ids = new java.util.ArrayList<>();
        Map<String, String> idName = new java.util.HashMap<>();
        java.util.Set<String> exempt = exemptIds();
        for (Map<String, Object> m : members) {
            String id = str(m.get("userid"));
            if (id.isEmpty() || exempt.contains(id)) {
                continue;
            }
            ids.add(id);
            idName.put(id, str(m.get("name")));
        }

        long fromMs = from.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        long toMs = to.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();

        java.util.List<Map<String, Object>> leaves = new java.util.ArrayList<>();
        for (int i = 0; i < ids.size(); i += 100) {
            java.util.List<String> part = ids.subList(i, Math.min(i + 100, ids.size()));
            leaves.addAll(ding.leaveStatus(part, fromMs, toMs));
        }

        int marked = 0;
        String now = LocalDateTime.now().format(TS);
        for (Map<String, Object> l : leaves) {
            String uid = str(l.get("userid"));
            long s0 = ((Number) l.get("startMs")).longValue();
            long e0 = ((Number) l.get("endMs")).longValue();
            LocalDate d0 = java.time.Instant.ofEpochMilli(s0)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate();
            LocalDate d1 = java.time.Instant.ofEpochMilli(Math.max(s0, e0 - 1))
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate();
            for (LocalDate d = d0; !d.isAfter(d1); d = d.plusDays(1)) {
                int n = jdbc.update("UPDATE attendance_daily SET has_leave = 1, approval_note = ?, updated_at = ?"
                                + " WHERE work_date = ? AND dt_userid = ?",
                        "请假", now, d.toString(), uid);
                marked += n;
            }
        }

        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("leaves", leaves.size());
        out.put("marked", marked);
        return out;
    }

    /** 今天一条记录都没有（第一次打开页面时才为 true） */
    private boolean noDataToday(LocalDate date) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_daily WHERE work_date = ?", Integer.class, date.toString());
        return n == null || n == 0;
    }

    private boolean stale(LocalDate date) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT MAX(updated_at) AS t FROM attendance_daily WHERE work_date = ?", date.toString());
        if (rows.isEmpty() || rows.get(0).get("t") == null) {
            return true;
        }
        String t = str(rows.get(0).get("t"));
        try {
            LocalDateTime last = LocalDateTime.parse(t, TS);
            return last.plusMinutes(CACHE_MINUTES).isBefore(LocalDateTime.now());
        } catch (Exception e) {
            return true;
        }
    }

    private String lastSync(LocalDate date) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT MAX(updated_at) AS t FROM attendance_daily WHERE work_date = ?", date.toString());
        return rows.isEmpty() ? "" : str(rows.get(0).get("t"));
    }

    private JsonNode postJson(String url, Object body, String tok) throws Exception {
        String payload = json.writeValueAsString(body);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return json.readTree(resp.body());
    }

    /** 钉钉的状态值换成中文 */
    private static String label(String v) {
        if (v == null || v.isEmpty()) {
            return "";
        }
        return switch (v) {
            case "Normal" -> "正常";
            case "Late" -> "迟到";
            case "SeriousLate" -> "严重迟到";
            case "Absenteeism" -> "旷工";
            case "Early" -> "早退";
            case "Leave" -> "请假";
            case "NotSigned" -> "未打卡";
            default -> v;
        };
    }

/** 今日看板的显示顺序：正常 → 迟到 → 未打卡 → 请假 → 休息 */
    private static int statusOrder(String status) {
        return switch (status) {
            case "normal" -> 0;
            case "late" -> 1;
            case "absent" -> 2;
            case "leave" -> 3;
            case "rest" -> 4;
            default -> 5;
        };
    }

/** 审批类型：1 请假 / 2 出差 / 3 外出 / 4 补卡 / 5 加班 */
    private static int bizType(JsonNode a) {
        return a.path("biz_type").asInt(0);
    }

    /** 从审批列表里判断有没有请假、有没有补卡（biz_type 缺失时按审批名称兜底） */
    private static int[] approvalKinds(JsonNode list) {
        int leave = 0, fix = 0;
        for (JsonNode a : list) {
            int t = bizType(a);
            String tag = a.path("tag_name").asText("");
            if (t == 1 || tag.contains("请假") || tag.contains("调休")) {
                leave = 1;
            }
            if (t == 4 || tag.contains("补卡")) {
                fix = 1;
            }
        }
        return new int[]{leave, fix};
    }

    /** 审批名称，多个用顿号连起来 */
    private static String approvalNote(JsonNode list) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode a : list) {
            String tag = a.path("tag_name").asText("");
            if (tag.isEmpty()) continue;
            if (sb.length() > 0) sb.append("、");
            sb.append(tag);
        }
        return sb.toString();
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
