# 更新日志

## v1.1.2（versionCode 4）

适配：拼多多 8.34.0 / LSPosed 2.2.2 / 仅作用域 com.xunmeng.pinduoduo 主进程

### 本版修复（基于 v1.1.1 日志）


#### 1. 看直播任务 view_live_direct（面板 type 29000，GuideToLive）

- 旧版错误地调用 lucky-cat/operate_v2，服务器返回
     500000400“活动太火爆啦，请稍后重试”。
- 改为 H5 实际流程：/api/mac/mission/start（mission_code、channel_id）→
     前台累计浏览 60 秒 → /api/mac/mission/complete
     （mission_code、channel_id、mission_unique_key、page_from=60252）。
- mission_unique_key 优先取任务字段或 start 响应；缺失时使用
     uid:view_live_direct:当天0点毫秒（与直播房间链接中的 key 格式一致）。
- 新增日志：LIVE_START_REQ、LIVE_START、LIVE_START_RES、
     LIVE_DONE_REQ、LIVE_OK、LIVE_START_FAIL、LIVE_FAIL、LIVE_NO_UID。

#### 2. 喝水视频 drink_view_video

- 旧版调用 operate_v2 得到空响应（DRINKVIDEO_HTTP_EMPTY）。
- 改为 H5 的 /api/kathy-ms/node/operate：
     {"force_refresh":true,"node":"drink_view_video",
      "activity_code":"drink_view_video","operate_type":"achieve_acquire"}。
- 仍先在前台累计等待 60 秒再领取；成功后打印服务端响应。

#### 3. 睡觉奖励领取

- 旧版 acquire 被放在 joined 分支内；当 status=3（可领取）时
     joined=false，导致永远不会调用 /api/victor/sleep/acquire。
- 现在 acquire 独立于时间线提交判断，只要 status=3 且到 acquire 时间就领取。
- 时间线每段提交成功后仍会重新开始计算 need_secs 前台等待。

#### 4. 画金币失败退避

- 连续 3 次失败（如 400000001 非法调用）后改为 5 分钟后再试，
     不再每 15 秒持续请求。

### 已验证可用的任务（v1.1.1 日志）

- 看商品视频 video_view：GOODS_OK reward=2500，下一轮约 10 分钟；
- 看短剧 short_play_guide：DRAMA_OK reward=2000；
- 喝水 drink_make_money：DRINK_OK，按 count_down 领取；
- 看视频 watch_video：OPERATE_OK，每次 100/200 金币；
- draw_coin：正常时每 5.2 秒 10 金币；
- 前后台切换：后台 STATE background 暂停，不发请求。恢复后继续。

### 使用

- 安装 v1.1.2 覆盖旧版模块，重启拼多多（或重启手机）使模块重新加载。
- 仅在拼多多处于前台时运行；不跳页面、不点击、不扫描控件、不静音。
- 保持拼多多前台 3～5 分钟，直播/喝水视频各需要累计 60 秒前台时间。
- 日志：Download/DSH-Go/pddcoin-task-export.log（系统可能自动编号为 .log.txt）。

### 重点排查日志

DETAIL_TASK_LIST、TASK_SNAPSHOT、LIVE_START_REQ、LIVE_START、LIVE_START_RES、
LIVE_DONE_REQ、LIVE_OK、LIVE_FAIL、DRINKVIDEO_REQ、DRINKVIDEO_OK/FAIL、
SLEEP_STATE、SLEEP_SUBMIT、SLEEP_ACQUIRE、OPERATE_OK/FAIL、GOODS_OK、DRAMA_OK。
