package com.pdd.task;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** Direct calls to PDD's coin/task APIs. All requests reuse PDD's own HttpCall. */
final class TaskApi {
    private static final int C_WATCH = 1;
    private static final int C_GOODS = 2;
    private static final int C_DRAMA = 3;
    private static final int C_LIVE = 4;
    private static final int C_DRINK = 5;
    private static final int C_DRINK_VIDEO = 6;
    private static final int C_SIGN = 7;

    private static ClassLoader cl;
    private static volatile int newComerVersion = 2;
    private static long lastPromptFallbackAt;
    private static int detailSeq;
    private static String showHomeId;
    private static String cachedUid;

    private TaskApi() {
    }

    static void init(ClassLoader classLoader) {
        cl = classLoader;
    }

    static String strOf(JSONObject o, String k, String def) {
        if (o == null || !o.has(k) || o.isNull(k)) return def;
        return String.valueOf(o.opt(k));
    }

    static int intOf(JSONObject o, String k, int def) {
        if (o == null || !o.has(k) || o.isNull(k)) return def;
        Object v = o.opt(k);
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (Throwable t) {
            return def;
        }
    }

    static long longOf(JSONObject o, String k, long def) {
        if (o == null || !o.has(k) || o.isNull(k)) return def;
        Object v = o.opt(k);
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (Throwable t) {
            return def;
        }
    }

    private static String pickStr(JSONObject o, String... keys) {
        if (o == null) return "";
        for (String k : keys) {
            if (o.has(k) && !o.isNull(k)) {
                String v = String.valueOf(o.opt(k));
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private static int pickInt(JSONObject o, String... keys) {
        if (o == null) return Integer.MIN_VALUE;
        for (String k : keys) {
            if (o.has(k) && !o.isNull(k)) {
                Object v = o.opt(k);
                if (v instanceof Number) return ((Number) v).intValue();
                try {
                    return Integer.parseInt(String.valueOf(v).trim());
                } catch (Throwable ignored) {
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    private static long pickLong(JSONObject o, String... keys) {
        if (o == null) return Long.MIN_VALUE;
        for (String k : keys) {
            if (o.has(k) && !o.isNull(k)) {
                Object v = o.opt(k);
                if (v instanceof Number) return ((Number) v).longValue();
                try {
                    return Long.parseLong(String.valueOf(v).trim());
                } catch (Throwable ignored) {
                }
            }
        }
        return Long.MIN_VALUE;
    }

    private static JSONObject extOf(JSONObject o) {
        if (o == null) return null;
        JSONObject ext = o.optJSONObject("missionExt");
        if (ext == null) ext = o.optJSONObject("mission_ext");
        return ext;
    }

    private static long epoch(long raw) {
        if (raw <= 0L) return 0L;
        if (raw >= 1000000000000L) return raw;
        return System.currentTimeMillis() + raw;
    }

    static String currentUid() {
        if (cachedUid != null) return cachedUid;
        String v = "";
        try {
            Class<?> c = Class.forName(
                    "com.xunmeng.pinduoduo.adapter_sdk.utils.PDDUser", false, cl);
            Object r = c.getMethod("getUserUid").invoke(null);
            if (r != null) v = String.valueOf(r).trim();
            if (v.isEmpty()) {
                r = c.getMethod("getLastUserId").invoke(null);
                if (r != null) v = String.valueOf(r).trim();
            }
        } catch (Throwable t) {
            TaskLog.log("UID_ERR", String.valueOf(t));
        }
        if (!v.isEmpty()) cachedUid = v;
        return v;
    }

    static long shanghaiDayStartMs() {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    static String fallbackLiveDirectKey(String missionCode) {
        String uid = currentUid();
        if (uid.isEmpty()) return "";
        String mc = missionCode == null || missionCode.isEmpty()
                ? "view_live_direct" : missionCode;
        return uid + ":" + mc + ":" + shanghaiDayStartMs();
    }

    static String liveDirectKeyOf(JSONObject root) {
        if (root == null) return "";
        String[] keys = {"mission_unique_key", "missionUniqueKey", "unique_key", "uniqueKey"};
        JSONObject result = root.optJSONObject("result");
        String v = "";
        if (result != null) {
            v = pickStr(result, keys);
            JSONObject mi = result.optJSONObject("missionInfo");
            if (mi == null) mi = result.optJSONObject("mission_info");
            if (v.isEmpty() && mi != null) v = pickStr(mi, keys);
        }
        if (v.isEmpty()) v = pickStr(root, keys);
        return v;
    }

    private static int timelineSeq;

    private static JSONObject changeActivity(String from, String to,
                                             String pageFrom, String pageId,
                                             int tabId, int changeType) {
        try {
            long now = System.currentTimeMillis();
            JSONObject req = new JSONObject();
            req.put("page_from", pageFrom);
            req.put("front_end_type", "h5");
            req.put("page_id", pageId);
            req.put("tab_id", tabId);
            req.put("request_id", now + "_" + (++timelineSeq));
            req.put("pet_id", 1);
            req.put("change_type", changeType);
            req.put("from", from == null ? "" : from);
            req.put("to", to);
            return post("TIMELINE_CHANGE_HTTP", TaskConfig.TIMELINE_CHANGE, req);
        } catch (Throwable t) {
            TaskLog.log("TIMELINE_CHANGE_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject enterDrinkTimeline() {
        long now = System.currentTimeMillis();
        return changeActivity("", "drink_view_video", "602366",
                "39494_" + now + "_" + homeId().substring(0, 10), -1, 1);
    }

    static JSONObject restoreWatchTimeline() {
        long now = System.currentTimeMillis();
        return changeActivity("drink_view_video", "watch_video", "909",
                "92009_" + now + "_" + homeId().substring(0, 10), 1, 0);
    }

    static JSONObject reportDrinkWatch(long ms) {
        try {
            long now = System.currentTimeMillis();
            JSONObject req = new JSONObject();
            req.put("page_from", "602366");
            req.put("front_end_type", "h5");
            req.put("page_id", "39494_" + now + "_" + homeId().substring(0, 10));
            req.put("tab_id", -1);
            req.put("request_id", now + "_" + (++timelineSeq));
            req.put("effect_time", ms);
            JSONObject acts = new JSONObject();
            acts.put("drink_view_video", ms);
            req.put("activities", acts);
            req.put("pet_id", 1);
            return post("TIMELINE_REPORT_HTTP", TaskConfig.TIMELINE_REPORT, req);
        } catch (Throwable t) {
            TaskLog.log("TIMELINE_REPORT_ERR", String.valueOf(t));
            return null;
        }
    }

    private static String postRaw(String url, JSONObject body) throws Throwable {
        Class<?> httpCall = Class.forName(
                "com.aimi.android.common.http.HttpCall", false, cl);
        Object builder = httpCall.getMethod("get").invoke(null);
        Class<?> b = builder.getClass();
        b.getMethod("url", String.class).invoke(builder, url);
        b.getMethod("method", String.class).invoke(builder, "POST");
        b.getMethod("params", String.class).invoke(builder, body.toString());
        b.getMethod("autoAddCommonHeader", boolean.class).invoke(builder, true);
        b.getMethod("forceAntiToken", boolean.class).invoke(builder, true);
        b.getMethod("srcPageSn", String.class).invoke(builder, "92009");
        Object call = b.getMethod("build").invoke(builder);
        Object result = httpCall.getMethod("call").invoke(call);
        return result == null ? "" : String.valueOf(result);
    }

    private static JSONObject post(String tag, String url, JSONObject body) {
        try {
            if (!Fg.isForeground()) {
                TaskLog.log("HTTP_SKIP_BG", tag);
                return null;
            }
            String raw = postRaw(url, body);
            if (raw == null || raw.trim().isEmpty()) {
                TaskLog.log(tag + "_EMPTY", url);
                return null;
            }
            try {
                return new JSONObject(raw);
            } catch (Throwable t) {
                TaskLog.log(tag + "_BADJSON", TaskLog.trunc(raw, 1200));
                return null;
            }
        } catch (Throwable t) {
            TaskLog.log(tag + "_ERR", url + " " + t);
            return null;
        }
    }

    private static boolean ok(JSONObject root) {
        return root != null && root.optBoolean("success", false)
                && root.optInt("error_code", 1000000) == 1000000;
    }

    // ------------------------------------------------------------------
    // State refresh
    // ------------------------------------------------------------------

    static RewardTasks.Snapshot fetchSnapshot(String feedHint) {
        RewardTasks.Snapshot s = new RewardTasks.Snapshot();

        JSONObject high = fetchHighLayer();
        if (high != null) {
            JSONObject result = high.optJSONObject("result");
            String data = result == null ? "" : result.optString("data", "");
            if (!data.isEmpty()) {
                try {
                    JSONObject dataObj = new JSONObject(data);
                    collectTasks(dataObj, "", s, 0);
                } catch (Throwable t) {
                    TaskLog.log("MISSION_DATA_ERR", String.valueOf(t));
                }
            }
        }

        JSONObject prompt = fetchPromptTasks();
        if (prompt != null) {
            collectTasks(prompt, "", s, 0);
            TaskLog.log("PROMPT_TASKS", "len=" + String.valueOf(prompt).length()
                    + " " + state(s.goods) + " " + state(s.drama) + " "
                    + state(s.live) + " " + state(s.drink) + " " + state(s.drinkVideo)
                    + " " + state(s.sign));
        }

        JSONObject detail = fetchGodDetail(feedHint);
        if (detail != null) {
            collectTasks(detail, "", s, 0);
            logDetailTaskList(detail);
            TaskLog.log("DETAIL_TASKS", "len=" + detail.toString().length()
                    + " " + state(s.goods) + " " + state(s.drama) + " "
                    + state(s.live) + " " + state(s.drink)
                    + " " + state(s.drinkVideo) + " " + state(s.sign));
        }

        if (s.goods == null && s.drama == null && s.live == null
                && s.drink == null && s.drinkVideo == null && s.sign == null) {
            promptFallback(s);
        }

        if (s.live == null) {
            fetchLiveMissionList(s);
        }

        fillDefaults(s);
        TaskLog.log("TASK_SNAPSHOT", "watch=" + state(s.watch)
                + " goods=" + state(s.goods)
                + " drama=" + state(s.drama)
                + " live=" + state(s.live)
                + " drink=" + state(s.drink)
                + " dv=" + state(s.drinkVideo)
                + " sign=" + state(s.sign)
                + " sleep=" + sleepState(s.sleep));
        return s;
    }

    private static JSONObject fetchGodDetail(String feedHint) {
        try {
            JSONObject req = new JSONObject();
            long now = System.currentTimeMillis();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("page_id", "92009_" + now + "_" + homeId().substring(0, 10));
            req.put("tab_id", 1);
            req.put("request_id", now + "_" + (++detailSeq));
            if (feedHint != null && !feedHint.isEmpty()) req.put("feed_id", feedHint);
            req.put("container_type", 1);
            req.put("view_mode", 0);
            req.put("request_type", 1);
            JSONObject up = new JSONObject();
            up.put("page_from", "909");
            up.put("page_name", "live_tab_h5_high_layer");
            up.put("pet_id", 1);
            up.put("score_limit_text", "");
            up.put("scoring_text", "");
            up.put("big_scoring_text", "");
            up.put("pdd_a_11_y_hover_passthrough", "1");
            req.put("url_param_map", up);
            JSONObject pm = new JSONObject();
            pm.put("material_ids", "[]");
            pm.put("_x_show_home_id", homeId());
            req.put("param_map", pm);
            JSONObject root = post("DETAIL_HTTP", TaskConfig.FORTUNE_GOD_DETAIL, req);
            if (root == null || !ok(root)) {
                TaskLog.log("DETAIL_FAIL", TaskLog.trunc(String.valueOf(root), 600));
                return null;
            }
            return root;
        } catch (Throwable t) {
            TaskLog.log("DETAIL_ERR", String.valueOf(t));
            return null;
        }
    }

    private static String homeId() {
        String id = showHomeId;
        if (id == null || id.length() < 10) {
            StringBuilder b = new StringBuilder(16);
            long v = System.nanoTime() ^ System.currentTimeMillis();
            String abc = "abcdefghijklmnopqrstuvwxyz0123456789";
            for (int i = 0; i < 16; i++) {
                b.append(abc.charAt((int) ((v & 0x7fffffffffffffffL) % abc.length())));
                v = v / 7 + 31 * (i + 1);
            }
            id = b.toString();
            showHomeId = id;
        }
        return id;
    }

    private static void logDetailTaskList(JSONObject detail) {
        try {
            JSONObject result = detail.optJSONObject("result");
            if (result == null) return;
            JSONArray list = result.optJSONArray("pendants");
            if (list == null) {
                TaskLog.log("DETAIL_TASK_LIST", "no pendants keys="
                        + TaskLog.trunc(String.valueOf(result.names()), 300));
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("n=").append(list.length());
            for (int i = 0; i < list.length() && i < 16; i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                JSONObject inner = item.optJSONObject("pendant");
                JSONObject task = inner != null ? inner : item;
                JSONObject m = task.optJSONObject("mission");
                String type = pickStr(task, "type");
                String ac = m == null ? "" : pickStr(m, "activityCode", "activity_code");
                String mc = m == null ? "" : pickStr(m, "missionCode", "mission_code");
                String st = m == null ? "" : pickStr(m, "status");
                int c = m == null ? 0 : intOf(m, "count", 0);
                sb.append(" [t=").append(type).append(",a=").append(ac)
                        .append(",m=").append(mc).append(",s=").append(st)
                        .append(",c=").append(c).append("]");
                if (sb.length() > 1500) break;
            }
            TaskLog.log("DETAIL_TASK_LIST", TaskLog.trunc(sb.toString(), 1700));
        } catch (Throwable t) {
            TaskLog.log("DETAIL_TASK_LIST_ERR", String.valueOf(t));
        }
    }

    private static JSONObject fetchHighLayer() {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("url", "pdd_live_tab_list.html");
            req.put("container_type", 1);
            req.put("enable_retry", false);
            req.put("is_retry", false);
            JSONObject pm = new JSONObject();
            pm.put("short_video_smart_album_impr", false);
            pm.put("phone_sys_teenage", false);
            pm.put("fast_load_tab_pop_lego", true);
            pm.put("fast_load_tab_pop_lego_single", 1);
            req.put("param_map", pm);
            JSONObject root = post("MISSION_HTTP", TaskConfig.HIGH_LAYER_INFO, req);
            if (root == null || !ok(root)) {
                TaskLog.log("MISSION_HTTP_FAIL", TaskLog.trunc(String.valueOf(root), 500));
                return null;
            }
            return root;
        } catch (Throwable t) {
            TaskLog.log("MISSION_ERR", String.valueOf(t));
            return null;
        }
    }

    private static JSONObject fetchPromptTasks() {
        int[] ids = {7000033, 7000011, 7000253, 7000322, 7000284,
                7000034, 7000271, 25000, 41046, 41127, 40009, 29000};
        return promptRefresh(ids, "PROMPT_HTTP");
    }

    private static JSONObject promptRefresh(int[] ids, String tag) {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            req.put("request_type", "full_live");
            req.put("message", "fixed_types_refresh");
            JSONArray types = new JSONArray();
            for (int id : ids) types.put(id);
            req.put("types", types);
            JSONObject up = new JSONObject();
            up.put("page_from", "909");
            up.put("hide_back_button", true);
            up.put("is_create_manually", true);
            up.put("is_inset_webview", true);
            up.put("is_fake_isolate", true);
            up.put("small_live_chart_card_ab", 1);
            up.put("pet_id", 1);
            req.put("url_param_map", up);
            JSONObject pm = new JSONObject();
            pm.put("material_ids", "[]");
            pm.put("pet_id", 1);
            req.put("param_map", pm);
            JSONObject root = post(tag, TaskConfig.PROMPT_REFRESH, req);
            if (root == null || !ok(root)) {
                TaskLog.log(tag + "_FAIL", TaskLog.trunc(String.valueOf(root), 500));
                return null;
            }
            return root;
        } catch (Throwable t) {
            TaskLog.log(tag + "_ERR", String.valueOf(t));
            return null;
        }
    }

    private static void promptFallback(RewardTasks.Snapshot s) {
        long now = System.currentTimeMillis();
        if (now - lastPromptFallbackAt < 600000L) return;
        lastPromptFallbackAt = now;
        int[] ids = {7000253, 7000322, 7000284, 7000034, 7000271, 29000};
        for (int id : ids) {
            JSONObject root = promptRefresh(new int[]{id}, "PROMPT_ONE_" + id);
            if (root != null) collectTasks(root, "", s, 0);
        }
        TaskLog.log("PROMPT_FALLBACK", state(s.goods) + " " + state(s.drama) + " "
                + state(s.live) + " " + state(s.drink));
    }

    private static void fetchLiveMissionList(RewardTasks.Snapshot s) {
        try {
            JSONObject req = new JSONObject();
            req.put("activity_code", "willy_video");
            req.put("mission_code", "slide_watch_live");
            req.put("pet_id", 1);
            JSONObject root = post("LIVELIST_HTTP", TaskConfig.WILLY_MISSION_LIST, req);
            if (root != null) {
                collectTasks(root, "", s, 0);
                TaskLog.log("LIVELIST", TaskLog.trunc(String.valueOf(root), 500));
            }
        } catch (Throwable t) {
            TaskLog.log("LIVELIST_ERR", String.valueOf(t));
        }
    }

    private static String recognizedType(String type) {
        int id;
        try {
            id = Integer.parseInt(type);
        } catch (Throwable t) {
            return "";
        }
        if (id == 7000033 || id == 7000011 || id == 7000253 || id == 7000322
                || id == 7000284 || id == 7000034 || id == 7000271
                || id == 41046 || id == 41127 || id == 40009 || id == 29000
                || id == 25000) {
            return String.valueOf(id);
        }
        return "";
    }

    private static void collectTasks(Object node, String inheritedType,
                                     RewardTasks.Snapshot s, int depth) {
        if (node == null || depth > 18) return;
        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                collectTasks(a.opt(i), inheritedType, s, depth + 1);
            }
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject obj = (JSONObject) node;

        String ownType = recognizedType(pickStr(obj, "type"));
        String ctx = ownType.isEmpty() ? inheritedType : ownType;

        JSONObject mission = obj.optJSONObject("mission");
        if (mission != null) {
            routeMission(mission, ctx, s, obj);
        } else if (looksLikeMission(obj)) {
            routeMission(obj, ctx, s, obj);
        }

        JSONObject sl = obj.optJSONObject("sleep_info");
        if (sl == null) sl = obj.optJSONObject("sleepInfo");
        if (sl != null) mergeSleep(parseSleep(sl, null), s.sleep);

        JSONArray names = obj.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String k = names.optString(i);
            if ("mission".equals(k) || "sleep_info".equals(k) || "sleepInfo".equals(k)) {
                continue;
            }
            Object v = obj.opt(k);
            if (v instanceof JSONObject || v instanceof JSONArray) {
                collectTasks(v, ctx, s, depth + 1);
            }
        }
    }

    private static boolean looksLikeMission(JSONObject o) {
        if (o == null) return false;
        return (o.has("missionCode") || o.has("mission_code"))
                && (o.has("activityCode") || o.has("activity_code"));
    }

    private static void routeMission(JSONObject obj, String type,
                                     RewardTasks.Snapshot s, JSONObject wrapper) {
        if (obj == null) return;
        String ac = pickStr(obj, "activityCode", "activity_code");
        String mc = pickStr(obj, "missionCode", "mission_code");
        int typeId = -1;
        try {
            typeId = Integer.parseInt(type);
        } catch (Throwable ignored) {
        }

        int cat = 0;
        if ("watch_video".equals(mc) || typeId == 7000033) cat = C_WATCH;
        else if ("drink_make_money".equals(mc) || typeId == 7000034
                || typeId == 40009 || typeId == 7000271) cat = C_DRINK;
        else if ("drink_view_video".equals(mc)) cat = C_DRINK_VIDEO;
        else if ("video_view".equals(mc) || ac.contains("commerce_video")
                || typeId == 7000253 || typeId == 41046) cat = C_GOODS;
        else if ("active_sign_7days".equals(mc) || typeId == 41180) cat = C_SIGN;
        else if ("slide_watch_live".equals(mc) || typeId == 7000284 || typeId == 29000) cat = C_LIVE;
        else if (typeId == 7000322 || typeId == 41127) cat = C_DRAMA;
        if (cat == 0) return;

        RewardTasks.Mission m = new RewardTasks.Mission();
        fillMission(obj, m);
        if (wrapper != null) applyWrapperExt(wrapper, m);

        switch (cat) {
            case C_WATCH:
                if (m.activityCode.isEmpty()) m.activityCode = "lucky_cat";
                if (m.missionCode.isEmpty()) m.missionCode = "watch_video";
                if (m.count <= 0) m.count = 100;
                if (m.upperLimit <= 0) m.upperLimit = 600;
                s.watch = m;
                break;
            case C_GOODS:
                if (typeId == 41046 && s.goods != null) break;
                if (m.activityCode.isEmpty()) m.activityCode = "xcs_commerce_video";
                if (m.missionCode.isEmpty()) m.missionCode = "video_view";
                if (m.scene.isEmpty()) m.scene = "xcs_commerce_video";
                if (m.browseSeconds <= 0) m.browseSeconds = 60;
                s.goods = m;
                break;
            case C_DRAMA:
                if (typeId == 41127 && s.drama != null) break;
                if (m.browseSeconds <= 0) m.browseSeconds = 60;
                s.drama = m;
                break;
            case C_LIVE:
                if (typeId == 29000 && s.live != null) break;
                if (m.activityCode.isEmpty()) m.activityCode = "willy_video";
                if (m.missionCode.isEmpty()) m.missionCode = "slide_watch_live";
                if (m.perVideoSec <= 0) m.perVideoSec = 5;
                s.live = m;
                break;
            case C_DRINK:
                if ((typeId == 40009 || typeId == 7000271) && s.drink != null) break;
                if (m.activityCode.isEmpty()) m.activityCode = "lucky_cat";
                if (m.missionCode.isEmpty()) m.missionCode = "drink_make_money";
                s.drink = m;
                parseDrinkExtras(obj, s);
                break;
            case C_DRINK_VIDEO:
                if (m.activityCode.isEmpty()) m.activityCode = "drink_view_video";
                if (m.missionCode.isEmpty()) m.missionCode = "drink_view_video";
                s.drinkVideo = m;
                break;
            case C_SIGN:
                if (typeId == 41180 && s.sign != null) break;
                if (m.activityCode.isEmpty()) m.activityCode = "lucky_cat";
                if (m.missionCode.isEmpty()) m.missionCode = "active_sign_7days";
                s.sign = m;
                break;
            default:
                break;
        }
    }

    private static void parseDrinkExtras(JSONObject obj, RewardTasks.Snapshot s) {
        JSONObject ext = extOf(obj);
        if (ext == null) return;
        String[] keys = {"panel_popup_view_video_mission", "panelPopupViewVideoMission",
                "view_video_mission", "viewVideoMission"};
        for (String k : keys) {
            JSONObject vm = ext.optJSONObject(k);
            if (vm != null) routeMission(vm, "", s, null);
        }
    }

    private static void applyWrapperExt(JSONObject wrapper, RewardTasks.Mission m) {
        if (wrapper == null || m == null) return;
        JSONObject ext = wrapper.optJSONObject("ext");
        if (ext == null) ext = extOf(wrapper);
        if (ext == null) return;
        String v = pickStr(ext, "scene");
        if (!v.isEmpty()) m.scene = v;
        int n = pickInt(ext, "browseTime", "browse_seconds", "browseSeconds");
        if (n != Integer.MIN_VALUE && n > 0) m.browseSeconds = n;
        v = pickStr(ext, "request_sn", "requestSn");
        if (!v.isEmpty() && m.requestSn.isEmpty()) m.requestSn = v;
        v = pickStr(ext, "status");
        if (!v.isEmpty() && m.status.isEmpty()) m.status = v;
        long l = pickLong(ext, "count_down_ms", "countDownMs");
        if (l != Long.MIN_VALUE && l > 0L) {
            m.hasCountDown = true;
            m.countdownMs = l;
            m.countDownAtMs = epoch(l);
        }
    }

    static void fillMission(JSONObject o, RewardTasks.Mission m) {
        if (o == null || m == null) return;
        JSONObject ext = extOf(o);

        String v = pickStr(o, "activityCode", "activity_code");
        if (!v.isEmpty()) m.activityCode = v;
        v = pickStr(o, "missionCode", "mission_code");
        if (!v.isEmpty()) m.missionCode = v;
        v = pickStr(o, "status");
        if (!v.isEmpty()) m.status = v;

        int n = pickInt(o, "count");
        if (n == Integer.MIN_VALUE && ext != null) n = pickInt(ext, "count");
        if (n != Integer.MIN_VALUE) m.count = n;

        n = pickInt(o, "upper_limit", "upperLimit");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "upper_limit", "upperLimit");
        }
        if (n != Integer.MIN_VALUE) m.upperLimit = n;

        n = pickInt(o, "acquire_times", "acquireTimes");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "reward_acquire_times", "rewardAcquireTimes",
                    "acquire_times", "acquireTimes");
        }
        if (n != Integer.MIN_VALUE) m.acquireTimes = n;

        n = pickInt(o, "achieve_times", "achieveTimes");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "achieve_times", "achieveTimes",
                    "reward_acquire_times", "rewardAcquireTimes");
        }
        if (n != Integer.MIN_VALUE) m.achieveTimes = n;

        n = pickInt(o, "stage");
        if (n == Integer.MIN_VALUE && ext != null) n = pickInt(ext, "stage");
        if (n != Integer.MIN_VALUE) m.stage = n;

        n = pickInt(o, "browse_seconds", "browseSeconds", "browseTime", "browse_time");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "browse_seconds", "browseSeconds", "browseTime",
                    "browse_time", "need_watch_secs", "needWatchSecs");
        }
        if (n != Integer.MIN_VALUE) m.browseSeconds = Math.max(0, n);

        n = pickInt(o, "cur_step", "curStep");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "cur_step", "curStep");
        }
        if (n != Integer.MIN_VALUE) m.curStep = Math.max(0, n);

        n = pickInt(o, "total_step", "totalStep");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "total_step", "totalStep");
        }
        if (n != Integer.MIN_VALUE) m.totalStep = Math.max(0, n);

        n = pickInt(o, "per_video_limit_sec", "perVideoLimitSec");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "per_video_limit_sec", "perVideoLimitSec",
                    "watch_time_sec", "watchTimeSec");
        }
        if (n != Integer.MIN_VALUE && n > 0) m.perVideoSec = n;

        n = pickInt(o, "reward_type", "rewardType");
        if (n == Integer.MIN_VALUE && ext != null) {
            n = pickInt(ext, "reward_type", "rewardType");
        }
        if (n != Integer.MIN_VALUE) m.rewardType = n;

        v = pickStr(o, "request_sn", "requestSn", "cur_request_sn", "curRequestSn");
        if (v.isEmpty() && ext != null) {
            v = pickStr(ext, "request_sn", "requestSn", "cur_request_sn", "curRequestSn");
        }
        if (!v.isEmpty()) m.requestSn = v;

        v = pickStr(o, "next_request_sn", "nextRequestSn");
        if (v.isEmpty() && ext != null) {
            v = pickStr(ext, "next_request_sn", "nextRequestSn");
        }
        if (!v.isEmpty()) m.nextRequestSn = v;

        v = pickStr(o, "scene");
        if (v.isEmpty() && ext != null) v = pickStr(ext, "scene");
        if (!v.isEmpty()) m.scene = v;

        v = pickStr(o, "mission_unique_key", "missionUniqueKey");
        if (v.isEmpty() && ext != null) {
            v = pickStr(ext, "mission_unique_key", "missionUniqueKey");
        }
        if (!v.isEmpty()) m.uniqueKey = v;

        long l = pickLong(o, "next_time_ms", "nextTimeMs");
        if (l == Long.MIN_VALUE && ext != null) {
            l = pickLong(ext, "next_time_ms", "nextTimeMs");
        }
        if (l != Long.MIN_VALUE && l > 0L) m.nextTimeMs = epoch(l);

        l = pickLong(o, "count_down_ms", "countDownMs");
        if (l == Long.MIN_VALUE && ext != null) {
            l = pickLong(ext, "count_down_ms", "countDownMs");
        }
        if (l != Long.MIN_VALUE && l > 0L) {
            m.hasCountDown = true;
            m.countdownMs = l;
            m.countDownAtMs = epoch(l);
        }

        String extStatus = ext == null ? "" : pickStr(ext, "status");
        if (!extStatus.isEmpty()) m.status = extStatus;
    }

    private static void fillDefaults(RewardTasks.Snapshot s) {
        if (s.watch != null) {
            if (s.watch.activityCode.isEmpty()) s.watch.activityCode = "lucky_cat";
            if (s.watch.missionCode.isEmpty()) s.watch.missionCode = "watch_video";
            if (s.watch.count <= 0) s.watch.count = 100;
            if (s.watch.upperLimit <= 0) s.watch.upperLimit = 600;
        }
        if (s.goods != null) {
            if (s.goods.activityCode.isEmpty()) s.goods.activityCode = "xcs_commerce_video";
            if (s.goods.missionCode.isEmpty()) s.goods.missionCode = "video_view";
            if (s.goods.scene.isEmpty()) s.goods.scene = "xcs_commerce_video";
            if (s.goods.browseSeconds <= 0) s.goods.browseSeconds = 60;
        }
        if (s.drama != null && s.drama.browseSeconds <= 0) s.drama.browseSeconds = 60;
        if (s.live != null) {
            if (s.live.activityCode.isEmpty()) s.live.activityCode = "willy_video";
            if (s.live.missionCode.isEmpty()) s.live.missionCode = "slide_watch_live";
            if (s.live.perVideoSec <= 0) s.live.perVideoSec = 5;
        }
        if (s.drink != null) {
            if (s.drink.activityCode.isEmpty()) s.drink.activityCode = "lucky_cat";
            if (s.drink.missionCode.isEmpty()) s.drink.missionCode = "drink_make_money";
        }
        if (s.drinkVideo != null) {
            if (s.drinkVideo.activityCode.isEmpty()) s.drinkVideo.activityCode = "drink_view_video";
            if (s.drinkVideo.missionCode.isEmpty()) s.drinkVideo.missionCode = "drink_view_video";
        }
        if (s.sign != null) {
            if (s.sign.activityCode.isEmpty()) s.sign.activityCode = "lucky_cat";
            if (s.sign.missionCode.isEmpty()) s.sign.missionCode = "active_sign_7days";
        }
    }

    // ------------------------------------------------------------------
    // Sleep parsing/merging
    // ------------------------------------------------------------------

    private static RewardTasks.SleepInfo parseSleep(JSONObject info, RewardTasks.SleepInfo target) {
        RewardTasks.SleepInfo s = target == null ? new RewardTasks.SleepInfo() : target;
        s.present = true;
        long batch = pickLong(info, "batchId", "batch_id");
        if (batch != Long.MIN_VALUE && batch > 0L) {
            if (s.batchId != 0L && s.batchId != batch) {
                s.tasks.clear();
                s.currentTaskId = "";
                s.currentNeedSecs = 0;
                s.currentReward = 0;
                s.status = "";
                s.batchDesc = "";
            }
            s.batchId = batch;
        }
        String v = pickStr(info, "batchDesc", "batch_desc");
        if (!v.isEmpty()) s.batchDesc = v;
        v = pickStr(info, "status");
        if (!v.isEmpty()) s.status = v;
        long l = pickLong(info, "acquireMills", "acquire_mills");
        if (l != Long.MIN_VALUE && l > 0L) s.acquireMs = epoch(l);
        int n = pickInt(info, "activityType", "activity_type");
        if (n != Integer.MIN_VALUE) s.activityType = n;

        JSONObject timeline = info.optJSONObject("videoTimeLineTask");
        if (timeline == null) timeline = info.optJSONObject("video_time_line_task");
        if (timeline != null) {
            JSONArray list = timeline.optJSONArray("taskList");
            if (list == null) list = timeline.optJSONArray("task_list");
            if (list != null && list.length() > 0) {
                s.tasks.clear();
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    RewardTasks.SleepItem t = new RewardTasks.SleepItem();
                    t.taskId = pickStr(item, "taskId", "task_id");
                    t.needSecs = intOf(item, "needSecs", intOf(item, "need_secs", 0));
                    t.rewardCount = intOf(item, "rewardCount", intOf(item, "reward_count", 0));
                    t.status = intOf(item, "status", 0);
                    if (!t.taskId.isEmpty()) s.tasks.add(t);
                }
            }
            v = pickStr(timeline, "curTaskId", "cur_task_id");
            if (!v.isEmpty()) s.currentTaskId = v;
            n = intOf(timeline, "curTaskNeedSecs", intOf(timeline, "cur_task_need_secs", -1));
            if (n >= 0) s.currentNeedSecs = n;
            n = intOf(timeline, "curTaskRewardCount", intOf(timeline, "cur_task_reward_count", -1));
            if (n >= 0) s.currentReward = n;
        }

        if (s.currentTaskId.isEmpty()) {
            for (RewardTasks.SleepItem t : s.tasks) {
                if (t.status == 1) {
                    s.currentTaskId = t.taskId;
                    s.currentNeedSecs = t.needSecs;
                    s.currentReward = t.rewardCount;
                    break;
                }
            }
        }
        if (s.currentTaskId.isEmpty() && !s.tasks.isEmpty()) {
            RewardTasks.SleepItem first = s.tasks.get(0);
            if (first.status != 2) {
                s.currentTaskId = first.taskId;
                s.currentNeedSecs = first.needSecs;
                s.currentReward = first.rewardCount;
            }
        }
        if (s.currentTaskId.isEmpty() && !s.tasks.isEmpty()) {
            boolean allDone = true;
            for (RewardTasks.SleepItem t : s.tasks) {
                if (t.status != 2) {
                    allDone = false;
                    break;
                }
            }
            if (!allDone) {
                RewardTasks.SleepItem first = s.tasks.get(0);
                s.currentTaskId = first.taskId;
                s.currentNeedSecs = first.needSecs;
                s.currentReward = first.rewardCount;
            }
        }
        return s;
    }

    static void mergeSleep(RewardTasks.SleepInfo src, RewardTasks.SleepInfo dst) {
        if (src == null || dst == null || !src.present) return;
        if (src.batchId > 0L && dst.batchId != 0L && dst.batchId != src.batchId) {
            dst.tasks.clear();
            dst.currentTaskId = "";
            dst.currentNeedSecs = 0;
            dst.currentReward = 0;
            dst.status = "";
            dst.batchDesc = "";
        }
        if (src.batchId > 0L) dst.batchId = src.batchId;
        if (!src.batchDesc.isEmpty()) dst.batchDesc = src.batchDesc;
        if (!src.status.isEmpty()) dst.status = src.status;
        if (src.acquireMs > 0L) dst.acquireMs = src.acquireMs;
        if (src.activityType != 0) dst.activityType = src.activityType;
        if (!src.tasks.isEmpty()) {
            dst.tasks.clear();
            dst.tasks.addAll(src.tasks);
        }
        if (!src.currentTaskId.isEmpty()) dst.currentTaskId = src.currentTaskId;
        if (src.currentNeedSecs > 0) dst.currentNeedSecs = src.currentNeedSecs;
        if (src.currentReward > 0) dst.currentReward = src.currentReward;
        dst.present = true;
    }

    static void readSleepInfo(JSONObject root, RewardTasks.SleepInfo dst) {
        if (root == null || dst == null) return;
        RewardTasks.Snapshot tmp = new RewardTasks.Snapshot();
        collectTasks(root, "", tmp, 0);
        mergeSleep(tmp.sleep, dst);
    }

    // ------------------------------------------------------------------
    // Daily task actions
    // ------------------------------------------------------------------

    static String goodsRequestSn(RewardTasks.Mission m) {
        if (m == null) return "";
        if (!m.requestSn.isEmpty()) return m.requestSn;
        if (!m.nextRequestSn.isEmpty()) return m.nextRequestSn;
        int step = Math.max(1, Math.max(m.achieveTimes, m.acquireTimes) + 1);
        String day = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        return day + ":" + step;
    }

    static JSONObject startGoodsMission(RewardTasks.Mission m, String requestSn) {
        try {
            JSONObject req = new JSONObject();
            req.put("activity_code", m.activityCode);
            req.put("mission_code", m.missionCode);
            req.put("pet_id", 1);
            req.put("request_sn", requestSn);
            req.put("scene", m.scene);
            TaskLog.log("GOODS_START_REQ", req.toString());
            return post("GOODS_START_HTTP", TaskConfig.MAC_MISSION_START, req);
        } catch (Throwable t) {
            TaskLog.log("GOODS_START_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject completeGoodsMission(RewardTasks.Mission m, String requestSn) {
        try {
            JSONObject req = new JSONObject();
            req.put("activity_code", m.activityCode);
            req.put("mission_code", m.missionCode);
            req.put("pet_id", 1);
            req.put("request_sn", requestSn);
            req.put("scene", m.scene);
            req.put("page_from", "909");
            return post("GOODS_COMPLETE_HTTP", TaskConfig.MAC_MISSION_COMPLETE, req);
        } catch (Throwable t) {
            TaskLog.log("GOODS_COMPLETE_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject startLiveDirectMission(RewardTasks.Mission m) {
        try {
            String mc = m == null || m.missionCode.isEmpty()
                    ? "view_live_direct" : m.missionCode;
            JSONObject req = new JSONObject();
            req.put("mission_code", mc);
            req.put("channel_id", mc);
            TaskLog.log("LIVE_START_REQ", req.toString());
            return post("LIVE_START_HTTP", TaskConfig.MAC_MISSION_START_SINGLE, req);
        } catch (Throwable t) {
            TaskLog.log("LIVE_START_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject completeLiveDirectMission(RewardTasks.Mission m,
                                                String uniqueKey) {
        try {
            String mc = m == null || m.missionCode.isEmpty()
                    ? "view_live_direct" : m.missionCode;
            JSONObject req = new JSONObject();
            req.put("mission_code", mc);
            req.put("mission_unique_key", uniqueKey);
            req.put("channel_id", mc);
            req.put("page_from", "60252");
            TaskLog.log("LIVE_DONE_REQ", TaskLog.trunc(req.toString(), 500));
            return post("LIVE_DONE_HTTP", TaskConfig.MAC_MISSION_COMPLETE_SINGLE, req);
        } catch (Throwable t) {
            TaskLog.log("LIVE_DONE_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject goodsViewMission(JSONObject resp) {
        if (resp == null) return null;
        JSONObject result = resp.optJSONObject("result");
        if (result == null) return null;
        JSONObject vm = result.optJSONObject("view_mission");
        if (vm == null) vm = result.optJSONObject("viewMission");
        return vm;
    }

    static JSONObject claimDramaMission(RewardTasks.Mission m) {
        try {
            if (m == null || m.activityCode.isEmpty() || m.missionCode.isEmpty()) {
                return null;
            }
            JSONObject req = new JSONObject();
            req.put("activity_code", m.activityCode);
            req.put("mission_code", m.missionCode);
            req.put("pet_id", 1);
            req.put("page_from", "909");
            return post("DRAMA_CLAIM_HTTP", TaskConfig.OPERATE_V2, req);
        } catch (Throwable t) {
            TaskLog.log("DRAMA_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject claimActiveSignMission(RewardTasks.Mission m) {
        try {
            if (m == null) return null;
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            req.put("activity_code",
                    m.activityCode.isEmpty() ? "lucky_cat" : m.activityCode);
            req.put("mission_code",
                    m.missionCode.isEmpty() ? "active_sign_7days" : m.missionCode);
            req.put("pet_id", 1);
            req.put("request_ext", new JSONObject());
            TaskLog.log("SIGN_REQ", req.toString());
            return post("SIGN_HTTP", TaskConfig.OPERATE_V2, req);
        } catch (Throwable t) {
            TaskLog.log("SIGN_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject operateLiveMission(RewardTasks.Mission m, String feedId, boolean finalStep) {
        try {
            if (m == null || m.activityCode.isEmpty() || m.missionCode.isEmpty()) {
                return null;
            }
            JSONObject req = new JSONObject();
            req.put("operate_type", finalStep ? "3" : "1");
            req.put("activity_code", m.activityCode);
            req.put("mission_code", m.missionCode);
            req.put("pet_id", 1);
            JSONObject ext = new JSONObject();
            if (feedId != null && !feedId.isEmpty()) ext.put("feed_id", feedId);
            ext.put("skip_check", false);
            ext.put("reward_acquire_times", m.acquireTimes);
            ext.put("cur_step", m.curStep);
            req.put("request_ext", ext);
            return post("LIVE_OP_HTTP", TaskConfig.OPERATE_V2, req);
        } catch (Throwable t) {
            TaskLog.log("LIVE_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject claimDrinkMission(RewardTasks.Mission m) {
        try {
            if (m == null) return null;
            JSONObject req = new JSONObject();
            req.put("page_from", "602366");
            req.put("activity_code", m.activityCode);
            req.put("mission_code", m.missionCode);
            JSONObject ext = new JSONObject();
            ext.put("stage", m.stage);
            req.put("request_ext", ext);
            return post("DRINK_HTTP", TaskConfig.OPERATE_V2, req);
        } catch (Throwable t) {
            TaskLog.log("DRINK_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject claimDrinkVideoMission(RewardTasks.Mission m) {
        try {
            if (m == null) return null;
            JSONObject req = new JSONObject();
            String node = m.missionCode.isEmpty() ? "drink_view_video" : m.missionCode;
            req.put("force_refresh", true);
            req.put("node", node);
            req.put("activity_code", node);
            req.put("operate_type", "achieve_acquire");
            TaskLog.log("DRINKVIDEO_REQ", req.toString());
            return post("DRINKVIDEO_HTTP", TaskConfig.KATHY_NODE_OPERATE, req);
        } catch (Throwable t) {
            TaskLog.log("DRINKVIDEO_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject joinSleep(RewardTasks.SleepInfo s) {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            req.put("activity_type", s.activityType);
            req.put("batch_id", s.batchId);
            return post("SLEEP_JOIN_HTTP", TaskConfig.SLEEP_JOIN, req);
        } catch (Throwable t) {
            TaskLog.log("SLEEP_JOIN_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject submitSleepTimeline(RewardTasks.SleepInfo s, String taskId) {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            req.put("task_id", taskId);
            req.put("activity_type", s.activityType);
            req.put("batch_id", s.batchId);
            return post("SLEEP_SUBMIT_HTTP", TaskConfig.SLEEP_TIMELINE_SUBMIT, req);
        } catch (Throwable t) {
            TaskLog.log("SLEEP_SUBMIT_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject acquireSleep(RewardTasks.SleepInfo s) {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            req.put("activity_type", s.activityType);
            req.put("batch_id", s.batchId);
            return post("SLEEP_ACQUIRE_HTTP", TaskConfig.SLEEP_ACQUIRE, req);
        } catch (Throwable t) {
            TaskLog.log("SLEEP_ACQUIRE_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject operateWatchVideo(RewardTasks.Mission m, String feedId) {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            req.put("operate_type", "3");
            req.put("activity_code", "lucky_cat");
            req.put("mission_code", "watch_video");
            req.put("pet_id", 1);
            JSONObject ext = new JSONObject();
            ext.put("reward_acquire_times", m.acquireTimes);
            ext.put("cur_step", m.curStep);
            if (feedId != null && !feedId.isEmpty()) ext.put("feed_id", feedId);
            req.put("request_ext", ext);
            req.put("has_achieve_times", m.achieveTimes);
            return post("OPERATE_HTTP", TaskConfig.OPERATE_V2, req);
        } catch (Throwable t) {
            TaskLog.log("OPERATE_ERR", String.valueOf(t));
            return null;
        }
    }

    static void applyNewMission(RewardTasks.Mission target, JSONObject resp) {
        JSONObject result = resp == null ? null : resp.optJSONObject("result");
        JSONObject nm = result == null ? null : result.optJSONObject("new_mission");
        if (nm == null && result != null) nm = result.optJSONObject("newMission");
        if (nm != null && target != null) fillMission(nm, target);
    }

    static JSONObject newMissionOf(JSONObject resp) {
        JSONObject result = resp == null ? null : resp.optJSONObject("result");
        if (result == null) return null;
        JSONObject nm = result.optJSONObject("new_mission");
        if (nm == null) nm = result.optJSONObject("newMission");
        return nm;
    }

    static JSONObject drawCoin(String feedId, String requestId) {
        try {
            JSONObject req = new JSONObject();
            req.put("scroll_draw_coin", false);
            req.put("new_comer_version", newComerVersion);
            req.put("feed_id", feedId);
            req.put("record_watch_only", false);
            req.put("page_from", "909");
            req.put("reach_limit", false);
            req.put("request_id", requestId);
            req.put("front_end_type", "lego");
            req.put("feed_type", 1);
            JSONObject root = post("DRAW_HTTP", TaskConfig.DRAW_COIN, req);
            if (root != null) {
                JSONObject result = root.optJSONObject("result");
                if (result != null) {
                    int v = intOf(result, "new_comer_version", newComerVersion);
                    if (v > 0) newComerVersion = v;
                }
            }
            return root;
        } catch (Throwable t) {
            TaskLog.log("DRAW_ERR", String.valueOf(t));
            return null;
        }
    }

    static JSONObject accountBalance() {
        try {
            JSONObject req = new JSONObject();
            req.put("page_from", "909");
            req.put("front_end_type", "h5");
            req.put("tab_id", 1);
            return post("BALANCE_HTTP", TaskConfig.ACCOUNT_BALANCE, req);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Feed/show pool
    // ------------------------------------------------------------------

    static RewardTasks.FeedPool fetchFeeds(String feedHint) {
        RewardTasks.FeedPool pool = new RewardTasks.FeedPool();
        Set<String> seenFeeds = new HashSet<>();
        Set<String> seenShows = new HashSet<>();
        try {
            JSONObject req = new JSONObject();
            req.put("url", "pdd_live_tab_list.html");
            req.put("list_id", listId());
            req.put("page_from", "909");
            JSONObject rd = new JSONObject();
            rd.put("has_red_dot", false);
            rd.put("red_dot_list", new JSONArray());
            req.put("red_dot_request", rd);
            req.put("bottom_tab_bar_style", 1);
            req.put("request_type", 0);
            req.put("enable_high_layer_api", true);
            JSONObject pm = new JSONObject();
            pm.put("new_structure", true);
            pm.put("rt_request_init", true);
            pm.put("rt_use_local_cache", true);
            pm.put("list_id_alienation", true);
            pm.put("phone_sys_teenage", false);
            req.put("param_map", pm);
            if (feedHint != null && !feedHint.isEmpty()) {
                req.put("_lttr_head_id", feedHint);
            }
            JSONObject root = post("LIVEINFO_HTTP", TaskConfig.LIVE_TAB_INFO, req);
            if (root != null) {
                collectFeedIds(root, pool.feeds, seenFeeds, 0);
                collectShowIds(root, pool.shows, seenShows, 0);
            }
            if (pool.feeds.isEmpty()) {
                List<Integer> tabIds = new ArrayList<>();
                tabIds.add(1);
                if (root != null) collectTabIds(root, tabIds, new HashSet<Integer>(), 0);
                if (tabIds.size() > 8) tabIds = new ArrayList<>(tabIds.subList(0, 8));
                for (int tabId : tabIds) {
                    if (!pool.feeds.isEmpty() && !pool.shows.isEmpty()) break;
                    JSONObject freq = new JSONObject();
                    freq.put("list_id", listId());
                    freq.put("page_from", "909");
                    freq.put("request_type", 0);
                    freq.put("url", "pdd_live_tab_list.html");
                    freq.put("tab_id", tabId);
                    JSONObject fres = post("LIVEFEEDS_HTTP", TaskConfig.LIVE_TAB_FEEDS, freq);
                    if (fres != null) {
                        collectFeedIds(fres, pool.feeds, seenFeeds, 0);
                        collectShowIds(fres, pool.shows, seenShows, 0);
                    }
                }
            }
        } catch (Throwable t) {
            TaskLog.log("FEEDS_ERR", String.valueOf(t));
        }
        if (pool.feeds.size() > 120) {
            pool.feeds.subList(120, pool.feeds.size()).clear();
        }
        if (pool.shows.size() > 60) {
            pool.shows.subList(60, pool.shows.size()).clear();
        }
        TaskLog.log("FEEDS", "feeds=" + pool.feeds.size() + " shows=" + pool.shows.size()
                + (pool.feeds.isEmpty() ? "" : " first=" + pool.feeds.get(0))
                + (pool.shows.isEmpty() ? "" : " show=" + pool.shows.get(0)));
        return pool;
    }

    private static String listId() {
        try {
            Class<?> c = Class.forName(
                    "com.xunmeng.pdd_av_foundation.pdd_live_tab.util.LiveTabUtil",
                    false, cl);
            Method d = c.getDeclaredMethod("d");
            d.setAccessible(true);
            Object v = d.invoke(null);
            if (v != null) return String.valueOf(v);
        } catch (Throwable ignored) {
        }
        return String.format(Locale.US, "%010x", (System.currentTimeMillis() & 0xffffffffL))
                .substring(0, 10);
    }

    private static void collectTabIds(Object o, List<Integer> out, Set<Integer> seen, int depth) {
        if (o == null || depth > 24 || out.size() >= 12) return;
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) {
                collectTabIds(a.opt(i), out, seen, depth + 1);
            }
            return;
        }
        if (!(o instanceof JSONObject)) return;
        JSONObject obj = (JSONObject) o;
        JSONArray names = obj.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String k = names.optString(i);
            Object v = obj.opt(k);
            String lk = k.toLowerCase(Locale.US);
            if (lk.equals("tab_id") || lk.equals("tabid")) {
                int id;
                try {
                    id = v instanceof Number ? ((Number) v).intValue()
                            : Integer.parseInt(String.valueOf(v));
                } catch (Throwable t) {
                    id = -1;
                }
                if (id >= 0 && !seen.contains(id)) {
                    seen.add(id);
                    out.add(id);
                    if (out.size() >= 12) return;
                }
            } else if (v instanceof JSONObject || v instanceof JSONArray) {
                collectTabIds(v, out, seen, depth + 1);
            }
        }
    }

    private static void collectFeedIds(Object o, List<String> out, Set<String> seen, int depth) {
        if (o == null || depth > 24 || out.size() >= 200) return;
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) {
                collectFeedIds(a.opt(i), out, seen, depth + 1);
            }
            return;
        }
        if (!(o instanceof JSONObject)) return;
        JSONObject obj = (JSONObject) o;
        JSONArray names = obj.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String k = names.optString(i);
            Object v = obj.opt(k);
            String lk = k.toLowerCase(Locale.US);
            if (lk.equals("feed_id") || lk.equals("feedid")) {
                String id = String.valueOf(v);
                if (id.length() >= 6 && id.length() <= 32 && !seen.contains(id)) {
                    seen.add(id);
                    out.add(id);
                }
            } else if (v instanceof JSONObject || v instanceof JSONArray) {
                collectFeedIds(v, out, seen, depth + 1);
            }
        }
    }

    private static void collectShowIds(Object o, List<String> out, Set<String> seen, int depth) {
        if (o == null || depth > 24 || out.size() >= 100) return;
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) {
                collectShowIds(a.opt(i), out, seen, depth + 1);
            }
            return;
        }
        if (!(o instanceof JSONObject)) return;
        JSONObject obj = (JSONObject) o;
        JSONArray names = obj.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String k = names.optString(i);
            Object v = obj.opt(k);
            String lk = k.toLowerCase(Locale.US);
            if (lk.equals("show_id") || lk.equals("showid")) {
                String id = String.valueOf(v);
                if (id.length() >= 6 && id.length() <= 64 && !seen.contains(id)) {
                    seen.add(id);
                    out.add(id);
                }
            } else if (v instanceof JSONObject || v instanceof JSONArray) {
                collectShowIds(v, out, seen, depth + 1);
            }
        }
    }

    // ------------------------------------------------------------------
    // Logging helpers
    // ------------------------------------------------------------------

    private static String state(RewardTasks.Mission m) {
        if (m == null) return "-";
        return m.missionCode + "/" + (m.status.isEmpty() ? "?" : m.status)
                + "/a=" + m.acquireTimes + "/ach=" + m.achieveTimes
                + "/c=" + m.count + "/u=" + m.upperLimit
                + "/step=" + m.curStep + "-" + m.totalStep
                + (m.browseSeconds > 0 ? "/browse=" + m.browseSeconds : "")
                + (m.hasCountDown ? "/cd=" + m.countDownAtMs : "")
                + (m.nextTimeMs > 0 ? "/next=" + m.nextTimeMs : "")
                + (m.requestSn.isEmpty() ? "" : "/sn=" + m.requestSn);
    }

    private static String sleepState(RewardTasks.SleepInfo s) {
        if (s == null || !s.present) return "-";
        return "batch=" + s.batchId + "/status=" + (s.status.isEmpty() ? "?" : s.status)
                + "/desc=" + s.batchDesc + "/tasks=" + s.tasks.size()
                + "/cur=" + s.currentTaskId + "(" + s.currentNeedSecs + "s)"
                + "/acquire=" + s.acquireMs;
    }
}
