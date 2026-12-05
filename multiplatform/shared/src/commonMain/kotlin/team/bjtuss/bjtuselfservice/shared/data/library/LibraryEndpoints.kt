package team.bjtuss.bjtuselfservice.shared.data.library

/**
 * 图书馆（opac.bjtu.edu.cn）协议常量。
 *
 * 登录不是普通的账号密码表单：图书馆的 CAS 接入页先在服务端记下 `refer` 并回一份
 * 只含 `window.location` 的跳转页，带着 `service` 去统一身份认证登录；SSO 认证成功后
 * 回到图书馆的回调页，回调页再用页面内生成的 `data/time/enc` 调
 * `/OAuth2/bjtu/cas/login` 建立会话，最后才跳回收尾页下发 `SESSION`。
 * 详见 [LibraryLoginProtocol]。
 *
 * 2026-12 之前这里用的是 SSO OAuth2 授权链（`/o/authorize/` + `/OAuth2/bjtu/index`），
 * 学校下线该客户端后 SSO 在授权页直接返回 `40000 服务未授权`，图书馆改走 CAS 接入。
 */
object LibraryEndpoints {
    const val ORIGIN = "https://opac.bjtu.edu.cn"
    const val SSO_ORIGIN = "https://sso.bjtu.edu.cn"

    /** CAS 接入起点：服务端记录 refer 并返回跳 SSO 的页面。 */
    const val CAS_INIT = "$ORIGIN/OAuth2/bjtu/cas/init"
    /** SSO 认证成功后回到这里，页面内嵌一次性 `data/time/enc/firstReferer`。 */
    const val CAS_CALLBACK = "$ORIGIN/OAuth2/bjtu/cas/index"
    /** 回调页用它换图书馆会话，成功返回 `{"status":true}`。 */
    const val CAS_LOGIN = "$ORIGIN/OAuth2/bjtu/cas/login"

    /** CAS 接入页记录的收尾地址；登录完成后会带回 data/time/enc 并下发 SESSION。 */
    const val LOGIN_REFER = "$ORIGIN/find/sso/login/bjtu/0"

    val CAS_INIT_URL: String = "$CAS_INIT?isLogout=0&refer=$LOGIN_REFER"

    /** SSO 的 CAS 登录页；`service` 必须是图书馆回调页，跳转目标实际从 init 页面读取。 */
    const val SSO_LOGIN = "$SSO_ORIGIN/sso/login"

    const val USER_INFO = "$ORIGIN/find/userInfo/getUserInfo"
    const val LOAN_LIST = "$ORIGIN/find/loanInfo/loanList"
    const val LOAN_HISTORY = "$ORIGIN/find/loanInfo/loanHistoryList"
    const val RENEW = "$ORIGIN/find/lendbook/reNew"

    /** API 一律同源 JSON POST/GET，依赖登录后写入 Cookie 会话。 */
    const val API_JSON_CONTENT_TYPE = "application/json;charset=UTF-8"
}
