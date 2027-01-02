package team.bjtuss.bjtuselfservice.kmp;
import com.tencent.tinker.loader.app.TinkerApplication;
import com.tencent.tinker.loader.shareutil.ShareConstants;
public final class BjtuApplication extends TinkerApplication {
    public Object updates;
    public StartupGuard startupGuard;
    @Override public void onCreate() {
        super.onCreate();
        if (startupGuard != null) startupGuard.initialized();
    }
    public BjtuApplication() {
        super(ShareConstants.TINKER_DEX_MASK, "team.bjtuss.bjtuselfservice.kmp.HotfixDelegate",
              "team.bjtuss.bjtuselfservice.kmp.StartupGuard", true);
    }
}
