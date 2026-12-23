#include "LegacyInstallNotice.cpp"

static int calls;
static void record(DWORD session) { calls += session == 42 ? 1 : 100; }

int main() {
    if (guard(false, INSTALLUILEVEL_BASIC, 42, record) != ERROR_SUCCESS || calls) return 1;
    if (guard(true, INSTALLUILEVEL_NONE, 42, record) != ERROR_INSTALL_USEREXIT || calls) return 2;
    if (guard(true, INSTALLUILEVEL_BASIC, 0, record) != ERROR_INSTALL_USEREXIT || calls) return 3;
    if (guard(true, INSTALLUILEVEL_BASIC, 42, record) != ERROR_INSTALL_USEREXIT || calls != 1) return 4;
    if (guard(true, INSTALLUILEVEL_FULL, 42, record) != ERROR_INSTALL_USEREXIT || calls != 2) return 5;
    return 0;
}
