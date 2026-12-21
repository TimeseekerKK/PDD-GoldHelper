package com.pdd.task;

import java.util.ArrayList;
import java.util.List;

/** State containers for the daily coin tasks outside lucky-cat/watch_video. */
final class RewardTasks {
    static final class Mission {
        String activityCode = "";
        String missionCode = "";
        String status = "";
        String requestSn = "";
        String nextRequestSn = "";
        String scene = "";
        String uniqueKey = "";
        int count;
        int upperLimit;
        int acquireTimes;
        int achieveTimes;
        int stage;
        int browseSeconds;
        int curStep;
        int totalStep;
        int perVideoSec = 5;
        int rewardType;
        long nextTimeMs;
        long countdownMs;
        long countDownAtMs;
        boolean hasCountDown;

        int watchTimesLeft() {
            if (count <= 0 || upperLimit <= 0) return 0;
            int total = Math.max(1, upperLimit / count);
            return Math.max(0, total - Math.max(acquireTimes, achieveTimes));
        }
    }

    static final class SleepItem {
        String taskId = "";
        int needSecs;
        int rewardCount;
        int status;
    }

    static final class SleepInfo {
        boolean present;
        long batchId;
        long acquireMs;
        int activityType;
        String status = "";
        String batchDesc = "";
        String currentTaskId = "";
        int currentNeedSecs;
        int currentReward;
        final List<SleepItem> tasks = new ArrayList<>();

        boolean joined() {
            return "2".equals(status) || batchDesc.contains("参与中");
        }

        boolean canJoin() {
            if (present && batchId <= 0) return false;
            if (joined()) return false;
            if ("3".equals(status) || "4".equals(status) || "DONE".equalsIgnoreCase(status)) {
                return false;
            }
            return batchDesc.contains("可参与") || "1".equals(status)
                    || (status.isEmpty() && !tasks.isEmpty());
        }

        boolean canAcquire() {
            return "3".equals(status);
        }
    }

    static final class FeedPool {
        final List<String> feeds = new ArrayList<>();
        final List<String> shows = new ArrayList<>();
    }

    static final class Snapshot {
        Mission watch;
        Mission watchFromPrompt;
        Mission goods;
        Mission drama;
        Mission live;
        Mission drink;
        Mission drinkVideo;
        Mission sign;
        final SleepInfo sleep = new SleepInfo();

        static Mission copy(Mission m) {
            if (m == null) return null;
            Mission c = new Mission();
            c.activityCode = m.activityCode;
            c.missionCode = m.missionCode;
            c.status = m.status;
            c.requestSn = m.requestSn;
            c.nextRequestSn = m.nextRequestSn;
            c.scene = m.scene;
            c.uniqueKey = m.uniqueKey;
            c.count = m.count;
            c.upperLimit = m.upperLimit;
            c.acquireTimes = m.acquireTimes;
            c.achieveTimes = m.achieveTimes;
            c.stage = m.stage;
            c.browseSeconds = m.browseSeconds;
            c.curStep = m.curStep;
            c.totalStep = m.totalStep;
            c.perVideoSec = m.perVideoSec;
            c.rewardType = m.rewardType;
            c.nextTimeMs = m.nextTimeMs;
            c.countdownMs = m.countdownMs;
            c.countDownAtMs = m.countDownAtMs;
            c.hasCountDown = m.hasCountDown;
            return c;
        }
    }

    private RewardTasks() {
    }
}
