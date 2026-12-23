# 拼多多金币任务助手 v1.1.4

LibXposed API 102 模块，包名 `com.pdd.task`，作用域 `com.xunmeng.pinduoduo`。
适配拼多多 8.34.0（versionCode 83400）。只在前台运行，不跳页面、不扫描视图、不模拟点击、不静音。

## 直接调用的接口

- `POST /api/viego/high_layer/info`：读取 fortune prompts 中的看视频、睡觉、喝水等状态。
- `POST /api/zook/fortune/god/detail`：读取财神面板任务列表（`result.pendants`，
  任务类型 41046/41127/40009/29000 等），这是任务页“做任务”列表的真实来源。
- `POST /api/ramanujan/prompt/refresh`：一次刷新看视频、看商品视频、看短剧、看直播、喝水任务状态
  （任务类型 7000033/7000253/7000322/7000284/7000034 等）。
- `POST /api/redbull/live/tab/v2/info`（回退 `/api/redbull/live/tab/v2/feeds`）：
  取得视频 feed_id 池，并尽量收集直播 show_id。
- `POST /api/redbull/live/tab/v2/feeds`、`/api/willy/mission/list_v2`：直播任务状态与 feed 兜底。
- 看视频：`POST /api/willy-ms/lucky-cat/operate_v2`
  `operate_type=3, activity_code=lucky_cat, mission_code=watch_video, pet_id=1`。
- 看商品视频：`POST /api/mac/multi/mission/start` → 等待 `browse_seconds` 的前台时间 →
  `POST /api/mac/multi/mission/complete`，带 `request_sn` 和 `scene`。
- 看短剧：等待 `browseTime` 后，用任务里的 `activity_code`、`mission_code` 调
  `POST /api/willy-ms/lucky-cat/operate_v2`。
- 看直播：面板里的 `lucky_cat_mac/view_live_direct`（type 29000，GuideToLive）
  使用 `POST /api/mac/mission/start`（`mission_code`、`channel_id`），前台累计
  浏览 60 秒后调用 `POST /api/mac/mission/complete`，带 `mission_unique_key`
  （优先取任务/start 响应，缺失时用 `uid:mission_code:当天0点毫秒`）。旧的
  `slide_watch_live` 仍按 step 走 `operate_v2`。
- 喝水：`operate_v2` 的 `lucky_cat/drink_make_money`，按 `count_down_ms` 冷却领取；
  附加的 `drink_view_video` 先调 `/api/eric-online/timeline/change_activity`
  切到 `drink_view_video` 时间线，按 H5 的 10 秒周期调用
  `/api/eric-online/timeline/report` 上报观看时长，达到 `count_down_ms` 后调用
  `POST /api/kathy-ms/node/operate`（`force_refresh=true, node=drink_view_video,
  activity_code=drink_view_video, operate_type=achieve_acquire`），最后切回
  `watch_video` 时间线。仅当业务码为 1000000 或 200000403 才算领取成功；
  200000407 记为未就绪并继续下一轮。
- 每日签到：面板 type 41180 / `lucky_cat/active_sign_7days`。当状态为 `NORMAL`、
  当天尚未领取且不在退避期时，前台调用
  `POST /api/willy-ms/lucky-cat/operate_v2`，请求体为
  `page_from=909, front_end_type=h5, tab_id=1, activity_code=lucky_cat,
  mission_code=active_sign_7days, pet_id=1, request_ext={}`（不带 `operate_type`）。
  成功后在本地记录当天日期，避免重复领取；失败按 5 分钟/30 分钟退避。
- 睡觉：`/api/victor/sleep/join` → 按 `need_secs` 累计前台时间逐项提交
  `/api/victor/sleep/video_timeline/submit` → 可领时调用 `/api/victor/sleep/acquire`。
- 看视频金币：`/api/william/pet/draw_coin`，约每 5.2 秒一次。
- 余额：`/api/william/pet/account_balance`。

所有请求使用拼多多自己的 `HttpCall`（`autoAddCommonHeader(true)`、`forceAntiToken(true)`、
`srcPageSn("92009")`），复用应用登录态和签名，不自己计算签名；每次请求前检查拼多多是否在前台。

## 运行逻辑

1. Application/Activity 生命周期判断拼多多是否在前台；后台时 worker 暂停，不发请求。
2. 前台时刷新任务状态和 feed 池；输出 `TASK_SNAPSHOT` 汇总。
3. 商品视频：start 后只用**前台累计时间**等待 browse_seconds，再 complete；
   失败时多加 15 秒后重试，成功后按 next_time_ms 安排下一轮。
4. 短剧/商品视频/直播/喝水/看视频/签到/睡觉/画金币依照各自截止时间独立调度；
   跨时间等待只累加前台时间，后台不推进。
   睡觉任务的 `need_secs` 是**每段提交后的额外等待秒数**（不是从加入时累计），
   每次提交成功后重新开始计这一段的前台时间。
   `status=3`（可领取）时 `joined=false`，因此 `victor/sleep/acquire` 独立于
   时间线提交判断，不再因为未处于“参与中”而漏领。
   看视频任务以服务器返回的 `status` 为准，不再用 `upper_limit/count` 提前封顶。
5. 离开前台立即停止；回到前台继续。所有失败独立退避，不影响其它任务。
6. 不处理拼单/下单、邀请、提现、现金签到、补贴金领取等非金币或交易任务。

## 日志

tag `PDDCoinTask`，自动导出到 `Download/PDD-GoldHelper/pddcoin-task-export.log`（MediaStore，可能被系统命名成 `.log.txt`）。
内部文件：`/data/data/com.xunmeng.pinduoduo/files/pddcoin-task.log`。

关键日志：`TASK_SNAPSHOT`、`DETAIL_TASKS`、`DETAIL_TASK_LIST`、`SLEEP_STATE`、
`GOODS_START/GOODS_OK/GOODS_FAIL`、
`DRAMA_WAIT/DRAMA_OK/DRAMA_FAIL`、
`LIVE_START/LIVE_START_RES/LIVE_OK/LIVE_FAIL`、`LIVE_STEP`、
`DRINK_OK/DRINK_FAIL`、`DRINKVIDEO_TIMELINE/DRINKVIDEO_REPORT/
DRINKVIDEO_OK/DRINKVIDEO_NOT_READY/DRINKVIDEO_FAIL`、
`SLEEP_JOIN/SLEEP_SUBMIT/SLEEP_ACQUIRE`、
`SIGN_REQ/SIGN_OK/SIGN_FAIL`、
`OPERATE_OK/FAIL`、`DRAW_OK/FAIL`、`BALANCE`、`STATE`。

## 构建

在 Linux 或 WSL 下使用 JDK 17、Python 3 和 Android SDK。安装 Android 35 平台，将 Build Tools 中的 `aapt`、`zipalign` 和 `apksigner` 加入 `PATH`。从 LibXposed API 102 的 AAR 中解压出 `classes.jar`。

在仓库根目录执行以下命令，路径按本机实际位置填写。

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
export LIBXPOSED_JAR="$HOME/libxposed/classes.jar"
export D8="$ANDROID_HOME/build-tools/35.0.0/lib/d8.jar"
sh build.sh
# build/pdd-coin-task-v1.1.4.apk
```

`D8` 也可指向独立的 R8 JAR。默认使用 `$ANDROID_HOME/platforms/android-35/android.jar`，可通过 `ANDROID_JAR` 覆盖。若资源打包需要单独的平台文件，可将 `AAPT_JAR` 指向 Android 33 的 `android.jar`，脚本也会将它用作 D8 的平台库。

### 签名

默认生成或复用 `build/pddtask.keystore`，使用公开的调试密码，仅供本地测试。正式构建请通过环境变量传入已有的 `KEYSTORE` 路径、`KEY_ALIAS` 和 `STORE_PASSWORD`。私钥密码与密钥库密码不同时，另设 `KEY_PASSWORD`。脚本签名后会运行 `apksigner verify`。

覆盖安装需要沿用原签名密钥。请单独备份密钥，勿将密钥和密码提交到仓库。

版本修复记录见 [CHANGELOG.md](CHANGELOG.md)。
