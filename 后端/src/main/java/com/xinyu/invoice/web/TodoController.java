package com.xinyu.invoice.web;

import com.xinyu.invoice.auth.SessionService;
import com.xinyu.invoice.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 待办。
 *
 * 核心是依赖：前置事项没结束，这一项就是「等待中」，不能开始；
 * 前置全部结束，它自己变成「可开始」。状态不存库，每次算出来。
 */
@RestController
public class TodoController extends BaseController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final com.xinyu.invoice.service.WorkdayCalendarService calendar;
    private final com.xinyu.invoice.service.TodoReminderService reminder;
    private final com.xinyu.invoice.config.AppProps props;

    public TodoController(com.xinyu.invoice.service.WorkdayCalendarService calendar,
                          com.xinyu.invoice.service.TodoReminderService reminder,
                          com.xinyu.invoice.config.AppProps props) {
        this.calendar = calendar;
        this.reminder = reminder;
        this.props = props;
    }

    // ---------------------------------------------------------------- 列表
    @GetMapping("/api/todos")
    public Map<String, Object> list(@RequestParam(required = false) String view,
                                    @RequestParam(required = false) String folder_id,
                                    @RequestParam(required = false) String q,
                                    HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "todo");
        long uid = uid(u);

        // 待办是私人的：只看自己建的
        StringBuilder sql = new StringBuilder("SELECT t.*, "
                + "(SELECT COUNT(*) FROM todo_attachments a WHERE a.task_id = t.id) AS attach_count "
                + "FROM todo_tasks t WHERE (t.assignee_id = ? OR t.owner_id = ?)");
        List<Object> args = new ArrayList<>();
        args.add(uid);
        args.add(uid);
        if (folder_id != null && !folder_id.isBlank() && !"null".equals(folder_id)) {
            sql.append(" AND t.folder_id = ?");
            args.add(Long.parseLong(folder_id));
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (t.title LIKE ? OR t.note LIKE ?)");
            String like = "%" + q.strip() + "%";
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY COALESCE(t.done_at,'') = '' DESC, t.due_date IS NULL, t.due_date, t.sort_no, t.id DESC");

        List<Map<String, Object>> rows = args.isEmpty()
                ? jdbc.queryForList(sql.toString())
                : jdbc.queryForList(sql.toString(), args.toArray());

        // 依赖关系：谁依赖谁
        Map<Long, List<Long>> deps = new HashMap<>();      // 事项 -> 它的前置
        Map<Long, List<Long>> lockedBy = new HashMap<>();  // 前置 -> 被它挡住的
        for (Map<String, Object> d : jdbc.queryForList("SELECT task_id, depends_on_id FROM todo_deps")) {
            long tid = ((Number) d.get("task_id")).longValue();
            long on = ((Number) d.get("depends_on_id")).longValue();
            deps.computeIfAbsent(tid, k -> new ArrayList<>()).add(on);
            lockedBy.computeIfAbsent(on, k -> new ArrayList<>()).add(tid);
        }
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        for (Map<String, Object> r : rows) {
            byId.put(((Number) r.get("id")).longValue(), r);
        }

        LocalDate today = LocalDate.now();
        int ready = 0, waiting = 0, done = 0, overdue = 0;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long id = ((Number) r.get("id")).longValue();
            List<Long> myDeps = deps.getOrDefault(id, List.of());
            r.put("deps", myDeps);
            r.put("locks", lockedBy.getOrDefault(id, List.of()));
            // 前置的名字，界面上直接显示「等：出报告、盖章」
            List<String> depTitles = new ArrayList<>();
            for (Long d : myDeps) {
                Map<String, Object> dep = byId.get(d);
                if (dep != null) {
                    depTitles.add(String.valueOf(dep.get("title")));
                }
            }
            r.put("dep_titles", depTitles);
            String st = statusOf(r, deps, byId);
            r.put("status", st);

            String due = r.get("due_date") == null ? "" : String.valueOf(r.get("due_date"));
            boolean late = !due.isBlank() && r.get("done_at") == null
                    && due.compareTo(today.toString()) < 0;
            r.put("overdue", late);

            switch (st) {
                case "ready" -> ready++;
                case "waiting", "scheduled" -> waiting++;
                case "done" -> done++;
                default -> { }
            }
            if (late) {
                overdue++;
            }

            String v = view == null ? "next" : view;
            boolean keep = switch (v) {
                case "next" -> "ready".equals(st) || "scheduled".equals(st);
                case "waiting" -> "waiting".equals(st);
                case "done" -> "done".equals(st) || "dropped".equals(st);
                case "all" -> true;
                default -> true;
            };
            if (keep) {
                out.add(r);
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("ready", ready);
        stats.put("waiting", waiting);
        stats.put("done", done);
        stats.put("overdue", overdue);
        stats.put("total", rows.size());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("tasks", out);
        res.put("stats", stats);
        res.put("folders", folders(uid));
        return res;
    }

    /** 状态推算：done/dropped → 结束；前置没完 → 等待；开始日没到 → 未开始；否则可开始 */
    private String statusOf(Map<String, Object> r, Map<Long, List<Long>> deps,
                            Map<Long, Map<String, Object>> byId) {
        if (r.get("done_at") != null && !String.valueOf(r.get("done_at")).isBlank()) {
            return "done";
        }
        if (num(r.get("dropped")) > 0) {
            return "dropped";
        }
        long id = ((Number) r.get("id")).longValue();
        for (Long depId : deps.getOrDefault(id, List.of())) {
            Map<String, Object> dep = byId.get(depId);
            if (dep == null) {
                continue;                     // 前置被删了，当它不存在
            }
            if (dep.get("done_at") == null && num(dep.get("dropped")) == 0) {
                return "waiting";
            }
        }
        String start = r.get("start_date") == null ? "" : String.valueOf(r.get("start_date"));
        if (!start.isBlank() && start.compareTo(LocalDate.now().toString()) > 0) {
            return "scheduled";
        }
        return "ready";
    }

    // ---------------------------------------------------------------- 保存
    @PostMapping("/api/todo/save")
    public Map<String, Object> save(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "todo");
        long uid = uid(u);
        String title = str(b.get("title"));
        if (title.isEmpty()) {
            throw new ApiException("写个标题吧", 400, "title");
        }
        String now = LocalDateTime.now().format(TS);
        Object id = b.get("id");
        Object assignee = b.get("assignee_id");
        Long assigneeId = (assignee == null || String.valueOf(assignee).isBlank())
                ? uid : Long.parseLong(String.valueOf(assignee));

        if (id instanceof Number n) {
            jdbc.update("UPDATE todo_tasks SET title=?, note=?, folder_id=?, start_date=?,"
                            + " due_date=?, assignee_id=?, repeat_kind=?, repeat_every=?,"
                            + " repeat_weekdays=?, repeat_month_day=?, repeat_until=?,"
                            + " updated_at=? WHERE id=?",
                    title, str(b.get("note")), numOrNull(b.get("folder_id")),
                    emptyToNull(b.get("start_date")), emptyToNull(b.get("due_date")),
                    assigneeId, repeatKind(b), (int) Math.max(1, num(b.get("repeat_every"))),
                    emptyToNull(b.get("repeat_weekdays")), numOrNull(b.get("repeat_month_day")),
                    emptyToNull(b.get("repeat_until")), now, n.longValue());
            return Map.of("ok", true, "id", n.longValue());
        }
        jdbc.update("INSERT INTO todo_tasks (folder_id, title, note, start_date, due_date,"
                        + " assignee_id, owner_id, sort_no, repeat_kind, repeat_every,"
                        + " repeat_weekdays, repeat_month_day, repeat_until, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,0,?,?,?,?,?,?,?)",
                numOrNull(b.get("folder_id")), title, str(b.get("note")),
                emptyToNull(b.get("start_date")), emptyToNull(b.get("due_date")),
                assigneeId, uid, repeatKind(b), (int) Math.max(1, num(b.get("repeat_every"))),
                emptyToNull(b.get("repeat_weekdays")), numOrNull(b.get("repeat_month_day")),
                emptyToNull(b.get("repeat_until")), now, now);
        Long newId = jdbc.queryForObject("SELECT last_insert_rowid()", Long.class);
        return Map.of("ok", true, "id", newId == null ? 0 : newId);
    }

    /** 勾选完成 / 取消完成 / 放弃 */
    @PostMapping("/api/todo/toggle")
    public Map<String, Object> toggle(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        requirePerm(req, "todo");
        long id = Long.parseLong(String.valueOf(b.get("id")));
        String action = str(b.get("action"));
        String now = LocalDateTime.now().format(TS);
        if ("drop".equals(action)) {
            jdbc.update("UPDATE todo_tasks SET dropped=1, done_at=?, updated_at=? WHERE id=?",
                    now, now, id);
        } else if ("undrop".equals(action)) {
            jdbc.update("UPDATE todo_tasks SET dropped=0, done_at=NULL, updated_at=? WHERE id=?",
                    now, id);
        } else if ("redo".equals(action)) {
            jdbc.update("UPDATE todo_tasks SET done_at=NULL, dropped=0, updated_at=? WHERE id=?",
                    now, id);
        } else {
            jdbc.update("UPDATE todo_tasks SET done_at=?, dropped=0, updated_at=? WHERE id=?",
                    now, now, id);
        }
        // 有重复规则：生成下一次，当前这条画上句号
        Map<String, Object> next = null;
        if ("done".equals(action == null ? "done" : action)) {
            next = spawnNext(id);
        }

        // 完成后，原本被它挡住的那些现在能做了，回给前端做提示
        List<Map<String, Object>> unlocked = jdbc.queryForList(
                "SELECT t.id, t.title FROM todo_tasks t"
                        + " JOIN todo_deps d ON d.task_id = t.id"
                        + " WHERE d.depends_on_id = ? AND t.done_at IS NULL AND COALESCE(t.dropped,0)=0"
                        + " AND NOT EXISTS (SELECT 1 FROM todo_deps d2"
                        + "   JOIN todo_tasks p ON p.id = d2.depends_on_id"
                        + "   WHERE d2.task_id = t.id AND p.done_at IS NULL AND COALESCE(p.dropped,0)=0)",
                id);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("unlocked", unlocked);
        res.put("next", next);
        return res;
    }

    @PostMapping("/api/todo/delete")
    public Map<String, Object> delete(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "todo");
        long id = Long.parseLong(String.valueOf(b.get("id")));
        Map<String, Object> row = jdbc.queryForList("SELECT owner_id, assignee_id FROM todo_tasks WHERE id = ?",
                id).stream().findFirst().orElse(null);
        if (row == null) {
            return Map.of("ok", true);
        }
        boolean mine = String.valueOf(uid(u)).equals(String.valueOf(row.get("owner_id")))
                || String.valueOf(uid(u)).equals(String.valueOf(row.get("assignee_id")));
        if (!mine && !SessionService.isAdmin(u)) {
            throw new ApiException("只能删自己的待办", 403);
        }
        jdbc.update("DELETE FROM todo_deps WHERE task_id = ? OR depends_on_id = ?", id, id);
        jdbc.update("DELETE FROM todo_task_tags WHERE task_id = ?", id);
        jdbc.update("DELETE FROM todo_tasks WHERE id = ?", id);
        return Map.of("ok", true);
    }

    // ---------------------------------------------------------------- 依赖
    @PostMapping("/api/todo/deps")
    public Map<String, Object> deps(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        requirePerm(req, "todo");
        long id = Long.parseLong(String.valueOf(b.get("id")));
        @SuppressWarnings("unchecked")
        List<Object> list = b.get("deps") instanceof List<?> l ? (List<Object>) l : List.of();
        Set<Long> want = new LinkedHashSet<>();
        for (Object o : list) {
            if (o == null || String.valueOf(o).isBlank()) {
                continue;
            }
            long d = Long.parseLong(String.valueOf(o));
            if (d == id) {
                throw new ApiException("不能依赖自己");
            }
            want.add(d);
        }
        // 防环：新的依赖不能绕回自己
        if (!want.isEmpty()) {
            Set<Long> reach = new HashSet<>();
            List<Long> queue = new ArrayList<>(want);
            while (!queue.isEmpty()) {
                long cur = queue.remove(0);
                if (!reach.add(cur)) {
                    continue;
                }
                for (Map<String, Object> r : jdbc.queryForList(
                        "SELECT depends_on_id FROM todo_deps WHERE task_id = ?", cur)) {
                    queue.add(((Number) r.get("depends_on_id")).longValue());
                }
            }
            if (reach.contains(id)) {
                throw new ApiException("这样会形成循环依赖：A 依赖 B，B 又依赖 A");
            }
        }
        jdbc.update("DELETE FROM todo_deps WHERE task_id = ?", id);
        for (Long d : want) {
            jdbc.update("INSERT OR IGNORE INTO todo_deps (task_id, depends_on_id) VALUES (?,?)", id, d);
        }
        return Map.of("ok", true, "deps", new ArrayList<>(want));
    }

    /** 可选的前置清单（不能选自己、不能选已形成环的） */
    @GetMapping("/api/todo/candidates")
    public Map<String, Object> candidates(@RequestParam(required = false) String id,
                                          HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "todo");
        // 前置只能选自己的事
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT t.id, t.title, t.done_at, t.dropped FROM todo_tasks t"
                        + " WHERE t.assignee_id = ? OR t.owner_id = ?"
                        + " ORDER BY COALESCE(t.done_at,'') = '' DESC, t.id DESC LIMIT 300",
                uid(u), uid(u));
        List<Map<String, Object>> out = new ArrayList<>();
        long self = (id == null || id.isBlank()) ? -1 : Long.parseLong(id);
        for (Map<String, Object> r : rows) {
            long rid = ((Number) r.get("id")).longValue();
            if (rid == self) {
                continue;
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("id", rid);
            one.put("title", r.get("title"));
            one.put("finished", r.get("done_at") != null || num(r.get("dropped")) > 0);
            out.add(one);
        }
        return Map.of("ok", true, "tasks", out);
    }

    // ---------------------------------------------------------------- 文件夹
    private List<Map<String, Object>> folders(long uid) {
        return jdbc.queryForList(
                "SELECT * FROM todo_folders WHERE owner_id = ? ORDER BY sort_no, id", uid);
    }

    @PostMapping("/api/todo_folder/save")
    public Map<String, Object> saveFolder(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "todo");
        String name = str(b.get("name"));
        if (name.isEmpty()) {
            throw new ApiException("写个文件夹名");
        }
        String now = LocalDateTime.now().format(TS);
        Object id = b.get("id");
        if (id instanceof Number n) {
            jdbc.update("UPDATE todo_folders SET name=? WHERE id=?", name, n.longValue());
            return Map.of("ok", true, "id", n.longValue());
        }
        jdbc.update("INSERT INTO todo_folders (name, parent_id, owner_id, sort_no, created_at)"
                        + " VALUES (?,?,?,0,?)",
                name, numOrNull(b.get("parent_id")), uid(u), now);
        Long newId = jdbc.queryForObject("SELECT last_insert_rowid()", Long.class);
        return Map.of("ok", true, "id", newId == null ? 0 : newId);
    }

    @PostMapping("/api/todo_folder/delete")
    public Map<String, Object> deleteFolder(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        requirePerm(req, "todo");
        long id = Long.parseLong(String.valueOf(b.get("id")));
        jdbc.update("UPDATE todo_tasks SET folder_id = NULL WHERE folder_id = ?", id);
        jdbc.update("DELETE FROM todo_folders WHERE id = ?", id);
        return Map.of("ok", true);
    }

    /**
     * 重复任务完成后，按规则算出下一次并新建一条同样的。
     * 返回 { date, id } 给前端提示「下次是 X 月 X 日」。
     */
    private Map<String, Object> spawnNext(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM todo_tasks WHERE id = ?", id);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> cur = rows.get(0);
        String kind = str(cur.get("repeat_kind"));
        if (kind.isEmpty() || "none".equals(kind)) {
            return null;
        }
        String base = str(cur.get("due_date"));
        if (base.isEmpty()) {
            base = LocalDate.now().toString();
        }
        LocalDate from;
        try {
            from = LocalDate.parse(base);
        } catch (Exception e) {
            from = LocalDate.now();
        }
        int every = (int) Math.max(1, num(cur.get("repeat_every")));
        LocalDate next = nextDate(kind, from, every,
                str(cur.get("repeat_weekdays")), (int) num(cur.get("repeat_month_day")));
        if (next == null) {
            return null;
        }
        String until = str(cur.get("repeat_until"));
        if (!until.isEmpty() && next.toString().compareTo(until) > 0) {
            return null;                      // 超过结束日期，不再生成
        }

        // 开始日期跟着往前推同样天数（如果原来有的话）
        String startNew = null;
        String startOld = str(cur.get("start_date"));
        if (!startOld.isEmpty()) {
            try {
                long gap = next.toEpochDay() - from.toEpochDay();
                startNew = LocalDate.parse(startOld).plusDays(gap).toString();
            } catch (Exception ignored) {
                // 忽略
            }
        }

        String now = LocalDateTime.now().format(TS);
        Object seriesId = cur.get("series_id") != null ? cur.get("series_id") : id;
        jdbc.update("INSERT INTO todo_tasks (folder_id, title, note, start_date, due_date,"
                        + " assignee_id, owner_id, sort_no, repeat_kind, repeat_every,"
                        + " repeat_weekdays, repeat_month_day, repeat_until, series_id,"
                        + " created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,0,?,?,?,?,?,?,?,?)",
                cur.get("folder_id"), cur.get("title"), cur.get("note"),
                startNew, next.toString(), cur.get("assignee_id"), cur.get("owner_id"),
                kind, every, cur.get("repeat_weekdays"), cur.get("repeat_month_day"),
                cur.get("repeat_until"), seriesId, now, now);
        Long newId = jdbc.queryForObject("SELECT last_insert_rowid()", Long.class);

        // 下一次不该再重复——它自己完成后会再生成再下一次，所以这里保留重复字段，
        // 但要保证 series 不重复建：把当前这条的 repeat_kind 清掉，避免重复点完成又生成
        jdbc.update("UPDATE todo_tasks SET repeat_kind = 'none', updated_at = ? WHERE id = ?", now, id);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", newId);
        out.put("date", next.toString());
        return out;
    }

    /** 算下一次日期 */
    private LocalDate nextDate(String kind, LocalDate from, int every, String weekdays, int monthDay) {
        switch (kind) {
            case "daily":
                return from.plusDays(every);
            case "workday": {
                LocalDate d = from.plusDays(1);
                for (int i = 0; i < 400; i++) {
                    if (calendar.isWorkday(d)) {
                        return d;
                    }
                    d = d.plusDays(1);
                }
                return null;
            }
            case "weekly": {
                java.util.Set<Integer> want = new java.util.LinkedHashSet<>();
                for (String s : weekdays.split(",")) {
                    try {
                        int v = Integer.parseInt(s.trim());
                        if (v >= 1 && v <= 7) {
                            want.add(v);
                        }
                    } catch (NumberFormatException ignored) {
                        // 跳过
                    }
                }
                if (want.isEmpty()) {
                    want.add(from.getDayOfWeek().getValue());
                }
                LocalDate d = from.plusDays(1);
                for (int i = 0; i < 60 * every + 7; i++) {
                    if (want.contains(d.getDayOfWeek().getValue())
                            && (every <= 1 || weeksBetween(from, d) % every == 0)) {
                        return d;
                    }
                    d = d.plusDays(1);
                }
                return null;
            }
            case "monthly": {
                LocalDate d = from.plusMonths(every);
                int day = monthDay > 0 ? monthDay : from.getDayOfMonth();
                int max = d.lengthOfMonth();
                return d.withDayOfMonth(Math.min(day, max));
            }
            default:
                return null;
        }
    }

    private static long weeksBetween(LocalDate a, LocalDate b) {
        return Math.abs(b.toEpochDay() - a.toEpochDay()) / 7;
    }

    /** 只接受已知的几种重复类型 */
    private static String repeatKind(Map<String, Object> b) {
        String k = str(b.get("repeat_kind"));
        return switch (k) {
            case "daily", "workday", "weekly", "monthly" -> k;
            default -> "none";
        };
    }

    /** 手动触发一次到期提醒（管理员用，平时靠每天 8:30 的定时任务） */
    @org.springframework.web.bind.annotation.PostMapping("/api/todo/remind")
    public Map<String, Object> remindNow(HttpServletRequest req) {
        requireAdmin(req);
        return reminder.runOnce(java.time.LocalDate.now());
    }

    // ---------------------------------------------------------------- 周报

    /**
     * 周报汇总（模板版，不调 AI）。
     *
     * 默认本周一到今天；也可以传 start/end 指定范围。
     * 返回结构化数据 + 排好版的纯文本，前端直接展示/复制。
     */
    @GetMapping("/api/todo/weekly")
    public Map<String, Object> weekly(@RequestParam(required = false) String start,
                                      @RequestParam(required = false) String end,
                                      HttpServletRequest req) {
        Map<String, Object> u = requirePerm(req, "todo");
        long uid = uid(u);

        LocalDate today = LocalDate.now();
        LocalDate from = (start == null || start.isBlank())
                ? today.with(java.time.DayOfWeek.MONDAY) : LocalDate.parse(start);
        LocalDate to = (end == null || end.isBlank()) ? today : LocalDate.parse(end);

        List<Map<String, Object>> all = jdbc.queryForList(
                "SELECT t.*, (SELECT name FROM todo_folders WHERE id = t.folder_id) AS folder_name"
                        + " FROM todo_tasks t WHERE (t.assignee_id = ? OR t.owner_id = ?)"
                        + " ORDER BY t.id",
                uid, uid);

        List<Map<String, Object>> done = new ArrayList<>();
        List<Map<String, Object>> pending = new ArrayList<>();
        List<Map<String, Object>> overdue = new ArrayList<>();
        java.util.Map<String, List<String>> byDay = new java.util.TreeMap<>();

        for (Map<String, Object> r : all) {
            String doneAt = r.get("done_at") == null ? "" : String.valueOf(r.get("done_at"));
            boolean dropped = num(r.get("dropped")) > 0;
            String due = r.get("due_date") == null ? "" : String.valueOf(r.get("due_date"));

            if (!doneAt.isBlank() && !dropped) {
                String day = doneAt.length() >= 10 ? doneAt.substring(0, 10) : doneAt;
                if (day.compareTo(from.toString()) >= 0 && day.compareTo(to.toString()) <= 0) {
                    done.add(r);
                    byDay.computeIfAbsent(day, k -> new ArrayList<>())
                            .add(String.valueOf(r.get("title")));
                }
            } else if (!dropped) {
                if (!due.isEmpty() && due.compareTo(today.toString()) < 0) {
                    overdue.add(r);
                } else {
                    pending.add(r);
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("【周报】").append(from).append(" ~ ").append(to).append("\n\n");
        sb.append("一、本周完成 ").append(done.size()).append(" 项\n");
        if (byDay.isEmpty()) {
            sb.append("   （无）\n");
        } else {
            byDay.forEach((day, titles) -> {
                sb.append("   ").append(day.substring(5)).append("　")
                        .append(String.join("、", titles)).append("\n");
            });
        }
        sb.append("\n二、进行中 ").append(pending.size()).append(" 项\n");
        if (pending.isEmpty()) {
            sb.append("   （无）\n");
        } else {
            int i = 0;
            for (Map<String, Object> r : pending) {
                if (i++ >= 12) {
                    sb.append("   …等 ").append(pending.size()).append(" 项\n");
                    break;
                }
                String due = r.get("due_date") == null ? "" : String.valueOf(r.get("due_date"));
                sb.append("   · ").append(r.get("title"));
                if (!due.isEmpty()) {
                    sb.append("（截止 ").append(due.substring(5)).append("）");
                }
                sb.append("\n");
            }
        }
        sb.append("\n三、需要跟进 ").append(overdue.size()).append(" 项\n");
        if (overdue.isEmpty()) {
            sb.append("   （无）\n");
        } else {
            for (Map<String, Object> r : overdue) {
                sb.append("   · ").append(r.get("title"))
                        .append("（").append(String.valueOf(r.get("due_date")).substring(5)).append(" 已逾期）\n");
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("start", from.toString());
        out.put("end", to.toString());
        out.put("done", done);
        out.put("pending", pending);
        out.put("overdue", overdue);
        out.put("text", sb.toString());
        return out;
    }

    /** 周报导出 Word */
    @GetMapping("/api/todo/weekly/docx")
    public org.springframework.http.ResponseEntity<byte[]> weeklyDocx(
            @RequestParam(required = false) String start,
            @RequestParam(required = false) String end,
            HttpServletRequest req) throws java.io.IOException {
        Map<String, Object> data = weekly(start, end, req);
        String from = String.valueOf(data.get("start"));
        String to = String.valueOf(data.get("end"));

        try (org.apache.poi.xwpf.usermodel.XWPFDocument doc =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {

            // 标题
            org.apache.poi.xwpf.usermodel.XWPFParagraph title = doc.createParagraph();
            title.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
            org.apache.poi.xwpf.usermodel.XWPFRun tr = title.createRun();
            tr.setText("工 作 周 报");
            tr.setBold(true);
            tr.setFontSize(20);
            tr.setFontFamily("微软雅黑");

            org.apache.poi.xwpf.usermodel.XWPFParagraph sub = doc.createParagraph();
            sub.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
            org.apache.poi.xwpf.usermodel.XWPFRun sr = sub.createRun();
            sr.setText(from + "  ~  " + to);
            sr.setFontSize(11);
            sr.setColor("666666");
            sr.setFontFamily("微软雅黑");

            addSection(doc, "一、本周完成");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> done = (List<Map<String, Object>>) data.get("done");
            if (done == null || done.isEmpty()) {
                addLine(doc, "（无）", true);
            } else {
                java.util.Map<String, List<String>> byDay = new java.util.TreeMap<>();
                for (Map<String, Object> r : done) {
                    String at = String.valueOf(r.get("done_at"));
                    String day = at.length() >= 10 ? at.substring(0, 10) : at;
                    byDay.computeIfAbsent(day, k -> new ArrayList<>())
                            .add(String.valueOf(r.get("title")));
                }
                for (Map.Entry<String, List<String>> e : byDay.entrySet()) {
                    addLine(doc, e.getKey() + "　" + String.join("、", e.getValue()), false);
                }
            }

            addSection(doc, "二、进行中");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> pending = (List<Map<String, Object>>) data.get("pending");
            if (pending == null || pending.isEmpty()) {
                addLine(doc, "（无）", true);
            } else {
                for (Map<String, Object> r : pending) {
                    String due = r.get("due_date") == null ? "" : String.valueOf(r.get("due_date"));
                    String extra = due.isEmpty() ? "" : "（截止 " + due.substring(5) + "）";
                    addLine(doc, "· " + r.get("title") + extra, false);
                }
            }

            addSection(doc, "三、需要跟进");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> over = (List<Map<String, Object>>) data.get("overdue");
            if (over == null || over.isEmpty()) {
                addLine(doc, "（无）", true);
            } else {
                for (Map<String, Object> r : over) {
                    String due = String.valueOf(r.get("due_date"));
                    addLine(doc, "· " + r.get("title") + "（" + due.substring(5) + " 已逾期）", false);
                }
            }

            doc.createParagraph();
            addLine(doc, "说明：本表由「人数行政平台 · 待办」自动汇总，可在平台上补充。", true);

            doc.write(out);
            String fileName = "周报_" + from + "_" + to + ".docx";
            String encoded = java.net.URLEncoder.encode(fileName,
                    java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
            return org.springframework.http.ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.parseMediaType(
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                    .header("Content-Disposition", "attachment; filename*=UTF-8''" + encoded)
                    .body(out.toByteArray());
        }
    }

    private static void addSection(org.apache.poi.xwpf.usermodel.XWPFDocument doc, String text) {
        org.apache.poi.xwpf.usermodel.XWPFParagraph p = doc.createParagraph();
        p.setSpacingBefore(200);
        org.apache.poi.xwpf.usermodel.XWPFRun r = p.createRun();
        r.setText(text);
        r.setBold(true);
        r.setFontSize(13);
        r.setFontFamily("微软雅黑");
    }

    private static void addLine(org.apache.poi.xwpf.usermodel.XWPFDocument doc, String text,
                                boolean gray) {
        org.apache.poi.xwpf.usermodel.XWPFParagraph p = doc.createParagraph();
        org.apache.poi.xwpf.usermodel.XWPFRun r = p.createRun();
        r.setText(text);
        r.setFontSize(11);
        r.setFontFamily("微软雅黑");
        if (gray) {
            r.setColor("888888");
        }
    }

    // ---------------------------------------------------------------- 附件

    @GetMapping("/api/todo/attachments")
    public Map<String, Object> attachments(@RequestParam String task_id, HttpServletRequest req) {
        requirePerm(req, "todo");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT a.id, a.name, a.size, a.mime, a.created_at,"
                        + " (SELECT COALESCE(display_name, username) FROM users WHERE id = a.uploader_id) AS uploader"
                        + " FROM todo_attachments a WHERE a.task_id = ? ORDER BY a.id", Long.parseLong(task_id));
        return Map.of("ok", true, "files", rows);
    }

    @PostMapping("/api/todo/attach")
    public Map<String, Object> attach(@RequestParam("task_id") long taskId,
                                      @RequestParam("file") org.springframework.web.multipart.MultipartFile file,
                                      HttpServletRequest req) throws java.io.IOException {
        Map<String, Object> u = requirePerm(req, "todo");
        String name = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        java.time.LocalDate now = java.time.LocalDate.now();
        java.nio.file.Path dir = props.dataDir().resolve("待办附件")
                .resolve(String.valueOf(now.getYear()))
                .resolve(String.format("%02d", now.getMonthValue()));
        java.nio.file.Files.createDirectories(dir);
        java.nio.file.Path target = dir.resolve(System.currentTimeMillis() + "_" + safe);
        file.transferTo(target.toFile());
        String rel = props.base().relativize(target).toString().replace("\\", "/");
        jdbc.update("INSERT INTO todo_attachments (task_id, name, rel_path, size, mime, uploader_id, created_at)"
                        + " VALUES (?,?,?,?,?,?,?)",
                taskId, name, rel, file.getSize(), file.getContentType(), uid(u),
                LocalDateTime.now().format(TS));
        Long id = jdbc.queryForObject("SELECT last_insert_rowid()", Long.class);
        return Map.of("ok", true, "id", id == null ? 0 : id, "name", name);
    }

    @GetMapping("/api/todo/file")
    public Object file(@RequestParam String id, HttpServletRequest req) throws java.io.IOException {
        requirePerm(req, "todo");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT name, rel_path, mime FROM todo_attachments WHERE id = ?", Long.parseLong(id));
        if (rows.isEmpty()) {
            throw new ApiException("文件不存在", 404);
        }
        String rel = str(rows.get(0).get("rel_path"));
        java.nio.file.Path f = props.base().resolve(rel).toAbsolutePath().normalize();
        if (!java.nio.file.Files.isRegularFile(f)) {
            throw new ApiException("文件不在了", 404);
        }
        String name = str(rows.get(0).get("name"));
        String encoded = java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        String mime = str(rows.get(0).get("mime"));
        org.springframework.http.MediaType type = mime.isEmpty()
                ? org.springframework.http.MediaType.APPLICATION_OCTET_STREAM
                : org.springframework.http.MediaType.parseMediaType(mime);
        return com.xinyu.invoice.common.FileServe.serve(f, type, encoded, req);
    }

    @PostMapping("/api/todo/attach/delete")
    public Map<String, Object> deleteAttach(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        requirePerm(req, "todo");
        long id = Long.parseLong(String.valueOf(b.get("id")));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT rel_path FROM todo_attachments WHERE id = ?", id);
        if (!rows.isEmpty()) {
            try {
                java.nio.file.Path f = props.base().resolve(str(rows.get(0).get("rel_path")))
                        .toAbsolutePath().normalize();
                java.nio.file.Files.deleteIfExists(f);
            } catch (Exception ignored) {
                // 文件删不掉就算了，库里记录要删
            }
        }
        jdbc.update("DELETE FROM todo_attachments WHERE id = ?", id);
        return Map.of("ok", true);
    }

    // ---------------------------------------------------------------- 工具
    private static long num(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return o == null ? 0 : Long.parseLong(String.valueOf(o));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Object numOrNull(Object o) {
        if (o == null || String.valueOf(o).isBlank() || "null".equals(String.valueOf(o))) {
            return null;
        }
        return Long.parseLong(String.valueOf(o));
    }

    private static Object emptyToNull(Object o) {
        if (o == null || String.valueOf(o).isBlank()) {
            return null;
        }
        return String.valueOf(o).strip();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).strip();
    }
}
