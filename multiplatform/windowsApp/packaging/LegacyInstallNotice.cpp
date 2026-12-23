#define UNICODE
#define _UNICODE
#include <windows.h>
#include <msi.h>
#include <msiquery.h>
#include <wtsapi32.h>
#include <cwchar>

namespace {
constexpr wchar_t legacyUpgradeCode[] = L"{8F3A1C2E-7B64-4D91-A5E0-2C9B6F4D8A17}";
constexpr wchar_t title[] = L"交大自由行 · 首次升级";
constexpr wchar_t notice[] =
    L"检测到旧版整机安装。本次更新已停止，原应用和数据未改动。\n\n"
    L"请勿手动卸载旧版，否则可能丢失账号和设置。\n\n"
    L"1. 打开交大自由行的设置，在「项目仓库」中选择「GitHub 仓库」或「Gitee 镜像」。\n"
    L"2. 进入 Releases（发行版），下载文件名以 -Setup.exe 结尾的安装包。\n"
    L"3. 运行该文件，按提示迁移。完成后即可继续在应用内更新。";

bool machineProductPresent() {
    // Enumerate the old upgrade family so custom drives are covered too.
    wchar_t product[39] = {};
    for (DWORD index = 0; ; ++index) {
        UINT status = MsiEnumRelatedProductsW(legacyUpgradeCode, 0, index, product);
        if (status == ERROR_NO_MORE_ITEMS) return false;
        if (status != ERROR_SUCCESS) return true; // Do not risk a second installation.
        wchar_t assignment[4] = {};
        DWORD length = ARRAYSIZE(assignment);
        if (MsiGetProductInfoW(product, INSTALLPROPERTY_ASSIGNMENTTYPE, assignment, &length)
                != ERROR_SUCCESS || assignment[0] == L'1') return true;
    }
}

DWORD userSession() {
    // In the execute sequence the host can run in session 0. Only use the
    // impersonated user's session, never another logged-in user's desktop.
    HANDLE token = nullptr;
    if (!OpenThreadToken(GetCurrentThread(), TOKEN_QUERY, TRUE, &token)) {
        if (GetLastError() != ERROR_NO_TOKEN ||
            !OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token)) return 0;
    }
    DWORD session = 0, size = 0;
    GetTokenInformation(token, TokenSessionId, &session, sizeof(session), &size);
    CloseHandle(token);
    return session;
}

void showNotice(DWORD session) {
    DWORD reply = 0;
    WTSSendMessageW(WTS_CURRENT_SERVER_HANDLE, session,
        const_cast<LPWSTR>(title), sizeof(title) - sizeof(wchar_t),
        const_cast<LPWSTR>(notice), sizeof(notice) - sizeof(wchar_t),
        MB_OK | MB_ICONINFORMATION | MB_SETFOREGROUND, 120, &reply, TRUE);
}

UINT guard(bool legacy, unsigned level, DWORD session, void (*notify)(DWORD)) {
    if (!legacy) return ERROR_SUCCESS;
    if (level >= INSTALLUILEVEL_BASIC && session != 0) notify(session);
    return ERROR_INSTALL_USEREXIT;
}
} // namespace

extern "C" __declspec(dllexport) UINT __stdcall CheckLegacyInstall(MSIHANDLE install) {
    wchar_t level[16] = {}, file[2] = {};
    DWORD length = ARRAYSIZE(level);
    MsiGetPropertyW(install, L"UILevel", level, &length);
    length = ARRAYSIZE(file);
    MsiGetPropertyW(install, L"BJTU_LEGACY_EXE", file, &length);
    const auto session = userSession();
    const auto legacy = length != 0 || machineProductPresent();
    const auto ui = _wtoi(level);
    if (legacy) {
        MSIHANDLE record = MsiCreateRecord(0);
        MsiRecordSetStringW(record, 0, ui >= INSTALLUILEVEL_BASIC && session
            ? L"BjtuLegacy: interactive migration notice" : L"BjtuLegacy: silent migration block");
        MsiProcessMessage(install, INSTALLMESSAGE_INFO, record);
        MsiCloseHandle(record);
    }
    return guard(legacy, ui, session, showNotice);
}
