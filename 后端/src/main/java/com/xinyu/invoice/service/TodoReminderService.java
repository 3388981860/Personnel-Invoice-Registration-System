package com.xinyu.invoice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 待办到期提醒。
 *
 * 每天 08:30 扫一遍：谁名下有待办今天到期、或者已经逾期，就给他发一条站内消息。
 * 同一个人同一天只发一条，服务重启也不会重复发。
 */
@Service
public class TodoReminderService {

    private static final Logger log = LoggerFactory.getLogger(TodoReminderService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;

    public TodoReminderService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 每天早上 8:30 提醒 */
    @Scheduled(cron = "0 30 8 * * *")
    public void remindDue() {
        try {
            runOnce(LocalDate.now());
        } catch (Exception e) {
            log.warn("待办提醒失败：{}", e.getMessage());
        }
    }

    /** 抽出来方便手动触发/测试 */
    public Map<String, Object> runOnce(LocalDate today) {
        String day = today.toString();
        List<Map<String, Object>> users = jdbc.queryForList(
                "SELECT id, COALESCE(display_name, username) AS name FROM users WHERE status = 1");

        int sent = 0;
        for (Map<String, Object> u : users) {
            long uid = ((Number) u.get("id")).longValue();

            // 这个人的待办：未完成、未放弃，截止日期 <= 今天
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT title, due_date FROM todo_tasks"
                            + " WHERE done_at IS NULL AND COALESCE(dropped,0) = 0"
                            + "   AND due_date IS NOT NULL AND due_date <> '' AND due_date <= ?"
                            + "   AND (assignee_id = ? OR (assignee_id IS NULL AND owner_id = ?))"
                            + " ORDER BY due_date, id", day, uid, uid);
            if (rows.isEmpty()) {
                continue;
            }

            List<String> todayList = new ArrayList<>();
            List<String> lateList = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                String due = String.valueOf(r.get("due_date"));
                String title = String.valueOf(r.get("title"));
                if (due.compareTo(day) < 0) {
                    lateList.add(title + "（" + due + "）");
                } else {
                    todayList.add(title);
                }
            }

            StringBuilder body = new StringBuilder();
            if (!todayList.isEmpty()) {
                body.append("今天到期 ").append(todayList.size()).append(" 项：")
                        .append(join(todayList, 3));
            }
            if (!lateList.isEmpty()) {
                if (body.length() > 0) {
                    body.append("；");
                }
                body.append("已逾期 ").append(lateList.size()).append(" 项：")
                        .append(join(lateList, 3));
            }

            // 今天已经提醒过就不重复发
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND kind = 'todo'"
                            + " AND created_at LIKE ?", Integer.class, uid, day + "%");
            if (exists != null && exists > 0) {
                continue;
            }

            jdbc.update("INSERT INTO notifications (user_id, kind, title, body, created_at)"
                            + " VALUES (?,?,?,?,?)",
                    uid, "todo",
                    "今天有 " + (todayList.size() + lateList.size()) + " 项待办要处理",
                    body.toString(), LocalDateTime.now().format(TS));
            sent++;
        }
        log.info("待办提醒：{} 人收到", sent);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("sent", sent);
        return out;
    }

    private static String join(List<String> list, int max) {
        if (list.size() <= max) {
            return String.join("、", list);
        }
        return String.join("、", list.subList(0, max)) + " 等";
    }
}
