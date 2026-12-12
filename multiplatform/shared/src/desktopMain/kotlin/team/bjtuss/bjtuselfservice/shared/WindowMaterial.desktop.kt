package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.system.DesktopWindowMaterialRuntime

actual fun platformWindowMaterialSupport(): WindowMaterialSupport = DesktopWindowMaterialRuntime.support
