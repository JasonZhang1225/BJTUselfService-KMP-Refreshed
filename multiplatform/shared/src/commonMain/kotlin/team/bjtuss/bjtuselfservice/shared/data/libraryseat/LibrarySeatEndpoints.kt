package team.bjtuss.bjtuselfservice.shared.data.libraryseat

/**
 * 自习室座位系统（wfw.bjtu.edu.cn）协议常量。
 *
 * 2026 年学校启用新的图书馆选座系统（与微信解耦，可直接通过统一身份认证 SSO 登录）：
 * 1. `GET /reserve/front/third/apps/seat/index?fidEnc=...` 未登录时会 302 到
 *    `opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0&refer=...`；
 * 2. 经由 `sso.bjtu.edu.cn/sso/login`（复用已有 SSO 会话或凭据 SM2 登录）→
 *    `opac.bjtu.edu.cn/OAuth2/bjtu/cas/index` → `/OAuth2/bjtu/cas/login` →
 *    带回 `data/time/enc` 落回 `wfw.bjtu.edu.cn` 建立会话 Cookie；
 * 3. 查询默认自动执行；预约、取消、签到、暂离、退座等写操作必须由用户在界面显式确认后才发起。
 */
object LibrarySeatEndpoints {
    const val ORIGIN = "https://wfw.bjtu.edu.cn"
    const val BASE = "$ORIGIN/reserve"

    /** 北京交通大学图书馆在座位系统中的固定机构标识（公开页面 URL 参数，不含个人身份信息）。 */
    const val FID_ENC = "c46c3509f846a4b9"

    /** 北京交通大学机构编号（用于官方 `in/room` 在馆校验）。 */
    const val BJTU_DEPT_ID = 24676L

    /** 浏览器与 App 入口页；未登录时会自动跳转到图书馆 CAS 认证链。 */
    const val SEAT_INDEX_URL = "$BASE/front/third/apps/seat/index?fidEnc=$FID_ENC"

    /** 区域列表页（Referer 来源）。 */
    const val SEAT_LIST_PAGE_URL = "$BASE/front/third/apps/seat/list?fidEnc=$FID_ENC"

    /** 预约记录页（Referer 来源），页面提供「全部 / 待履约 / 已履约 / 已取消 / 违约」五个分页。 */
    const val RESERVE_LIST_PAGE_URL = "$BASE/front/third/apps/seat/reserve/list?deptIdEnc=$FID_ENC"

    /**
     * 个人预约记录列表（只读 GET，`indexId` 游标分页）。
     *
     * 参数：`indexId`（第一页 0，下一页为上一页最后一条 `id`）、`pageSize`、`type`
     * （-1 全部、0 待履约、2 已履约、7 已取消、8 违约）、`fidEnc`、`showQrCode`。
     */
    const val RESERVE_LIST_API = "$BASE/data/apps/seat/reservelist"

    /** 单条预约的违约详情（只读 GET，`reserveId`），返回 `data.viLog` 与可选的 `data.reLog`。 */
    const val VIOLATION_DETAIL_API = "$BASE/data/apps/seat/violation"

    /** 当前有效预约与规则配置（`curReserves` / `seatConfig`）。 */
    const val SEAT_INDEX_DATA_API = "$BASE/data/apps/seat/index"

    /** 全馆自习室/研讨室列表（含容量、当前在用数、每周 1–7 时段配置与提前预约天数）。 */
    const val ROOM_LIST_API = "$BASE/data/apps/seat/room/list"

    /** 单间自习室配置与座位属性（电源标签、不可选座位）。 */
    const val ROOM_INFO_API = "$BASE/data/apps/seat/room/info"

    /** 指定房间与时间段的占座明细（每条含 seatNum 与 status：0 待签到、1 使用中、3 暂离、5 监督中）。 */
    const val USED_SEAT_NUMS_API = "$BASE/data/apps/seat/getusedseatnums"

    /** 指定房间的座位网格（坐标 x/y 与门/柱/窗/桌布局元素）。 */
    const val SEAT_GRID_API = "$BASE/data/apps/seat/seatgrid/roomid"

    /** 提交预约（GET，需携带选座页一次性 token 与 `submitVerify` 签名 enc）。 */
    const val SEAT_SUBMIT_API = "$BASE/data/apps/seat/submit"

    /** 取消待履约预约（每日限 3 次、每周限 10 次）。 */
    const val SEAT_CANCEL_API = "$BASE/data/apps/seat/cancel"

    /** 使用中发起暂离（普通 30 分钟，午/晚餐时段 120 分钟）。 */
    const val SEAT_LEAVE_API = "$BASE/data/apps/seat/leave"

    /** 使用中/暂离/被监督退座。 */
    const val SEAT_SIGN_BACK_API = "$BASE/data/apps/seat/signback"

    /** 签到前校验是否存在未签退座位。 */
    const val SEAT_CHECK_EXIST_API = "$BASE/data/apps/seat/check/exist"

    /** 北交大定制（isPosition=8）：校验是否已刷门禁入馆（POST `deptId`、`uid`）。 */
    const val SEAT_IN_ROOM_API = "$BASE/data/apps/seat/in/room"

    /** 签到 / 暂离或被监督后重新落座。 */
    const val SEAT_SIGN_API = "$BASE/data/apps/seat/sign"

    /** 浏览器或选座页直达地址（同时用于提取一次性提交 `token`）。 */
    fun browserRoomSelectUrl(roomId: Long, dayIso: String): String =
        "$BASE/front/third/apps/seat/select?id=$roomId&day=$dayIso&backLevel=2&seatId=0&fidEnc=$FID_ENC"
}
