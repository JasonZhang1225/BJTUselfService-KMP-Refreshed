import QuartzCore
import SwiftUI
import UIKit
import BJTUShared

// 共享宿主基础：Compose 宿主的无障碍与底色约定、边缘返回手势接管。
// 只放与具体导航容器无关、被多个宿主共用的约定。

// 宿主底色始终读共享层发布的当前配色（跟随所选色卡与系统增强对比度），
// 不再写死浅/深两色：Compose 首帧之前 UIKit 先画它，顶栏玻璃色调也取自它。
var appBackgroundUIColor: UIColor {
    UIColor { traits in
        HostBackgroundPalette.color(dark: traits.userInterfaceStyle == .dark)
    }
}
var appBackgroundColor: Color { Color(uiColor: appBackgroundUIColor) }

enum HostBackgroundPalette {
    /// 0xAARRGGBB，来自共享层 `IosHostBackground`。
    static func color(dark: Bool) -> UIColor {
        let argb = IosHostBackground.shared.backgroundArgb(darkTheme: dark)
        return UIColor(
            red: CGFloat((argb >> 16) & 0xFF) / 255.0,
            green: CGFloat((argb >> 8) & 0xFF) / 255.0,
            blue: CGFloat(argb & 0xFF) / 255.0,
            alpha: CGFloat((argb >> 24) & 0xFF) / 255.0
        )
    }
}

/// 铺过宿主底色的视图统一登记；换色卡后共享层发通知，这里重新取色。
/// 弱引用表，视图销毁后自动出表。
final class HostBackgroundRegistry {
    static let shared = HostBackgroundRegistry()
    private let pinnedHosts = NSHashTable<UIView>.weakObjects()
    private let plainViews = NSHashTable<UIView>.weakObjects()

    func registerPinnedHost(_ view: UIView) { pinnedHosts.add(view) }
    func registerPlainView(_ view: UIView) { plainViews.add(view) }

    func refresh() {
        for view in pinnedHosts.allObjects { pinComposeSurfaceColor(view) }
        for view in plainViews.allObjects { view.backgroundColor = appBackgroundUIColor }
        for window in allWindows { refreshGlass(in: window) }
    }

    private var allWindows: [UIWindow] {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
    }

    private func refreshGlass(in view: UIView) {
        if let glass = view as? NativeNavigationBarGlassView { glass.refreshGlass() }
        for child in view.subviews { refreshGlass(in: child) }
    }
}

/// 只需跟随宿主底色、不钉金属层的视图（导航容器、滚动容器、tab 容器等）。
func applyHostBackground(_ view: UIView) {
    view.backgroundColor = appBackgroundUIColor
    HostBackgroundRegistry.shared.registerPlainView(view)
}

/// 每个 Compose 宿主管线的公共约定（M10 回退壳与 M17 玻璃壳共用，行为必须一致）。
///
/// 本项目暂不开放实验性的 Compose iOS 无障碍语义树。iOS 26 的辅助功能客户端（含
/// 各类自动化查询）会在原生 push/pop 移除宿主控制器后继续查询已失效的 Compose
/// AccessibilityElement，在框架 cachedProperties 内崩溃。在 Swift 侧对整个 Compose
/// 宿主视图隐藏无障碍子树即可完全跳过该路径，视觉界面与原生导航手势不受影响。
///
/// Compose 首帧之前 UIKit 会先显示宿主底色；与页面背景保持一致可避免深色模式闪白。
///
/// 宿主只设置底色，不用计时遮罩覆盖 Compose：计数撤罩会使已滑入的新页先空白再突然显示内容。
func configureComposeHost(_ controller: UIViewController) {
    controller.view.accessibilityElementsHidden = true
    pinComposeSurfaceColor(controller.view)
}

func pinComposeSurfaceColor(_ view: UIView) {
    view.backgroundColor = appBackgroundUIColor
    // 转场合成器按 isOpaque 决定是否透出后面的白窗/黑窗。内容本身已经铺满底色，
    // 标成不透明可避免 iOS 26 玻璃推入时把后页加亮后再盖上本页。
    view.isOpaque = true
    HostBackgroundRegistry.shared.registerPinnedHost(view)
    pinMetalLayerBackground(view)
}

private func pinMetalLayerBackground(_ view: UIView) {
    let color = appBackgroundUIColor.resolvedColor(with: view.traitCollection).cgColor
    pinMetalLayers(in: view.layer, color: color)
    for child in view.subviews {
        pinMetalLayerBackground(child)
    }
}

private func pinMetalLayers(in layer: CALayer, color: CGColor) {
    if let metal = layer as? CAMetalLayer {
        metal.backgroundColor = color
    }
    for sublayer in layer.sublayers ?? [] {
        pinMetalLayers(in: sublayer, color: color)
    }
}

/// 边缘返回手势接管：Compose 的 Skia 层会吃掉左缘触摸，pop 手势必须优先于列表滚动/横滑。
/// 导航栏隐藏时 UIKit 默认会关掉 interactivePopGestureRecognizer（内部 delegate 认为
/// 没有返回按钮就不该 pop），因此栈深判定也要自己接管。
func installInteractivePopGesture(
    on navigationController: UINavigationController
) {
    navigationController.interactivePopGestureRecognizer?.isEnabled = true
    navigationController.interactivePopGestureRecognizer?.delegate =
        navigationController as? UIGestureRecognizerDelegate
}
