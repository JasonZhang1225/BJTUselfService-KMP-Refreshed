package team.bjtuss.bjtuselfservice.kmp;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import com.tencent.tinker.loader.TinkerLoader;
import com.tencent.tinker.loader.app.TinkerApplication;
import com.tencent.tinker.loader.shareutil.ShareConstants;
import com.tencent.tinker.loader.shareutil.ShareIntentUtil;
import com.tencent.tinker.loader.shareutil.SharePatchFileUtil;
import com.tencent.tinker.loader.shareutil.SharePatchInfo;
import com.tencent.tinker.loader.shareutil.ShareTinkerInternals;

import java.io.File;

/** Kept in the installed APK. No dependency on Compose, Kotlin or classes from a patch. */
public final class StartupGuard extends TinkerLoader implements Thread.UncaughtExceptionHandler {
    private static final String TAG = "TxGuard";
    private static final int LIMIT = 2;
    private SharedPreferences ledger;
    private String active;
    private boolean initializing;
    private boolean firstScreen;
    private boolean ready;
    private boolean recorded;
    private Thread.UncaughtExceptionHandler downstream;

    @Override public Intent tryLoad(TinkerApplication app) {
        boolean main = Application.getProcessName().equals(app.getPackageName());
        String base = ShareTinkerInternals.getManifestTinkerID(app);
        // A signed withdrawal and its replay floor are committed together. Fail closed
        // until the original base has started and the stale candidate is gone.
        boolean withdrawn = app.getSharedPreferences("hotfix_" + base, Context.MODE_PRIVATE)
            .getBoolean("withdrawn", false);
        if (!main && !withdrawn) return super.tryLoad(app);
        ledger = app.getSharedPreferences("startup_guard_" + base, Context.MODE_PRIVATE);
        ((BjtuApplication) app).startupGuard = this;

        // Resolve the version Tinker would select for a new main process, not the last
        // version we saw crash. A replacement queued by the patch service must survive.
        String candidate = candidate(app);
        if (withdrawn || blocked(candidate)) {
            Log.w(TAG, "ROLLBACK base=" + base + " patch=" + candidate);
            try {
                ShareTinkerInternals.cleanPatch(app);
            } catch (RuntimeException failure) {
                Log.e(TAG, "Unable to clean quarantined patch");
            }
            // The loader's early-failure counter belongs to the process, not the patch.
            // Let TinkerApplication reset it after the ORIGINAL delegate attaches successfully.
            app.setUseSafeMode(true);
            // Even if cleanup failed, never run a quarantined version on this launch.
            Intent original = new Intent();
            ShareIntentUtil.setIntentReturnCode(original, ShareConstants.ERROR_LOAD_PATCH_INFO_BLANK);
            return original;
        }
        Intent result = super.tryLoad(app);
        if (ShareIntentUtil.getIntentReturnCode(result) == ShareConstants.ERROR_LOAD_OK) {
            active = result.getStringExtra(ShareIntentUtil.INTENT_PATCH_NEW_VERSION);
            if (active != null && !active.isEmpty()) {
                initializing = true;
                downstream = Thread.getDefaultUncaughtExceptionHandler();
                Thread.setDefaultUncaughtExceptionHandler(this);
            }
        }
        return result;
    }

    private static String candidate(Context context) {
        File dir = SharePatchFileUtil.getPatchDirectory(context);
        if (dir == null) return null;
        File file = SharePatchFileUtil.getPatchInfoFile(dir.getAbsolutePath());
        if (!file.isFile()) return null;
        SharePatchInfo info = SharePatchInfo.readAndCheckPropertyWithLock(file,
                SharePatchFileUtil.getPatchInfoLockFile(dir.getAbsolutePath()));
        return info == null ? null : info.newVersion;
    }

    /** Set only after Tinker has successfully loaded this exact patch in the main process. */
    public String loadedPatchId() {
        return active;
    }

    public boolean canReplaceAfterWithdrawal(Context app) {
        return clearedAfterWithdrawal(active, candidate(app));
    }

    static boolean clearedAfterWithdrawal(String loaded, String pending) {
        // Tinker 1.9.15.5 cleanPatch rewrites patch.info with an empty newVersion.
        // Do not re-enable loading in a process still running withdrawn code.
        return loaded == null && (pending == null || pending.isEmpty());
    }

    private boolean blocked(String id) {
        return id != null && !id.isEmpty() && ledger.getInt(id, 0) >= LIMIT;
    }

    // Use Tinker's own version identifier for local quarantine only. Tinker still
    // performs its normal package, signature and compatibility checks.
    public boolean rejects(File staged) {
        return blocked(SharePatchFileUtil.getMD5(staged));
    }

    public synchronized void initialized() {
        initializing = false;
    }

    public synchronized void enteringScreen() {
        if (!ready) firstScreen = true;
    }

    public synchronized void leavingScreen() {
        firstScreen = false;
    }

    public synchronized void rendered() {
        if (ready || !firstScreen || recorded) return;
        ready = true;
        firstScreen = false;
        if (active != null && ledger.contains(active) && !ledger.edit().remove(active).commit()) {
            Log.e(TAG, "Unable to reset crash counter");
        }
    }

    private synchronized void recordFailure() {
        if (recorded || ready || !(initializing || firstScreen)) return;
        recorded = true;
        int count = ledger.getInt(active, 0) + 1;
        // No asynchronous write on a dying process. Never count a force stop or
        // a background launch merely because it did not draw an Activity.
        boolean saved = ledger.edit().putInt(active, count).commit();
        Log.w(TAG, "CRASH patch=" + active + " count=" + count + " saved=" + saved);
    }

    @Override public void uncaughtException(Thread thread, Throwable error) {
        try {
            recordFailure();
        } finally {
            downstream.uncaughtException(thread, error);
        }
    }
}
