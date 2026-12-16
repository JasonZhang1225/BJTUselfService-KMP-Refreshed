package team.bjtuss.bjtuselfservice.shared.update

import platform.Foundation.NSBundle

internal actual val PACKAGE_BUILD_ID: String =
    (NSBundle.mainBundle.objectForInfoDictionaryKey("BJTUPackageBuildID") as? String)
        ?.takeIf { it.isNotBlank() } ?: GENERATED_PACKAGE_BUILD_ID
