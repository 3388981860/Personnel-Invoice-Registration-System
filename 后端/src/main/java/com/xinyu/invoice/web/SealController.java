package com.xinyu.invoice.web;

import com.xinyu.invoice.common.ApiException;
import com.xinyu.invoice.service.SealService;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 用印申请：系统发起，钉钉审批，结果回传 */
@RestController
public class SealController extends BaseController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SealService seal;
    private final com.xinyu.invoice.service.DingTalkService ding;
    private final com.xinyu.invoice.service.SealCoverService cover;
    private final com.xinyu.invoice.service.NotifyBridge notifyBridge;

    public SealController(SealService seal, com.xinyu.invoice.service.DingTalkService ding,
                          com.xinyu.invoice.service.SealCoverService cover,
                          com.xinyu.invoice.service.NotifyBridge notifyBridge) {
        this.seal = seal;
        this.ding = ding;
        this.cover = cover;
        this.notifyBridge = notifyBridge;
    }

    /** 下拉选项（从钉钉历史单据里收集出来的真实可选值） */
    @GetMapping("/api/seal/options")
    public Map<String, Object> options(HttpServletRequest req) {
        requireUser(req);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("categories", List.of("公告类", "规章制度类", "合同类", "其他"));
        out.put("seals", List.of("公章", "合同章", "法人章", "其他"));
        out.put("approver", "李洪兵");
        return out;
    }

    /** 我的申请（管理员可看全部） */
    @GetMapping("/api/seal/list")
    public Map<String, Object> list(
            @RequestParam(required = false) Boolean all,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "20") int size,
            HttpServletRequest req) {
        Map<String, Object> u = requireUser(req);
        boolean admin = com.xinyu.invoice.auth.SessionService.isAdmin(u);
        // 管理员默认看全部；传 all=false 则只看自己的
        boolean wantAll = admin && (all == null || all);
        String where = wantAll ? "" : " WHERE applicant_id = " + uid(u);
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM seal_requests" + where, Integer.class);
        int p = Math.max(1, page);
        int s = Math.min(100, Math.max(1, size));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM seal_requests" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                s, (p - 1) * s);
        for (Map<String, Object> r : rows) {
            r.put("status_text", statusText(String.valueOf(r.get("status"))));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("rows", rows);
        out.put("total", total == null ? 0 : total);
        out.put("page", p);
        out.put("size", s);
        out.put("all", wantAll);
        return out;
    }

    /** 上传图片或附件，返回钉钉 media_id（type=image / file） */
    @PostMapping("/api/seal/upload")
    public Map<String, Object> upload(@RequestParam(required = false, defaultValue = "image") String type,
                                      HttpServletRequest req) throws Exception {
        requireUser(req);
        byte[] raw = req.getInputStream().readAllBytes();
        if (raw.length == 0) {
            throw new ApiException("没有收到文件");
        }
        if (raw.length > 20 * 1024 * 1024) {
            throw new ApiException("文件太大了，请压到 20MB 以内");
        }
        // 前端把文件名 base64 放在头里，这里解回来
        String name = "";
        String rawName = req.getHeader("X-File-Name");
        if (rawName != null && !rawName.isBlank()) {
            try {
                name = new String(java.util.Base64.getDecoder().decode(rawName),
                        java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception ignored) {
                name = rawName;
            }
        }
        String mediaId;
        if ("file".equals(type)) {
            mediaId = ding.uploadFile(raw, name.isBlank() ? "attachment" : name, "file");
            cover.saveAttachment(mediaId, name, raw);
        } else {
            if (name.isBlank()) {
                name = "seal.png";
            } else if (!name.toLowerCase().matches(".*\\.(png|jpg|jpeg|gif|bmp)$")) {
                name = name + ".png";
            }
            mediaId = ding.uploadImage(raw, name);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("media_id", mediaId);
        return out;
    }

    /** 预览自动生成的封面（调试用） */
    @GetMapping("/api/seal/cover-preview")
    public org.springframework.http.ResponseEntity<byte[]> coverPreview(
            @RequestParam String media_id, @RequestParam(required = false) String doc_name,
            HttpServletRequest req) {
        requireUser(req);
        java.util.Map<String, String> meta = new java.util.LinkedHashMap<>();
        meta.put("doc_name", doc_name == null ? "示例：2026年度瓯海区政务信息系统集中运维支撑服务项目合同" : doc_name);
        meta.put("person", "张三");
        meta.put("date", java.time.LocalDate.now().toString());
        meta.put("category", "合同类");
        meta.put("seal", "公章");
        meta.put("copies", "3");
        byte[] png = cover.cover(media_id, meta);
        if (png == null) {
            throw new ApiException("没有这个附件的缓存，请先上传一次附件");
        }
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.IMAGE_PNG)
                .body(png);
    }
    /** 提交用印申请 */
    @PostMapping("/api/seal/submit")
    public Map<String, Object> submit(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        Map<String, Object> u = requireUser(req);
        String dtId = u.get("dingtalk_userid") == null
                ? "" : String.valueOf(u.get("dingtalk_userid"));
        if (dtId.isBlank()) {
            throw new ApiException("你的账号还没绑定钉钉，先在「用户管理」里绑定才能发起审批");
        }
        String person = str(body.get("person"));
        String docName = str(body.get("doc_name")).trim();
        if (docName.isEmpty()) {
            throw new ApiException("请填写用印文件名称");
        }
        if (person.isEmpty()) {
            person = str(u.get("display_name"));
        }
        int copies = 1;
        try {
            copies = Integer.parseInt(String.valueOf(body.get("copies")).trim());
        } catch (Exception ignored) {
            copies = 1;
        }
        String category = str(body.get("doc_category"));
        if (category.isEmpty()) {
            category = "合同类";
        }
        String sealType = str(body.get("seal_type"));
        if (sealType.isEmpty()) {
            sealType = "公章";
        }
        String bizDate = str(body.get("biz_date"));
        if (bizDate.isEmpty()) {
            bizDate = LocalDate.now().toString();
        }
        String note = str(body.get("note"));

        List<String> photoIds = toList(body.get("photo_ids"));
        List<String> attachIds = toList(body.get("attachment_ids"));
        if (attachIds.isEmpty()) {
            throw new ApiException("请上传用印文件附件");
        }
        // 没传照片就自己生成一张封面顶上（钉钉该字段必填）
        if (photoIds.isEmpty()) {
            java.util.Map<String, String> meta = new java.util.LinkedHashMap<>();
            meta.put("doc_name", docName);
            meta.put("person", person);
            meta.put("date", bizDate);
            meta.put("category", category);
            meta.put("seal", sealType);
            meta.put("copies", String.valueOf(copies));
            for (String attId : attachIds) {
                byte[] png = cover.cover(attId, meta);
                if (png != null && png.length > 0) {
                    try {
                        String mediaId = ding.uploadImage(png, "cover.png");
                        if (mediaId != null && !mediaId.isBlank()) {
                            photoIds.add(mediaId);
                            break;
                        }
                    } catch (Exception e) {
                        // 换下一个附件试
                    }
                }
            }
            if (photoIds.isEmpty()) {
                throw new ApiException("照片没传，自动生成封面也失败了，请手动上传一张照片");
            }
        }

        // 部门 id：钉钉建单必填，取发起人的第一个部门，拿不到就用人数的 1
        long deptId = 1L;
        List<Map<String, Object>> userRows = jdbc.queryForList(
                "SELECT dept_ids FROM users WHERE id = ?", uid(u));
        if (!userRows.isEmpty() && userRows.get(0).get("dept_ids") != null) {
            String ids = String.valueOf(userRows.get(0).get("dept_ids"));
            if (!ids.isBlank()) {
                try {
                    deptId = Long.parseLong(ids.split(",")[0].trim());
                } catch (NumberFormatException ignored) {
                    deptId = 1L;
                }
            }
        }

        Map<String, String> form = new LinkedHashMap<>();
        form.put(SealService.FIELD_PERSON, person);
        form.put(SealService.FIELD_DATE, bizDate);
        form.put(SealService.FIELD_DOC_NAME, docName);
        form.put(SealService.FIELD_COPIES, String.valueOf(copies));
        form.put(SealService.FIELD_CATEGORY, category);
        form.put(SealService.FIELD_SEAL, sealType);
        form.put(SealService.FIELD_NOTE, note);
        if (!photoIds.isEmpty()) {
            form.put(SealService.FIELD_PHOTO, toJsonArray(photoIds));
        }
        form.put(SealService.FIELD_ATTACH, attachJson(attachIds));

        String instanceId;
        try {
            instanceId = seal.createInstance(dtId, deptId, SealService.DEFAULT_APPROVER, form);
        } catch (Exception e) {
            throw new ApiException("钉钉建审批失败：" + e.getMessage(), 500);
        }

        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("applicant_id", uid(u));
        rec.put("applicant_name", person);
        rec.put("dept_name", str(u.get("dept_name")));
        rec.put("biz_date", bizDate);
        rec.put("doc_name", docName);
        rec.put("copies", copies);
        rec.put("doc_category", category);
        rec.put("seal_type", sealType);
        rec.put("note", note);
        rec.put("photo_ids", photoIds.isEmpty() ? null : toJsonArray(photoIds));
        rec.put("attachment_ids", toJsonArray(attachIds));
        rec.put("dt_instance_id", instanceId);
        long id = seal.insert(rec);

        notifyAdmins(u, person, docName, bizDate, copies, category, sealType, id);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("id", id);
        out.put("dt_instance_id", instanceId);
        return out;
    }

    /** 手动同步一次状态（列表页的刷新按钮用） */
    @PostMapping("/api/seal/sync")
    public Map<String, Object> sync(HttpServletRequest req) {
        requireUser(req);
        seal.poll();
        return Map.of("ok", true);
    }

    /** 新用印申请：站内 + 钉钉通知所有管理员 */
    private void notifyAdmins(Map<String, Object> u, String person, String docName,
                              String bizDate, int copies, String category, String sealType,
                              long id) {
        try {
            List<Long> adminIds = new ArrayList<>();
            for (Map<String, Object> a : jdbc.queryForList(
                    "SELECT id FROM users WHERE role = 'admin' AND status = 1")) {
                adminIds.add(((Number) a.get("id")).longValue());
            }
            if (adminIds.isEmpty()) {
                return;
            }
            String title = "有新的用印申请";
            String text = person + " 提交了《" + docName + "》（" + category + " / "
                    + sealType + " / " + copies + " 份，日期 " + bizDate + "），等待李洪兵审批。";
            notifyBridge.push(adminIds, title, text, "/seal");
        } catch (Exception e) {
            // 通知失败不影响提交
        }
    }

    private static String statusText(String s) {
        return switch (s) {
            case "approved" -> "已通过";
            case "refused" -> "已驳回";
            case "canceled" -> "已撤销";
            default -> "审批中";
        };
    }

    private static List<String> toList(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o != null && !String.valueOf(o).isBlank()) {
                    out.add(String.valueOf(o));
                }
            }
        }
        return out;
    }

    /** 附件字段要的是对象数组：[{"fileId":"..."}] */
    private static String attachJson(List<String> ids) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("{\"fileId\":\"").append(ids.get(i)).append("\"}");
        }
        return sb.append("]").toString();
    }

    private static String toJsonArray(List<String> ids) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("\"").append(ids.get(i)).append("\"");
        }
        return sb.append("]").toString();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
