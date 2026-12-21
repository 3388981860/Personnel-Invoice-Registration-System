package com.xinyu.invoice.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.xinyu.invoice.common.ApiException;
import com.xinyu.invoice.service.AttendanceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 考勤看板（只看，不改钉钉数据） */
@RestController
public class AttendanceController extends BaseController {

    private final com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();

    private final AttendanceService attendance;

    private final com.xinyu.invoice.service.AttendanceMonthService monthService;
    private final com.xinyu.invoice.service.WorkdayCalendarService calendar;
    private final com.xinyu.invoice.service.AttendanceReminderService reminder;
    private final com.xinyu.invoice.service.DingTalkService ding;

    public AttendanceController(AttendanceService attendance,
                                com.xinyu.invoice.service.AttendanceMonthService monthService,
                                com.xinyu.invoice.service.WorkdayCalendarService calendar,
                                com.xinyu.invoice.service.AttendanceReminderService reminder,
                                com.xinyu.invoice.service.DingTalkService ding) {
        this.attendance = attendance;
        this.monthService = monthService;
        this.reminder = reminder;
        this.calendar = calendar;
        this.ding = ding;
    }

    /** 今日看板 */
    @GetMapping("/api/attendance/today")
    public Map<String, Object> today(@RequestParam(required = false, defaultValue = "false") boolean force,
                                     HttpServletRequest req) {
        requirePerm(req, "attendance");
        try {
            Map<String, Object> out = new LinkedHashMap<>(attendance.today(force));
            out.put("ok", true);
            return out;
        } catch (Exception e) {
            throw new ApiException("读取考勤失败：" + e.getMessage(), 500);
        }
    }

    /** 免考勤人员列表 + 通讯录全员（前端做勾选） */
    @GetMapping("/api/attendance/exempt")
    public Map<String, Object> exempt(HttpServletRequest req) {
        requirePerm(req, "attendance");
        java.util.Set<String> ids = attendance.exemptIds();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("exempt", ids);
        java.util.List<Map<String, Object>> members = new java.util.ArrayList<>();
        try {
            for (Map<String, Object> m : ding.directory()) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("userid", m.get("userid"));
                one.put("name", m.get("name"));
                one.put("mobile", m.get("mobile"));
                one.put("exempt", ids.contains(String.valueOf(m.get("userid"))));
                members.add(one);
            }
        } catch (Exception e) {
            out.put("error", e.getMessage());
        }
        out.put("members", members);
        return out;
    }

    /** 设置某个人是否免考勤 */
    @PostMapping("/api/attendance/exempt/set")
    public Map<String, Object> setExempt(@org.springframework.web.bind.annotation.RequestBody
                                         Map<String, Object> body, HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "attendance");
        String dtId = body.get("userid") == null ? "" : String.valueOf(body.get("userid"));
        String name = body.get("name") == null ? "" : String.valueOf(body.get("name"));
        boolean on = Boolean.parseBoolean(String.valueOf(body.get("exempt")));
        if (dtId.isBlank()) {
            throw new ApiException("缺少 userid");
        }
        if (on) {
            jdbc.update("INSERT OR REPLACE INTO attendance_exempt"
                            + " (dt_userid, name, note, created_at) VALUES (?,?,?,?)",
                    dtId, name, "", java.time.LocalDateTime.now().format(
                            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        } else {
            jdbc.update("DELETE FROM attendance_exempt WHERE dt_userid = ?", dtId);
        }
        return Map.of("ok", true);
    }

    /** 某月的日历（标了节假日/调休的） */
    @GetMapping("/api/attendance/calendar")
    public Map<String, Object> calendar(@RequestParam(required = false) String month,
                                        HttpServletRequest req) {
        requirePerm(req, "attendance");
        java.time.YearMonth m;
        try {
            m = java.time.YearMonth.parse(month == null || month.isBlank()
                    ? java.time.YearMonth.now().toString() : month);
        } catch (Exception e) {
            m = java.time.YearMonth.now();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("month", m.toString());
        out.put("days", calendar.monthCalendar(m));
        return out;
    }

    /** 手动标某天：kind=holiday 休息 / workday 上班 / 空 取消标记 */
    @PostMapping("/api/attendance/calendar/set")
    public Map<String, Object> setDay(@org.springframework.web.bind.annotation.RequestBody
                                      Map<String, Object> body, HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "attendance");
        String date = body.get("date") == null ? "" : String.valueOf(body.get("date"));
        String kind = body.get("kind") == null ? "" : String.valueOf(body.get("kind"));
        String name = body.get("name") == null ? "" : String.valueOf(body.get("name"));
        if (date.isBlank()) {
            throw new ApiException("缺少日期");
        }
        calendar.setDay(java.time.LocalDate.parse(date), kind, name);
        writer(u, "考勤日历", date + " → " + (kind.isBlank() ? "取消标记" : kind + " " + name));
        return Map.of("ok", true);
    }

    /** 从公开接口同步某年法定节假日 */
    @PostMapping("/api/attendance/calendar/sync")
    public Map<String, Object> syncCalendar(@org.springframework.web.bind.annotation.RequestBody
                                            Map<String, Object> body, HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "attendance");
        int year = java.time.LocalDate.now().getYear();
        if (body.get("year") != null) {
            year = Integer.parseInt(String.valueOf(body.get("year")));
        }
        try {
            int n = calendar.syncYear(year);
            writer(u, "考勤日历", year + " 年节假日同步 " + n + " 天");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("year", year);
            out.put("count", n);
            return out;
        } catch (Exception e) {
            throw new ApiException(e.getMessage(), 500);
        }
    }

    /** 手动跑一次「今日未打卡提醒」（不用等到 18:30） */
    @PostMapping("/api/attendance/remind")
    public Map<String, Object> remind(HttpServletRequest req) {
        requirePerm(req, "attendance");
        try {
            Map<String, Object> out = new LinkedHashMap<>(reminder.run());
            out.put("ok", true);
            return out;
        } catch (Exception e) {
            throw new ApiException("提醒失败：" + e.getMessage(), 500);
        }
    }

    private void writer(Map<String, Object> u, String target, String detail) {
        try {
            jdbc.update("INSERT INTO audit_logs (user_id, username, action, target_type,"
                            + " detail, created_at) VALUES (?,?,?,?,?,?)",
                    uid(u), String.valueOf(u.get("username")), "attendance_calendar",
                    "attendance", detail, java.time.LocalDateTime.now().format(
                            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        } catch (Exception ignored) {
            // 日志失败不影响
        }
    }

    /** 月度统计 */
    @GetMapping("/api/attendance/month")
    public Map<String, Object> month(@RequestParam(required = false) String month,
                                     HttpServletRequest req) {
        requirePerm(req, "attendance");
        try {
            Map<String, Object> out = new LinkedHashMap<>(monthService.summary(month));
            out.put("ok", true);
            return out;
        } catch (Exception e) {
            throw new ApiException("统计失败：" + e.getMessage(), 500);
        }
    }

    /** 启动某月同步（后台跑） */
    @PostMapping("/api/attendance/sync-month")
    public Map<String, Object> syncMonth(@org.springframework.web.bind.annotation.RequestBody
                                         Map<String, Object> body, HttpServletRequest req) {
        requirePerm(req, "attendance");
        String month = body.get("month") == null ? "" : String.valueOf(body.get("month"));
        try {
            Map<String, Object> st = monthService.startSync(month);
            Map<String, Object> out = new LinkedHashMap<>(st);
            out.put("ok", true);
            return out;
        } catch (Exception e) {
            throw new ApiException("同步失败：" + e.getMessage(), 500);
        }
    }

    /** 补某个日期范围的打卡（含周末），给漏掉的历史数据用 */
    @PostMapping("/api/attendance/sync-days")
    public Map<String, Object> syncDays(@org.springframework.web.bind.annotation.RequestBody
                                        Map<String, Object> body, HttpServletRequest req) {
        requireAdmin(req);
        String from = String.valueOf(body.get("from"));
        String to = String.valueOf(body.get("to"));
        java.time.LocalDate f = java.time.LocalDate.parse(from);
        java.time.LocalDate t2 = java.time.LocalDate.parse(to);
        if (t2.isBefore(f)) {
            throw new ApiException("结束日期不能早于开始日期");
        }
        if (java.time.temporal.ChronoUnit.DAYS.between(f, t2) > 31) {
            throw new ApiException("一次最多补 31 天");
        }
        java.util.List<Map<String, Object>> members = ding.directory();
        java.util.Set<String> exempt = attendance.exemptIds();
        int ok = 0, fail = 0, skip = 0;
        for (java.time.LocalDate d = f; !d.isAfter(t2); d = d.plusDays(1)) {
            for (Map<String, Object> m : members) {
                String id = m.get("userid") == null ? "" : String.valueOf(m.get("userid"));
                String nm = m.get("name") == null ? "" : String.valueOf(m.get("name"));
                if (id.isEmpty() || exempt.contains(id)) {
                    skip++;
                    continue;
                }
                try {
                    attendance.syncOne(d, id, nm);
                    ok++;
                } catch (Exception e) {
                    fail++;
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("from", from);
        out.put("to", to);
        out.put("synced", ok);
        out.put("failed", fail);
        out.put("skipped", skip);
        return out;
    }

    /** 同步某段时间的请假状态（走钉钉考勤的请假接口，不受审批人影响） */
    @PostMapping("/api/attendance/sync-leave")
    public Map<String, Object> syncLeave(@org.springframework.web.bind.annotation.RequestBody
                                         Map<String, Object> body, HttpServletRequest req) {
        requireAdmin(req);
        String from = String.valueOf(body.get("from"));
        String to = String.valueOf(body.get("to"));
        java.time.LocalDate f = java.time.LocalDate.parse(from);
        java.time.LocalDate t2 = java.time.LocalDate.parse(to);
        if (t2.isBefore(f)) {
            throw new ApiException("结束日期不能早于开始日期");
        }
        Map<String, Object> out = new LinkedHashMap<>(attendance.syncLeave(f, t2));
        out.put("ok", true);
        out.put("from", from);
        out.put("to", to);
        return out;
    }

    /** 默认班次（钉钉「固定上下班 默认班次 08:30-17:00」） */
    private static final String SHIFT_START = "08:30";
    private static final String SHIFT_END = "17:00";
    private static final double SHIFT_HOURS = 8.5;

    /** 个人考勤：某个人在某个时间段（日/周/月）的统计和明细 */
    @GetMapping("/api/attendance/person")
    public Map<String, Object> person(@RequestParam String name,
                                      @RequestParam(required = false) String from,
                                      @RequestParam(required = false) String to,
                                      HttpServletRequest req) {
        requirePerm(req, "attendance");
        java.time.LocalDate today = java.time.LocalDate.now();
        String f = (from == null || from.isBlank()) ? today.toString() : from;
        String t2 = (to == null || to.isBlank()) ? today.toString() : to;
        java.time.LocalDate d0 = java.time.LocalDate.parse(f);
        java.time.LocalDate d1 = java.time.LocalDate.parse(t2);
        if (d1.isAfter(today)) {
            d1 = today;          // 未来的日子不算旷工
        }

        java.util.List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM attendance_daily WHERE name = ? AND work_date BETWEEN ? AND ?"
                        + " ORDER BY work_date", name, f, t2);
        Map<String, Map<String, Object>> byDate = new java.util.HashMap<>();
        for (Map<String, Object> r : rows) {
            byDate.put(str(r.get("work_date")), r);
        }

        // 这个人第一次打卡是哪天；比这更早的日子算「未入职」，不参与任何统计
        String firstPunch = null;
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT MIN(work_date) AS d FROM attendance_daily"
                        + " WHERE name = ? AND on_duty IS NOT NULL AND on_duty <> ''", name)) {
            firstPunch = r.get("d") == null ? null : str(r.get("d"));
        }
        if (firstPunch == null || firstPunch.isEmpty()) {
            firstPunch = "9999-12-31";
        }

        int attendDays = 0, shifts = 0, lateN = 0, earlyN = 0, missN = 0,
                absentN = 0, outsideN = 0, leaveN = 0, restN = 0;
        double hoursSum = 0;
        int hoursN = 0;
        java.util.List<Map<String, Object>> days = new java.util.ArrayList<>();

        for (java.time.LocalDate d = d0; !d.isAfter(d1); d = d.plusDays(1)) {
            String key = d.toString();
            Map<String, Object> r = byDate.get(key);
            boolean workday = calendar.isWorkday(d);
            String on = r == null ? "" : str(r.get("on_duty"));
            String off = r == null ? "" : str(r.get("off_duty"));
            String onRes = r == null ? "" : str(r.get("on_result"));
            String offRes = r == null ? "" : str(r.get("off_result"));
            boolean leave = r != null && num(r.get("has_leave")) > 0;

            String status;
            double hours = 0;
            if (key.compareTo(firstPunch) < 0) {
                // 入职（或首次打卡）之前：不算旷工、不算缺卡
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("date", key);
                one.put("weekday", weekdayOf(key));
                one.put("on_duty", "");
                one.put("off_duty", "");
                one.put("on_time", "");
                one.put("off_time", "");
                one.put("address", "");
                one.put("status", workday ? "未入职" : "休息");
                one.put("hours", 0);
                one.put("note", "");
                one.put("punches", new java.util.ArrayList<>());
                one.put("punchCount", 0);
                one.put("spanHours", 0);
                one.put("overtime", 0);
                one.put("shift", SHIFT_START + "-" + SHIFT_END);
                if (!workday) {
                    restN++;
                }
                days.add(one);
                continue;
            }
            if (leave) {
                status = "请假";
                leaveN++;
            } else if (!workday) {
                if (on.isEmpty() && off.isEmpty()) {
                    status = "休息";
                    restN++;
                } else {
                    status = "加班";
                    attendDays++;
                    shifts++;
                }
            } else if (d.equals(today) && !on.isEmpty()) {
                status = "进行中";
                attendDays++;
                shifts++;
            } else if (d.equals(today) && on.isEmpty()) {
                status = "待打卡";
            } else if (on.isEmpty() && off.isEmpty()) {
                status = "旷工";
                absentN++;
            } else if (on.isEmpty() || off.isEmpty()) {
                status = "缺卡";
                missN++;
            } else {
                status = "正常";
                attendDays++;
                shifts++;
            }
            if (onRes.contains("Late")) {
                lateN++;
            }
            if (offRes.contains("Early")) {
                earlyN++;
            }
            if (onRes.contains("Outside") || offRes.contains("Outside")) {
                outsideN++;
            }
            if (!on.isEmpty() && !off.isEmpty()) {
                try {
                    java.time.LocalDateTime a = java.time.LocalDateTime.parse(on.replace(' ', 'T'));
                    java.time.LocalDateTime b = java.time.LocalDateTime.parse(off.replace(' ', 'T'));
                    hours = java.time.Duration.between(a, b).toMinutes() / 60.0;
                    if (hours > 0 && hours < 24) {
                        hoursSum += hours;
                        hoursN++;
                    }
                } catch (Exception ignored) {
                    /* 时间格式异常就跳过 */
                }
            }

            Map<String, Object> one = new LinkedHashMap<>();
            one.put("date", key);
            one.put("weekday", weekdayOf(key));
            one.put("on_duty", on);
            one.put("off_duty", off);
            one.put("on_time", timePart(on));
            one.put("off_time", timePart(off));
            one.put("address", r == null ? "" : str(r.get("address")));
            one.put("status", status);
            one.put("hours", Math.round(hours * 100) / 100.0);
            one.put("note", r == null ? "" : str(r.get("approval_note")));

            // 打卡流水（钉钉的原始记录）
            java.util.List<Map<String, Object>> punches = new java.util.ArrayList<>();
            String raw = r == null ? "" : str(r.get("punches"));
            if (!raw.isEmpty() && raw.startsWith("[")) {
                try {
                    for (JsonNode p : json.readTree(raw)) {
                        Map<String, Object> pp = new LinkedHashMap<>();
                        pp.put("type", p.path("type").asText(""));
                        pp.put("time", p.path("time").asText(""));
                        pp.put("result", p.path("result").asText(""));
                        pp.put("address", p.path("address").asText(""));
                        pp.put("base", p.path("base").asText(""));
                        punches.add(pp);
                    }
                } catch (Exception ignored) {
                    /* 流水解析失败就当没有 */
                }
            }
            // 只有一条上下班卡时，用上下班补一条，保证界面有内容
            if (punches.isEmpty()) {
                if (!on.isEmpty()) {
                    Map<String, Object> pp = new LinkedHashMap<>();
                    pp.put("type", "上班");
                    pp.put("time", on);
                    pp.put("result", onRes);
                    pp.put("address", r == null ? "" : str(r.get("address")));
                    punches.add(pp);
                }
                if (!off.isEmpty()) {
                    Map<String, Object> pp = new LinkedHashMap<>();
                    pp.put("type", "下班");
                    pp.put("time", off);
                    pp.put("result", offRes);
                    pp.put("address", r == null ? "" : str(r.get("address")));
                    punches.add(pp);
                }
            }
            one.put("punches", punches);

            // 出勤统计：打卡次数 / 在岗时长 / 加班
            one.put("punchCount", punches.size());
            double span = 0, overtime = 0;
            if (!on.isEmpty() && !off.isEmpty()) {
                span = hours;
                overtime = Math.max(0, Math.round((hours - SHIFT_HOURS) * 100) / 100.0);
            }
            one.put("spanHours", Math.round(span * 100) / 100.0);
            one.put("overtime", overtime);
            one.put("shift", SHIFT_START + "-" + SHIFT_END);
            days.add(one);
        }

        Map<String, Object> sum = new LinkedHashMap<>();
        sum.put("attendDays", attendDays);
        sum.put("shifts", shifts);
        sum.put("avgHours", hoursN == 0 ? 0 : Math.round(hoursSum / hoursN * 100) / 100.0);
        sum.put("restDays", restN);
        sum.put("late", lateN);
        sum.put("early", earlyN);
        sum.put("miss", missN);
        sum.put("absent", absentN);
        sum.put("outside", outsideN);
        sum.put("leave", leaveN);
        double overtimeSum = 0;
        for (Map<String, Object> d : days) {
            overtimeSum += ((Number) d.get("overtime")).doubleValue();
        }
        sum.put("overtime", Math.round(overtimeSum * 100) / 100.0);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("name", name);
        out.put("from", f);
        out.put("to", t2);
        out.put("summary", sum);
        out.put("days", days);
        return out;
    }

    /** 同步进度 */
    @GetMapping("/api/attendance/progress")
    public Map<String, Object> progress(@RequestParam(required = false) String month,
                                        HttpServletRequest req) {
        requirePerm(req, "attendance");
        return monthService.progress(month);
    }

    /** 导出月度考勤 Excel */
    /** 打卡明细：按人 / 日期范围查每个人每天的原始打卡记录 */
    @GetMapping("/api/attendance/records")
    public Map<String, Object> records(@RequestParam(required = false) String from,
                                       @RequestParam(required = false) String to,
                                       @RequestParam(required = false) String name,
                                       @RequestParam(required = false, defaultValue = "false") boolean rest,
                                       HttpServletRequest req) {
        requirePerm(req, "attendance");
        Map<String, Object> out = recordsData(from, to, name, rest);
        out.put("ok", true);
        return out;
    }

    /** 明细导出 Excel */
    @GetMapping("/api/attendance/records/export")
    public org.springframework.http.ResponseEntity<byte[]> recordsExport(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String name,
            @RequestParam(required = false, defaultValue = "false") boolean rest,
            HttpServletRequest req) throws Exception {
        requirePerm(req, "attendance");
        Map<String, Object> data = recordsData(from, to, name, rest);
        String f = String.valueOf(data.get("from"));
        String t2 = String.valueOf(data.get("to"));

        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            org.apache.poi.ss.usermodel.Sheet sh = wb.createSheet("打卡明细");
            String[] heads = {"日期", "星期", "姓名", "上班打卡", "下班打卡", "状态", "打卡地点"};
            org.apache.poi.ss.usermodel.Row head = sh.createRow(0);
            for (int i = 0; i < heads.length; i++) {
                head.createCell(i).setCellValue(heads[i]);
                sh.setColumnWidth(i, i == 6 ? 14000 : 4200);
            }
            int r = 1;
            for (Object o : (java.util.List<?>) data.get("rows")) {
                Map<?, ?> row = (Map<?, ?>) o;
                org.apache.poi.ss.usermodel.Row line = sh.createRow(r++);
                line.createCell(0).setCellValue(String.valueOf(row.get("work_date")));
                line.createCell(1).setCellValue(String.valueOf(row.get("weekday")));
                line.createCell(2).setCellValue(String.valueOf(row.get("name")));
                line.createCell(3).setCellValue(str(row.get("on_duty")));
                line.createCell(4).setCellValue(str(row.get("off_duty")));
                line.createCell(5).setCellValue(String.valueOf(row.get("status_text")));
                line.createCell(6).setCellValue(str(row.get("address")));
            }
            wb.write(bos);
            String fileName = "打卡明细_" + f + "_" + t2 + ".xlsx";
            String encoded = java.net.URLEncoder.encode(fileName,
                    java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
            return org.springframework.http.ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.parseMediaType(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .header("Content-Disposition", "attachment; filename*=UTF-8''" + encoded)
                    .body(bos.toByteArray());
        }
    }

    /** 明细查询的公共部分 */
    private Map<String, Object> recordsData(String from, String to, String name, boolean includeRest) {
        java.time.LocalDate today = java.time.LocalDate.now();
        String f = (from == null || from.isBlank())
                ? today.withDayOfMonth(1).toString() : from;
        String t = (to == null || to.isBlank()) ? today.toString() : to;

        StringBuilder sql = new StringBuilder(
                "SELECT * FROM attendance_daily WHERE work_date BETWEEN ? AND ?");
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(f);
        args.add(t);
        if (name != null && !name.isBlank()) {
            sql.append(" AND name = ?");
            args.add(name);
        }
        // 免考勤的人不进明细
        sql.append(" AND dt_userid NOT IN (SELECT dt_userid FROM attendance_exempt)");
        sql.append(" ORDER BY work_date DESC, name");

        java.util.List<Map<String, Object>> rows = new java.util.ArrayList<>();
        int normal = 0, late = 0, absent = 0, leave = 0;
        for (Map<String, Object> r : jdbc.queryForList(sql.toString(), args.toArray())) {
            Map<String, Object> one = new LinkedHashMap<>(r);
            String on = str(r.get("on_duty"));
            String off = str(r.get("off_duty"));
            String onRes = str(r.get("on_result"));
            boolean hasLeave = num(r.get("has_leave")) > 0;
            String status;
            String statusText;
            if (hasLeave) {
                status = "leave";
                statusText = "请假";
                leave++;
            } else if (on.isEmpty()) {
                // 休息日 / 法定节假日不算缺卡
                java.time.LocalDate d;
                try {
                    d = java.time.LocalDate.parse(str(r.get("work_date")));
                } catch (Exception ex) {
                    d = java.time.LocalDate.now();
                }
                if (!calendar.isWorkday(d)) {
                    status = "rest";
                    statusText = "休息";
                } else {
                    status = "absent";
                    statusText = "缺卡";
                    absent++;
                }
            } else if (onRes.contains("Late")) {
                status = "late";
                statusText = "迟到";
                late++;
            } else {
                status = "normal";
                statusText = "正常";
                normal++;
            }
            one.put("status", status);
            one.put("status_text", statusText);
            one.put("on_time", timePart(on));
            one.put("off_time", timePart(off));
            one.put("weekday", weekdayOf(str(r.get("work_date"))));
            one.put("on_duty", on);
            one.put("off_duty", off);
            if (!includeRest && "rest".equals(status)) {
                continue;      // 默认不列休息日
            }
            rows.add(one);
        }

        // 人员清单（给下拉用，取全量数据里的人）
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Map<String, Object> x : jdbc.queryForList(
                "SELECT DISTINCT name FROM attendance_daily WHERE name IS NOT NULL AND name <> '' ORDER BY name")) {
            names.add(str(x.get("name")));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", f);
        out.put("to", t);
        out.put("rows", rows);
        out.put("names", names);
        Map<String, Object> sum = new LinkedHashMap<>();
        sum.put("total", rows.size());
        sum.put("normal", normal);
        sum.put("late", late);
        sum.put("absent", absent);
        sum.put("leave", leave);
        long dayCount = rows.stream()
                .map(x -> String.valueOf(x.get("work_date"))).distinct().count();
        sum.put("days", dayCount);
        out.put("summary", sum);
        return out;
    }

    /** 从 "2026-12-21 08:27:50" 里取出 "08:27:50" */
    private static String timePart(String s) {
        if (s == null || s.isBlank()) {
            return "";
        }
        int i = s.indexOf(' ');
        return i >= 0 ? s.substring(i + 1) : s;
    }

    private static String weekdayOf(String date) {
        try {
            java.time.LocalDate d = java.time.LocalDate.parse(date);
            return "周" + "一二三四五六日".charAt(d.getDayOfWeek().getValue() - 1);
        } catch (Exception e) {
            return "";
        }
    }

    @GetMapping("/api/attendance/export")
    public org.springframework.http.ResponseEntity<byte[]> export(
            @RequestParam(required = false) String month, HttpServletRequest req) throws Exception {
        requirePerm(req, "attendance");
        Map<String, Object> data = monthService.summary(month);
        String m = String.valueOf(data.get("month"));

        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            org.apache.poi.ss.usermodel.Sheet sh = wb.createSheet("考勤统计");
            String[] heads = {"姓名", "应出勤", "出勤", "迟到", "早退", "请假", "补卡", "缺卡", "出勤率"};
            org.apache.poi.ss.usermodel.Row head = sh.createRow(0);
            for (int i = 0; i < heads.length; i++) {
                head.createCell(i).setCellValue(heads[i]);
            }
            int r = 1;
            for (Object o : (java.util.List<?>) data.get("rows")) {
                Map<?, ?> row = (Map<?, ?>) o;
                org.apache.poi.ss.usermodel.Row line = sh.createRow(r++);
                line.createCell(0).setCellValue(String.valueOf(row.get("name")));
                line.createCell(1).setCellValue(num(row.get("attended")) + num(row.get("absent"))
                        + num(row.get("leave_days")));
                line.createCell(2).setCellValue(num(row.get("attended")));
                line.createCell(3).setCellValue(num(row.get("late")));
                line.createCell(4).setCellValue(num(row.get("early")));
                line.createCell(5).setCellValue(num(row.get("leave_days")));
                line.createCell(6).setCellValue(num(row.get("fix_days")));
                line.createCell(7).setCellValue(num(row.get("absent")));
                line.createCell(8).setCellValue(num(row.get("rate")) + "%");
            }
            for (int i = 0; i < heads.length; i++) {
                sh.setColumnWidth(i, 12 * 256);
            }
            wb.write(bos);
            String name = "考勤统计_" + m.replace("-", "") + ".xlsx";
            return org.springframework.http.ResponseEntity.ok()
                    .header("Content-Disposition", "attachment; filename*=UTF-8''"
                            + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8))
                    .contentType(org.springframework.http.MediaType
                            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(bos.toByteArray());
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).strip();
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    /** 手动刷新（拉最新打卡） */
    @PostMapping("/api/attendance/refresh")
    public Map<String, Object> refresh(HttpServletRequest req) {
        requirePerm(req, "attendance");
        try {
            Map<String, Object> out = new LinkedHashMap<>(attendance.today(true));
            out.put("ok", true);
            out.put("refreshed", true);
            return out;
        } catch (Exception e) {
            throw new ApiException("刷新失败：" + e.getMessage(), 500);
        }
    }
}
