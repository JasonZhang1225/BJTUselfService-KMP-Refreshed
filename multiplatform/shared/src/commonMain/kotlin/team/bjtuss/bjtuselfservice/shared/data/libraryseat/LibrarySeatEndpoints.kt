package team.bjtuss.bjtuselfservice.shared.data.libraryseat

/**
 * 图书馆座位系统（wfw.bjtu.edu.cn）只读协议常量。
 *
 * 2026 年学校启用新的图书馆选座系统（与微信解耦，可直接通过统一身份认证 SSO 登录）：
 * 1. `GET /reserve/front/third/apps/seat/index?fidEnc=...` 未登录时会 302 到
 *    `opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0&refer=...`；
 * 2. 经由 `sso.bjtu.edu.cn/sso/login`（复用已有 SSO 会话或凭据 SM2 登录）→
 *    `opac.bjtu.edu.cn/OAuth2/bjtu/cas/index` → `/OAuth2/bjtu/cas/login` →
 *    带回 `data/time/enc` 落回 `wfw.bjtu.edu.cn` 建立会话 Cookie；
 * 3. 本功能严格只读，仅查询全馆房间、时段及占座统计，不调用预约、退座、签到或监督接口。
 */
object LibrarySeatEndpoints {
    const val ORIGIN = "https://wfw.bjtu.edu.cn"
    const val BASE = "$ORIGIN/reserve"

    /** 北京交通大学图书馆在座位系统中的固定机构标识（公开页面 URL 参数，不含个人身份信息）。 */
    const val FID_ENC = "c46c3509f846a4b9"

    /** 浏览器与 App 入口页；未登录时会自动跳转到图书馆 CAS 认证链。 */
    const val SEAT_INDEX_URL = "$BASE/front/third/apps/seat/index?fidEnc=$FID_ENC"

    /** 区域列表页（Referer 来源）。 */
    const val SEAT_LIST_PAGE_URL = "$BASE/front/third/apps/seat/list?fidEnc=$FID_ENC"

    /** 全馆自习室/研讨室列表（含容量、当前在用数、每周 1–7 时段配置与提前预约天数）。 */
    const val ROOM_LIST_API = "$BASE/data/apps/seat/room/list"

    /** 指定房间与时间段的占座明细（每条含 seatNum 与 status：0 待签到、1 使用中、3 暂离、5 监督中）。 */
    const val USED_SEAT_NUMS_API = "$BASE/data/apps/seat/getusedseatnums"

    /** 指定房间的座位网格（按需拉取，用于计算当前可预约的具体空座编号）。 */
    const val SEAT_GRID_API = "$BASE/data/apps/seat/seatgrid/roomid"

    /** 浏览器打开指定房间选座页的直达地址（纯跳转辅助，不替用户提交）。 */
    fun browserRoomSelectUrl(roomId: Long, dayIso: String): String =
        "$BASE/front/third/apps/seat/select?id=$roomId&day=$dayIso&backLevel=2&seatId=0&fidEnc=$FID_ENC"
}
