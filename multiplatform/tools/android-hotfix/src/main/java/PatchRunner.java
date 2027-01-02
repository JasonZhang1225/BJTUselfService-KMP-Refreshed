import com.tencent.tinker.build.patch.Configuration;
import com.tencent.tinker.build.patch.Runner;
import com.tencent.tinker.build.util.Logger;
import java.io.File;

public final class PatchRunner extends Runner {
    private PatchRunner() {
        super(false);
    }

    public static void main(String[] args) throws Exception {
        PatchRunner runner = new PatchRunner();
        mBeginTime = System.currentTimeMillis();
        runner.mConfig = new Configuration(new File(args[0]), new File(args[1]), new File(args[2]), new File(args[3]));
        Logger.initLogger(runner.mConfig);
        try {
            runner.tinkerPatch();
        } finally {
            Logger.closeLogger();
        }
    }
}
