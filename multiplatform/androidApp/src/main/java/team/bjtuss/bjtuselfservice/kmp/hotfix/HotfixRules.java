package team.bjtuss.bjtuselfservice.kmp.hotfix;

/** Complete replaceable unit. Keep the public signatures stable across a base APK's lifetime. */
public final class HotfixRules {
    private HotfixRules() {}

    public static String versionLabel(String version) {
        return version;
    }

    public static int estimatedLines(float textWidth, float availableWidth) {
        return Math.max(1, (int) Math.ceil(textWidth / Math.max(1f, availableWidth)));
    }
}
