package team.bjtuss.bjtuselfservice.kmp;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import com.tencent.tinker.entry.DefaultApplicationLike;
import com.tencent.tinker.lib.listener.DefaultPatchListener;
import com.tencent.tinker.lib.patch.UpgradePatch;
import com.tencent.tinker.lib.reporter.DefaultLoadReporter;
import com.tencent.tinker.lib.reporter.DefaultPatchReporter;
import com.tencent.tinker.lib.tinker.TinkerInstaller;
import team.bjtuss.bjtuselfservice.kmp.update.HotfixResultService;

public final class HotfixDelegate extends DefaultApplicationLike {
    public HotfixDelegate(Application app, int flags, boolean verify, long elapsed, long time, Intent intent) {
        super(app, flags, verify, elapsed, time, intent);
    }

    @Override public void onBaseContextAttached(Context base) {
        super.onBaseContextAttached(base);
        TinkerInstaller.install(this, new DefaultLoadReporter(base), new DefaultPatchReporter(base),
            new DefaultPatchListener(base), HotfixResultService.class, new UpgradePatch());
    }
}
