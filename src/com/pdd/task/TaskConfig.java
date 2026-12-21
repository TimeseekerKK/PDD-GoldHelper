package com.pdd.task;

final class TaskConfig {
    static final String TAG = "PDDCoinTask";
    static final String PKG = "com.xunmeng.pinduoduo";

    static final String HIGH_LAYER_INFO =
            "https://api.pinduoduo.com/api/viego/high_layer/info";
    static final String FORTUNE_GOD_DETAIL =
            "https://api.pinduoduo.com/api/zook/fortune/god/detail";
    static final String LIVE_TAB_INFO =
            "https://api.pinduoduo.com/api/redbull/live/tab/v2/info";
    static final String LIVE_TAB_FEEDS =
            "https://api.pinduoduo.com/api/redbull/live/tab/v2/feeds";
    static final String OPERATE_V2 =
            "https://api.pinduoduo.com/api/willy-ms/lucky-cat/operate_v2";
    static final String PROMPT_REFRESH =
            "https://api.pinduoduo.com/api/ramanujan/prompt/refresh";
    static final String DRAW_COIN =
            "https://api.pinduoduo.com/api/william/pet/draw_coin";
    static final String ACCOUNT_BALANCE =
            "https://api.pinduoduo.com/api/william/pet/account_balance";
    static final String MAC_MISSION_START =
            "https://api.pinduoduo.com/api/mac/multi/mission/start";
    static final String MAC_MISSION_COMPLETE =
            "https://api.pinduoduo.com/api/mac/multi/mission/complete";
    static final String MAC_MISSION_START_SINGLE =
            "https://api.pinduoduo.com/api/mac/mission/start";
    static final String MAC_MISSION_COMPLETE_SINGLE =
            "https://api.pinduoduo.com/api/mac/mission/complete";
    static final String KATHY_NODE_OPERATE =
            "https://api.pinduoduo.com/api/kathy-ms/node/operate";
    static final String TIMELINE_CHANGE =
            "https://api.pinduoduo.com/api/eric-online/timeline/change_activity";
    static final String TIMELINE_REPORT =
            "https://api.pinduoduo.com/api/eric-online/timeline/report";
    static final String WILLY_MISSION_LIST =
            "https://api.pinduoduo.com/api/willy/mission/list_v2";
    static final String SLEEP_JOIN =
            "https://api.pinduoduo.com/api/victor/sleep/join";
    static final String SLEEP_TIMELINE_SUBMIT =
            "https://api.pinduoduo.com/api/victor/sleep/video_timeline/submit";
    static final String SLEEP_ACQUIRE =
            "https://api.pinduoduo.com/api/victor/sleep/acquire";

    // Foreground worker timings.
    static final long FOREGROUND_POLL_MS = 1000L;
    static final long DRAW_PERIOD_MS = 5200L;
    static final long OPERATE_GAP_MS = 6500L;
    static final long MISSION_REFRESH_MS = 120000L;
    static final long TASK_REFRESH_MS = 60000L;
    static final long FEED_REFRESH_MS = 600000L;
    static final long BALANCE_REFRESH_MS = 30000L;
    static final long BACKOFF_MIN_MS = 5000L;
    static final long BACKOFF_MAX_MS = 300000L;
    static final long SIGN_RETRY_MIN_MS = 300000L;
    static final long SIGN_RETRY_MAX_MS = 1800000L;
}
