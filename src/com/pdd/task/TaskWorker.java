package com.pdd.task;

import android.os.SystemClock;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Single background worker; it only calls APIs while Pinduoduo is in the foreground. */
final class TaskWorker {
    private static volatile boolean started;

    private TaskWorker() {
    }

    static synchronized void start() {
        if (started) return;
        started = true;
        Thread t = new Thread(TaskWorker::loop, "PDDCoinTaskWorker");
        t.setDaemon(true);
        t.start();
        TaskLog.log("STATE", "worker thread started");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static boolean ok(JSONObject root) {
        return root != null
                && root.optBoolean("success", false)
                && root.optInt("error_code", 1000000) == 1000000;
    }

    private static String errText(JSONObject root) {
        if (root == null) return "null";
        int code = root.optInt("error_code", -1);
        String msg = root.optString("error_msg", "");
        if (msg == null) msg = "";
        return "code=" + code + " msg=" + TaskLog.trunc(msg, 200);
    }

    private static int rewardCount(JSONObject resp) {
        JSONObject r = resp == null ? null : resp.optJSONObject("result");
        if (r == null) return 0;
        int v = TaskApi.intOf(r, "reward_count", Integer.MIN_VALUE);
        if (v == Integer.MIN_VALUE) v = TaskApi.intOf(r, "rewardCount", 0);
        return Math.max(0, v);
    }

    private static int amountOf(JSONObject o) {
        if (o == null) return 0;
        int v = TaskApi.intOf(o, "amount", Integer.MIN_VALUE);
        if (v == Integer.MIN_VALUE) v = TaskApi.intOf(o, "count", Integer.MIN_VALUE);
        if (v == Integer.MIN_VALUE) v = TaskApi.intOf(o, "reward_count", Integer.MIN_VALUE);
        if (v == Integer.MIN_VALUE) v = TaskApi.intOf(o, "rewardCount", Integer.MIN_VALUE);
        return Math.max(0, v == Integer.MIN_VALUE ? 0 : v);
    }

    /** rewardCount plus reward_info.amount / kathy resultReward.details. */
    private static int taskReward(JSONObject resp) {
        int v = rewardCount(resp);
        if (v > 0) return v;
        JSONObject result = resp == null ? null : resp.optJSONObject("result");
        if (result != null) {
            String[] keys = {"reward_info", "current_reward_info", "rewardInfo",
                    "currentRewardInfo", "resultReward", "result_reward"};
            for (String k : keys) {
                JSONObject x = result.optJSONObject(k);
                if (x == null) continue;
                org.json.JSONArray details = null;
                try {
                    details = x.optJSONArray("details");
                } catch (Throwable ignored) {
                }
                if (details != null && details.length() > 0) {
                    JSONObject d = details.optJSONObject(0);
                    if (d != null) {
                        JSONObject para = d.optJSONObject("rewardPara");
                        if (para == null) para = d.optJSONObject("reward_para");
                        int n = amountOf(para);
                        if (n > 0) return n;
                    }
                }
                int n = amountOf(x);
                if (n > 0) return n;
            }
        }
        JSONObject rr = resp == null ? null : resp.optJSONObject("resultReward");
        if (rr != null) {
            JSONObject d = null;
            try {
                org.json.JSONArray details = rr.optJSONArray("details");
                if (details != null && details.length() > 0) d = details.optJSONObject(0);
            } catch (Throwable ignored) {
            }
            if (d != null) {
                JSONObject para = d.optJSONObject("rewardPara");
                if (para == null) para = d.optJSONObject("reward_para");
                int n = amountOf(para);
                if (n > 0) return n;
            }
        }
        return 0;
    }

    private static boolean kathyAcquired(JSONObject resp) {
        if (!ok(resp)) return false;
        JSONObject result = resp.optJSONObject("result");
        if (result == null || !result.has("code")) return true;
        int code = TaskApi.intOf(result, "code", -1);
        return code == 1000000 || code == 200000403;
    }

    private static int goodsFinishedReward(JSONObject vm) {
        if (vm == null) return 0;
        JSONObject r = vm.optJSONObject("finished_reward_info");
        if (r == null) r = vm.optJSONObject("finishedRewardInfo");
        if (r == null) return 0;
        int v = TaskApi.intOf(r, "reward_count", Integer.MIN_VALUE);
        if (v == Integer.MIN_VALUE) v = TaskApi.intOf(r, "rewardCount", 0);
        return Math.max(0, v);
    }

    private static long goodsNextTime(JSONObject vm, long now) {
        if (vm == null) return 0L;
        long next = TaskApi.longOf(vm, "next_time_ms", TaskApi.longOf(vm, "nextTimeMs", 0L));
        if (next <= 0L) return 0L;
        if (next < 1000000000000L) next = now + next;
        return next;
    }

    private static void loop() {
        List<String> feeds = new ArrayList<>();
        List<String> shows = new ArrayList<>();
        RewardTasks.Snapshot snap = new RewardTasks.Snapshot();
        RewardTasks.SleepInfo sleep = new RewardTasks.SleepInfo();

        long nextRefreshAt = 0L;
        long nextFeedsAt = 0L;
        long nextWatchAt = 0L;
        long nextDrawAt = 0L;
        long nextBalanceAt = 0L;
        int feedIndex = 0;
        int showIndex = 0;
        int liveFeedIndex = 0;
        int drawSeq = 0;
        int drawOk = 0;
        int drawFail = 0;

        long fgMs = 0L;
        long lastMono = SystemClock.elapsedRealtime();
        boolean wasForeground = false;
        int watchFail = 0;

        // goods/video states
        boolean goodsActive = false;
        RewardTasks.Mission goodsActiveMission = null;
        String goodsReqSn = "";
        long goodsDoneFg = 0L;
        long goodsNextAt = 0L;
        int goodsFail = 0;

        // short-drama state
        boolean dramaArmed = false;
        long dramaStartFg = 0L;
        long dramaNextAt = 0L;

        // live state
        boolean liveArmed = false;
        long liveLastActionFg = 0L;
        long liveNextAt = 0L;
        boolean liveNoFeedLogged = false;
        boolean liveDirectStarted = false;
        long liveDirectStartFg = 0L;
        long liveDirectNextAt = 0L;
        String liveDirectMission = "";
        String liveDirectKey = "";
        int liveDirectFail = 0;

        // drink and drink-video states
        long drinkNextAt = 0L;
        long drinkBackoffAt = 0L;
        boolean drinkVideoArmed = false;
        long drinkVideoStartFg = 0L;
        long drinkVideoNeedMs = 60000L;
        int drinkVideoReportedMs = 0;
        long drinkVideoNextAt = 0L;

        // sleep state
        long sleepKnownBatch = 0L;
        long sleepStartFg = 0L;
        boolean sleepJoinAttempted = false;
        String sleepLastSubmitted = "";
        long sleepNextAt = 0L;
        long sleepAcquireBackoff = 0L;

        // daily sign-in state
        int signFail = 0;
        long signNextAt = 0L;
        long signDoneDayStart = 0L;

        while (true) {
            try {
                long mono = SystemClock.elapsedRealtime();
                long now = System.currentTimeMillis();
                boolean fg = Fg.isForeground();
                long delta = mono - lastMono;
                lastMono = mono;

                if (fg && !wasForeground) {
                    wasForeground = true;
                    TaskLog.log("STATE", "foreground: worker active");
                    if (nextRefreshAt > now + 2000L) nextRefreshAt = now + 2000L;
                } else if (!fg && wasForeground) {
                    wasForeground = false;
                    TaskLog.log("STATE", "background: worker paused");
                }
                if (fg) fgMs += Math.max(0L, delta);

                if (!fg) {
                    sleep(800L);
                    continue;
                }

                boolean did = false;

                // 1) Refresh all task states from PDD's own task APIs.
                if (now >= nextRefreshAt) {
                    String feedHint = feeds.isEmpty() ? null : feeds.get(0);
                    RewardTasks.Snapshot fresh = TaskApi.fetchSnapshot(feedHint);
                    if (fresh != null) {
                        snap = fresh;
                        TaskApi.mergeSleep(fresh.sleep, sleep);
                        if (sleep.present && sleep.batchId > 0L
                                && sleepKnownBatch != sleep.batchId) {
                            sleepKnownBatch = sleep.batchId;
                            sleepStartFg = fgMs;
                            sleepJoinAttempted = false;
                            sleepLastSubmitted = "";
                            sleepNextAt = 0L;
                            sleepAcquireBackoff = 0L;
                            TaskLog.log("SLEEP_STATE", "batch=" + sleep.batchId
                                    + " desc=" + sleep.batchDesc
                                    + " status=" + sleep.status
                                    + " tasks=" + sleep.tasks.size());
                        }
                        if (snap.goods != null && snap.goods.nextTimeMs > now) {
                            goodsNextAt = Math.max(goodsNextAt, snap.goods.nextTimeMs);
                        }
                        if (snap.drink != null && snap.drink.hasCountDown
                                && snap.drink.countDownAtMs > now) {
                            drinkNextAt = Math.max(drinkNextAt, snap.drink.countDownAtMs);
                        }
                    }
                    nextRefreshAt = now + TaskConfig.TASK_REFRESH_MS;
                    did = true;
                }

                // 2) Feed pool used by draw_coin, watch_video and live.
                if (feeds.isEmpty() || now >= nextFeedsAt) {
                    String hint = feeds.isEmpty() ? null : feeds.get(0);
                    RewardTasks.FeedPool pool = TaskApi.fetchFeeds(hint);
                    feeds = pool.feeds;
                    shows = pool.shows;
                    feedIndex = 0;
                    showIndex = 0;
                    liveFeedIndex = 0;
                    nextFeedsAt = (feeds.isEmpty() && shows.isEmpty())
                            ? now + 60000L : now + TaskConfig.FEED_REFRESH_MS;
                    did = true;
                }

                // 3) 看商品视频：start -> wait browse_seconds -> complete.
                if (goodsActive) {
                    if (fgMs >= goodsDoneFg && now >= goodsNextAt) {
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.completeGoodsMission(
                                goodsActiveMission, goodsReqSn);
                        if (ok(resp)) {
                            JSONObject vm = TaskApi.goodsViewMission(resp);
                            int reward = goodsFinishedReward(vm);
                            long nextMs = goodsNextTime(vm, now);
                            goodsNextAt = nextMs > now ? nextMs : now + 5000L;
                            TaskLog.log("GOODS_OK", "reward=" + reward
                                    + " request_sn=" + goodsReqSn
                                    + " next=" + (nextMs > now ? nextMs - now : 5000L) + "ms");
                            goodsActive = false;
                            goodsFail = 0;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                        } else {
                            goodsFail++;
                            TaskLog.log("GOODS_FAIL", errText(resp));
                            if (goodsFail <= 3) {
                                goodsDoneFg = fgMs + 15000L;
                                goodsNextAt = now + 5000L;
                            } else {
                                goodsActive = false;
                                goodsFail = 0;
                                goodsNextAt = now + 30000L;
                                nextRefreshAt = Math.min(nextRefreshAt, now + 5000L);
                            }
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    }
                } else if (snap.goods != null) {
                    RewardTasks.Mission g = snap.goods;
                    int done = Math.max(g.acquireTimes, g.achieveTimes);
                    boolean under = g.upperLimit <= 0 || done < g.upperLimit;
                    boolean statusOk = g.status.isEmpty() || "NORMAL".equals(g.status);
                    if (under && statusOk && now >= goodsNextAt && now >= g.nextTimeMs) {
                        String sn = TaskApi.goodsRequestSn(g);
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.startGoodsMission(g, sn);
                        if (ok(resp)) {
                            JSONObject vm = TaskApi.goodsViewMission(resp);
                            boolean available = vm == null
                                    || !vm.has("available") || vm.optBoolean("available", true);
                            if (available) {
                                goodsActiveMission = RewardTasks.Snapshot.copy(g);
                                goodsActiveMission.requestSn = sn;
                                goodsReqSn = sn;
                                int browse = vm == null ? g.browseSeconds
                                        : TaskApi.intOf(vm, "browse_seconds",
                                        TaskApi.intOf(vm, "browseSeconds", g.browseSeconds));
                                if (browse <= 0) browse = 60;
                                // 服务端在 60 秒边界上偶尔仍判“未达到完成条件”，
                                // 多留 5 秒再 complete，避免一次无谓失败。
                                goodsDoneFg = fgMs + browse * 1000L + 5000L;
                                goodsActive = true;
                                goodsFail = 0;
                                if (vm != null) {
                                    String nextSn = TaskApi.strOf(vm,
                                            "next_request_sn",
                                            TaskApi.strOf(vm, "nextRequestSn", ""));
                                    if (!nextSn.isEmpty()) g.nextRequestSn = nextSn;
                                }
                                TaskLog.log("GOODS_START", "sn=" + sn
                                        + " wait=" + browse + "s");
                            } else {
                                goodsNextAt = now + 30000L;
                                nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                                TaskLog.log("GOODS_NA", "not available");
                            }
                        } else {
                            TaskLog.log("GOODS_START_FAIL", errText(resp));
                            goodsNextAt = now + 30000L;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    }
                }

                // 4) 看短剧：server exposes a browseTime, then claim via operate_v2.
                if (snap.drama != null) {
                    RewardTasks.Mission d = snap.drama;
                    boolean eligible = (d.status.isEmpty() || "NORMAL".equals(d.status))
                            && !d.activityCode.isEmpty() && !d.missionCode.isEmpty();
                    if (!eligible) {
                        dramaArmed = false;
                    } else if (!dramaArmed) {
                        dramaArmed = true;
                        dramaStartFg = fgMs;
                        dramaNextAt = 0L;
                        TaskLog.log("DRAMA_WAIT", "browse=" + d.browseSeconds
                                + "s code=" + d.missionCode);
                    } else if (now >= dramaNextAt
                            && fgMs - dramaStartFg >= Math.max(1, d.browseSeconds) * 1000L + 1000L) {
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.claimDramaMission(d);
                        if (ok(resp)) {
                            int reward = rewardCount(resp);
                            TaskLog.log("DRAMA_OK", "reward=" + reward);
                            dramaArmed = false;
                            dramaNextAt = now + 5000L;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                        } else {
                            TaskLog.log("DRAMA_FAIL", errText(resp));
                            dramaNextAt = now + 15000L;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    }
                } else {
                    dramaArmed = false;
                }

                // 5) 看直播：
                //    view_live_direct 是 MAC 单任务：/api/mac/mission/start ->
                //    前台累计浏览时间 -> /api/mac/mission/complete；
                //    slide_watch_live 才走 operate_v2 分段上报。
                if (snap.live != null) {
                    RewardTasks.Mission l = snap.live;
                    boolean direct = "view_live_direct".equals(l.missionCode)
                            || "lucky_cat_mac".equals(l.activityCode);
                    boolean directUnder = l.upperLimit <= 0
                            || Math.max(l.acquireTimes, l.achieveTimes) < l.upperLimit;
                    boolean eligible = !"DONE".equals(l.status)
                            && !l.activityCode.isEmpty() && !l.missionCode.isEmpty()
                            && (!direct || directUnder);
                    if (!eligible) {
                        liveArmed = false;
                        liveDirectStarted = false;
                    } else if (direct) {
                        if (!liveDirectMission.equals(l.missionCode)) {
                            liveDirectMission = l.missionCode;
                            liveDirectStarted = false;
                            liveDirectStartFg = 0L;
                            liveDirectNextAt = 0L;
                            liveDirectKey = "";
                            liveDirectFail = 0;
                        }
                        int browse = l.browseSeconds <= 0 ? 60 : l.browseSeconds;
                        if (!liveDirectStarted) {
                            if (now >= liveDirectNextAt) {
                                if (!Fg.isForeground()) continue;
                                // 每次重新 start 都丢弃旧 key，避免跨天复用昨天的 unique_key。
                                liveDirectKey = "";
                                JSONObject resp = TaskApi.startLiveDirectMission(l);
                                if (ok(resp)) {
                                    liveDirectStarted = true;
                                    liveDirectStartFg = fgMs;
                                    liveDirectNextAt = 0L;
                                    liveDirectFail = 0;
                                    String key = TaskApi.liveDirectKeyOf(resp);
                                    if (!key.isEmpty()) liveDirectKey = key;
                                    String src = !key.isEmpty() ? "resp"
                                            : (!l.uniqueKey.isEmpty() ? "task" : "fallback");
                                    TaskLog.log("LIVE_START", "mission=" + l.missionCode
                                            + " browse=" + browse + "s key=" + src);
                                    TaskLog.log("LIVE_START_RES",
                                            TaskLog.trunc(
                                                    TaskLog.redactLiveText(resp.toString()), 1200));
                                } else {
                                    TaskLog.log("LIVE_START_FAIL", errText(resp));
                                    liveDirectNextAt = now + 60000L;
                                }
                                did = true;
                                now = System.currentTimeMillis();
                            }
                        } else if (now >= liveDirectNextAt
                                && fgMs - liveDirectStartFg >= browse * 1000L + 1000L) {
                            if (!Fg.isForeground()) continue;
                            String key = liveDirectKey;
                            if (key.isEmpty() && !l.uniqueKey.isEmpty()) key = l.uniqueKey;
                            if (key.isEmpty()) key = TaskApi.fallbackLiveDirectKey(l.missionCode);
                            if (key.isEmpty()) {
                                TaskLog.log("LIVE_NO_UID", "uniqueKey unavailable");
                                liveDirectNextAt = now + 300000L;
                            } else {
                                JSONObject resp = TaskApi.completeLiveDirectMission(l, key);
                                if (ok(resp)) {
                                    int reward = taskReward(resp);
                                    TaskLog.log("LIVE_OK", "reward=" + reward
                                            + " direct=1 key="
                                            + TaskLog.trunc(TaskLog.maskLiveKey(key), 80));
                                    TaskLog.log("LIVE_DONE_RES",
                                            TaskLog.trunc(
                                                    TaskLog.redactLiveText(resp.toString()), 1000));
                                    liveDirectStarted = false;
                                    liveDirectFail = 0;
                                    liveDirectNextAt = now + 600000L;
                                    snap.live = null;
                                    nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                                } else {
                                    liveDirectFail++;
                                    TaskLog.log("LIVE_FAIL", "direct try=" + liveDirectFail
                                            + " " + errText(resp));
                                    liveDirectNextAt = now + 60000L;
                                    nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                                    if (liveDirectFail >= 3) {
                                        liveDirectStarted = false;
                                        liveDirectFail = 0;
                                        liveDirectStartFg = 0L;
                                    }
                                }
                            }
                            did = true;
                            now = System.currentTimeMillis();
                        }
                    } else {
                        String liveFeed = "";
                        if (!shows.isEmpty()) {
                            if (showIndex >= shows.size()) showIndex = 0;
                            liveFeed = shows.get(showIndex);
                        } else if (!feeds.isEmpty()) {
                            if (liveFeedIndex >= feeds.size()) liveFeedIndex = 0;
                            liveFeed = feeds.get(liveFeedIndex);
                        }
                        if (liveFeed.isEmpty()) {
                            if (!liveNoFeedLogged) {
                                liveNoFeedLogged = true;
                                TaskLog.log("LIVE_NO_FEED", "shows=" + shows.size()
                                        + " feeds=" + feeds.size());
                            }
                            liveNextAt = now + 60000L;
                        } else {
                            liveNoFeedLogged = false;
                            if (!liveArmed) {
                                liveArmed = true;
                                liveLastActionFg = fgMs;
                                liveNextAt = 0L;
                                TaskLog.log("LIVE_WAIT", "steps=" + l.curStep + "/"
                                        + l.totalStep + " per=" + l.perVideoSec
                                        + "s feed=" + liveFeed);
                            } else if (now >= liveNextAt
                                    && fgMs - liveLastActionFg
                                    >= Math.max(1, l.perVideoSec) * 1000L + 1000L) {
                                boolean finalStep = l.totalStep <= 0
                                        || l.curStep + 1 >= l.totalStep;
                                if (!Fg.isForeground()) continue;
                                JSONObject resp = TaskApi.operateLiveMission(
                                        l, liveFeed, finalStep);
                                if (ok(resp)) {
                                    JSONObject result = resp.optJSONObject("result");
                                    int reward = result == null ? 0
                                            : TaskApi.intOf(result, "reward_count",
                                            TaskApi.intOf(result, "rewardCount", 0));
                                    JSONObject nm = TaskApi.newMissionOf(resp);
                                    if (nm == null) {
                                        if (finalStep) {
                                            snap.live = null;
                                        } else {
                                            l.curStep++;
                                        }
                                    } else {
                                        RewardTasks.Mission updated = RewardTasks.Snapshot.copy(l);
                                        TaskApi.fillMission(nm, updated);
                                        snap.live = updated;
                                        l = updated;
                                    }
                                    liveLastActionFg = fgMs;
                                    if (finalStep) {
                                        liveNextAt = now + 300000L;
                                        TaskLog.log("LIVE_OK", "reward=" + reward
                                                + " code=" + l.missionCode);
                                        nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                                    } else {
                                        liveNextAt = 0L;
                                        TaskLog.log("LIVE_STEP", "reward=" + reward
                                                + " step=" + l.curStep + "/" + l.totalStep);
                                    }
                                } else {
                                    TaskLog.log("LIVE_FAIL", errText(resp));
                                    liveLastActionFg = fgMs;
                                    liveNextAt = now + 30000L;
                                    if (!shows.isEmpty()) {
                                        showIndex = (showIndex + 1) % shows.size();
                                    } else if (!feeds.isEmpty()) {
                                        liveFeedIndex = (liveFeedIndex + 1) % feeds.size();
                                    }
                                    nextRefreshAt = Math.min(nextRefreshAt, now + 5000L);
                                }
                                did = true;
                                now = System.currentTimeMillis();
                            }
                        }
                    }
                } else {
                    liveArmed = false;
                    liveDirectStarted = false;
                }

                // 6) 喝水赚钱：NORMAL -> claim; COUNTDOWN -> wait for countDownAt.
                if (snap.drink != null) {
                    RewardTasks.Mission d = snap.drink;
                    long due = drinkNextAt;
                    if (d.hasCountDown && d.countDownAtMs > due) due = d.countDownAtMs;
                    boolean under = d.upperLimit <= 0
                            || Math.max(d.acquireTimes, d.achieveTimes) < d.upperLimit;
                    boolean normal = d.status.isEmpty() || "NORMAL".equals(d.status);
                    boolean coolingDue = d.hasCountDown && now >= due;
                    boolean allowed = !"DONE".equals(d.status) && (normal || coolingDue);
                    if (under && allowed && now >= due && now >= drinkBackoffAt) {
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.claimDrinkMission(d);
                        if (ok(resp)) {
                            int reward = rewardCount(resp);
                            TaskApi.applyNewMission(d, resp);
                            long nd = d.hasCountDown && d.countDownAtMs > now
                                    ? d.countDownAtMs : now + 60000L;
                            drinkNextAt = nd;
                            drinkBackoffAt = 0L;
                            TaskLog.log("DRINK_OK", "reward=" + reward
                                    + " next=" + Math.max(0L, nd - now) + "ms"
                                    + " a=" + d.acquireTimes + "/" + d.upperLimit);
                            nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                        } else {
                            TaskLog.log("DRINK_FAIL", errText(resp));
                            drinkBackoffAt = now + 60000L;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    }
                }

                // 7) 喝水任务附带的看视频奖励（服务器有下发时才做）。
                //    H5 会先把当前时间线切到 drink_view_video，每 10 秒通过
                //    /eric-online/timeline/report 上报观看时长，倒计时结束后再调
                //    /kathy-ms/node/operate（achieve_acquire）。
                if (snap.drinkVideo != null) {
                    RewardTasks.Mission d = snap.drinkVideo;
                    boolean eligible = (d.status.isEmpty() || "NORMAL".equals(d.status))
                            && !d.activityCode.isEmpty() && !d.missionCode.isEmpty();
                    if (!eligible) {
                        if (drinkVideoArmed) {
                            TaskApi.restoreWatchTimeline();
                            TaskLog.log("DRINKVIDEO_RESTORE", "screen=watch_video reason=ineligible");
                        }
                        drinkVideoArmed = false;
                    } else if (!drinkVideoArmed) {
                        if (now >= drinkVideoNextAt) {
                            if (!Fg.isForeground()) continue;
                            JSONObject tl = TaskApi.enterDrinkTimeline();
                            if (ok(tl)) {
                                drinkVideoArmed = true;
                                drinkVideoStartFg = fgMs;
                                drinkVideoNeedMs = d.countdownMs > 0
                                        ? d.countdownMs : 60000L;
                                if (drinkVideoNeedMs < 10000L) drinkVideoNeedMs = 10000L;
                                drinkVideoReportedMs = 0;
                                drinkVideoNextAt = 0L;
                                TaskLog.log("DRINKVIDEO_WAIT", "need="
                                        + (drinkVideoNeedMs / 1000L) + "s");
                                TaskLog.log("DRINKVIDEO_TIMELINE", "screen=drink_view_video ok");
                            } else {
                                TaskLog.log("DRINKVIDEO_TIMELINE_FAIL", errText(tl));
                                drinkVideoNextAt = now + 60000L;
                            }
                            did = true;
                            now = System.currentTimeMillis();
                        }
                    } else {
                        long elapsedFg = fgMs - drinkVideoStartFg;
                        int due = (int) (elapsedFg / 10000L) * 10000;
                        while (drinkVideoReportedMs + 10000 <= due
                                && drinkVideoReportedMs < drinkVideoNeedMs) {
                            if (!Fg.isForeground()) break;
                            JSONObject rep = TaskApi.reportDrinkWatch(10000L);
                            drinkVideoReportedMs += 10000;
                            if (ok(rep)) {
                                TaskLog.log("DRINKVIDEO_REPORT", "ok ms="
                                        + drinkVideoReportedMs);
                            } else {
                                TaskLog.log("DRINKVIDEO_REPORT_FAIL", errText(rep));
                            }
                            did = true;
                            now = System.currentTimeMillis();
                        }
                        if (fgMs - drinkVideoStartFg >= drinkVideoNeedMs + 1000L
                                && drinkVideoReportedMs >= drinkVideoNeedMs) {
                            if (!Fg.isForeground()) continue;
                            JSONObject resp = TaskApi.claimDrinkVideoMission(d);
                            TaskApi.restoreWatchTimeline();
                            TaskLog.log("DRINKVIDEO_RESTORE", "screen=watch_video");
                            if (kathyAcquired(resp)) {
                                int reward = taskReward(resp);
                                TaskLog.log("DRINKVIDEO_OK", "reward=" + reward
                                        + " raw=" + TaskLog.trunc(resp.toString(), 800));
                                drinkVideoArmed = false;
                                drinkVideoNextAt = now + 60000L;
                                nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                            } else {
                                if (ok(resp)) {
                                    int code = TaskApi.intOf(
                                            resp.optJSONObject("result"), "code", -1);
                                    TaskLog.log("DRINKVIDEO_NOT_READY", "code=" + code
                                            + " raw=" + TaskLog.trunc(resp.toString(), 700));
                                } else {
                                    TaskLog.log("DRINKVIDEO_FAIL", errText(resp));
                                }
                                drinkVideoArmed = false;
                                drinkVideoNextAt = now + 60000L;
                                nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                            }
                            did = true;
                            now = System.currentTimeMillis();
                        }
                    }
                } else {
                    if (drinkVideoArmed) {
                        TaskApi.restoreWatchTimeline();
                        TaskLog.log("DRINKVIDEO_RESTORE", "screen=watch_video reason=gone");
                    }
                    drinkVideoArmed = false;
                }

                // 8) 睡觉赚钱：join -> timeline submits -> next-day acquire.
                if (sleep.present && sleep.batchId > 0L) {
                    if (sleepKnownBatch != sleep.batchId) {
                        sleepKnownBatch = sleep.batchId;
                        sleepStartFg = fgMs;
                        sleepJoinAttempted = false;
                        sleepLastSubmitted = "";
                        sleepNextAt = 0L;
                        sleepAcquireBackoff = 0L;
                    }
                    boolean joined = sleep.joined()
                            || (sleepJoinAttempted && sleepKnownBatch == sleep.batchId);
                    if (!joined && sleep.canJoin() && now >= sleepNextAt) {
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.joinSleep(sleep);
                        if (ok(resp)) {
                            TaskApi.readSleepInfo(resp, sleep);
                            sleepJoinAttempted = true;
                            sleepStartFg = fgMs;
                            sleepLastSubmitted = "";
                            sleepNextAt = now + 1500L;
                            TaskLog.log("SLEEP_JOIN", "batch=" + sleep.batchId
                                    + " status=" + sleep.status);
                            nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                        } else {
                            TaskLog.log("SLEEP_JOIN_FAIL", errText(resp));
                            sleepNextAt = now + 60000L;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    } else if (joined) {
                        sleepJoinAttempted = true;
                        if (sleepStartFg <= 0L) sleepStartFg = fgMs;
                        String cur = sleep.currentTaskId;
                        if (!cur.isEmpty() && !cur.equals(sleepLastSubmitted)
                                && now >= sleepNextAt) {
                            long need = Math.max(1, sleep.currentNeedSecs) * 1000L + 1000L;
                            if (fgMs - sleepStartFg >= need) {
                                if (!Fg.isForeground()) continue;
                                JSONObject resp = TaskApi.submitSleepTimeline(sleep, cur);
                                if (ok(resp)) {
                                    int reward = sleep.currentReward;
                                    sleepLastSubmitted = cur;
                                    TaskApi.readSleepInfo(resp, sleep);
                                    // Each timeline step needs its own need_secs of
                                    // additional foreground time; restart the interval.
                                    sleepStartFg = fgMs;
                                    sleepNextAt = now + 1500L;
                                    TaskLog.log("SLEEP_SUBMIT", "task=" + cur
                                            + " reward=" + reward
                                            + " next=" + sleep.currentTaskId
                                            + " need=" + sleep.currentNeedSecs + "s");
                                    nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                                } else {
                                    TaskLog.log("SLEEP_SUBMIT_FAIL", "task=" + cur + " "
                                            + errText(resp));
                                    sleepNextAt = now + 60000L;
                                    nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                                }
                                did = true;
                                now = System.currentTimeMillis();
                            }
                        }
                    }
                    // status=3（可领取）时 joined=false，acquire 必须独立于
                    // 提交时间线之外判断，否则永远不会领取睡觉奖励。
                    if (sleep.canAcquire() && now >= sleepAcquireBackoff
                            && (sleep.acquireMs <= 0L || now >= sleep.acquireMs)) {
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.acquireSleep(sleep);
                        if (ok(resp)) {
                            TaskLog.log("SLEEP_ACQUIRE", "ok batch=" + sleep.batchId);
                            TaskApi.readSleepInfo(resp, sleep);
                            sleepAcquireBackoff = now + 600000L;
                            nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                        } else {
                            TaskLog.log("SLEEP_ACQUIRE_FAIL", errText(resp));
                            sleepAcquireBackoff = now + 600000L;
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    }
                }

                // 8.5) 每日签到活动 active_sign_7days：每天只领一次。
                if (snap.sign != null) {
                    RewardTasks.Mission sg = snap.sign;
                    long dayStart = TaskApi.shanghaiDayStartMs();
                    if ("NORMAL".equals(sg.status)
                            && dayStart != signDoneDayStart
                            && now >= signNextAt) {
                        if (!Fg.isForeground()) continue;
                        JSONObject resp = TaskApi.claimActiveSignMission(sg);
                        if (ok(resp)) {
                            int reward = taskReward(resp);
                            TaskLog.log("SIGN_OK", "reward=" + reward
                                    + " raw=" + TaskLog.trunc(resp.toString(), 1000));
                            signDoneDayStart = dayStart;
                            signFail = 0;
                            TaskApi.applyNewMission(sg, resp);
                            nextRefreshAt = Math.min(nextRefreshAt, now + 3000L);
                        } else {
                            signFail++;
                            TaskLog.log("SIGN_FAIL", "try=" + signFail + " "
                                    + errText(resp));
                            signNextAt = now + (signFail >= 3
                                    ? TaskConfig.SIGN_RETRY_MAX_MS
                                    : TaskConfig.SIGN_RETRY_MIN_MS);
                            nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                        }
                        did = true;
                        now = System.currentTimeMillis();
                    }
                }

                // 9) Existing lucky_cat/watch_video task.
                if (snap.watch != null && "NORMAL".equals(snap.watch.status)
                        && now >= nextWatchAt) {
                    RewardTasks.Mission w = snap.watch;
                    String feed = feeds.isEmpty() ? "" : feeds.get(feedIndex);
                    if (!Fg.isForeground()) continue;
                    JSONObject resp = TaskApi.operateWatchVideo(w, feed);
                    if (ok(resp)) {
                        JSONObject result = resp.optJSONObject("result");
                        int reward = result == null ? 0
                                : TaskApi.intOf(result, "reward_count", 0);
                        JSONObject nm = TaskApi.newMissionOf(resp);
                        int before = w.acquireTimes;
                        if (nm != null) {
                            String mc = TaskApi.strOf(nm, "mission_code",
                                    TaskApi.strOf(nm, "missionCode", ""));
                            if (!mc.isEmpty() && !"watch_video".equals(mc)) {
                                snap.watch = null;
                                nextRefreshAt = Math.min(nextRefreshAt, now + 10000L);
                            } else {
                                TaskApi.applyNewMission(w, nm);
                            }
                        } else {
                            w.acquireTimes++;
                            w.achieveTimes++;
                        }
                        TaskLog.log("OPERATE_OK", "reward=" + reward
                                + " acquire " + before + " -> "
                                + (snap.watch == null ? "other" : snap.watch.acquireTimes)
                                + " status="
                                + (snap.watch == null ? "other" : snap.watch.status));
                        watchFail = 0;
                        nextWatchAt = now + TaskConfig.OPERATE_GAP_MS;
                    } else {
                        watchFail++;
                        TaskLog.log("OPERATE_FAIL", "try=" + watchFail + " " + errText(resp));
                        nextWatchAt = now + (watchFail >= 3 ? 300000L : 30000L);
                        nextRefreshAt = Math.min(nextRefreshAt, now + 5000L);
                        if (!feeds.isEmpty()) feedIndex = (feedIndex + 1) % feeds.size();
                    }
                    did = true;
                    now = System.currentTimeMillis();
                }

                // 10) draw_coin, existing frequent coin source.
                if (!feeds.isEmpty() && now >= nextDrawAt) {
                    if (feedIndex >= feeds.size()) feedIndex = 0;
                    String rid = System.currentTimeMillis() + "_" + (++drawSeq);
                    if (!Fg.isForeground()) continue;
                    JSONObject resp = TaskApi.drawCoin(feeds.get(feedIndex), rid);
                    if (ok(resp)) {
                        JSONObject result = resp.optJSONObject("result");
                        int coin = result == null ? 0 : result.optInt("draw_coin", 0);
                        int total = result == null ? 0 : result.optInt("current_coin", 0);
                        boolean reach = result != null && result.optBoolean("reach_limit", false);
                        boolean can = result == null || result.optBoolean("can_draw", true);
                        drawOk++;
                        drawFail = 0;
                        if (drawOk <= 5 || drawOk % 20 == 0) {
                            TaskLog.log("DRAW_OK", "coin=" + coin + " total=" + total
                                    + " reach=" + reach + " can=" + can + " #" + drawOk);
                        }
                        nextDrawAt = (reach || !can) ? now + 30000L
                                : now + TaskConfig.DRAW_PERIOD_MS;
                        feedIndex = (feedIndex + 1) % feeds.size();
                    } else {
                        drawFail++;
                        if (drawFail <= 3 || drawFail % 10 == 0) {
                            TaskLog.log("DRAW_FAIL", "#" + drawFail + " " + errText(resp));
                        }
                        nextDrawAt = now + (drawFail >= 3 ? 300000L : 15000L);
                        feedIndex = (feedIndex + 1) % feeds.size();
                    }
                    did = true;
                }

                // 11) balance log.
                if (now >= nextBalanceAt) {
                    if (!Fg.isForeground()) continue;
                    JSONObject bal = TaskApi.accountBalance();
                    if (bal != null) {
                        JSONObject result = bal.optJSONObject("result");
                        TaskLog.log("BALANCE", result == null
                                ? TaskLog.trunc(bal.toString(), 400)
                                : "current_coin=" + result.optInt("current_coin", -1)
                                + " current_money=" + result.optInt("current_money", -1));
                    }
                    nextBalanceAt = now + 60000L;
                    did = true;
                }

                if (!did) sleep(350L);
                else sleep(80L);
            } catch (Throwable t) {
                TaskLog.log("WORKER_ERR", String.valueOf(t));
                sleep(2000L);
            }
        }
    }
}
