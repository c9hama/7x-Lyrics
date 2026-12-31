#if DEBUG
import UIKit

/// Development builds only: shows the car's lyrics view on the phone's own screen at any car
/// screen's size, so its layout can be checked without a car of that size. The view is turned on
/// its side and scaled to fit; a screenshot turned back shows what the car would.
@MainActor
enum CarPreview {
    private static var window: UIWindow?

    /// `spec` is "<width>x<height>" in points, optionally ":<side bar width>", or "off".
    static func show(_ spec: String) {
        window?.isHidden = true
        window = nil
        let numbers = spec.split(whereSeparator: { $0 == "x" || $0 == ":" }).compactMap { Double($0) }
        guard numbers.count >= 2,
              let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first(where: { $0.session.role == .windowApplication })
        else { return }
        let size = CGSize(width: numbers[0], height: numbers[1])
        let host = UIViewController()
        host.view.backgroundColor = .darkGray
        let car = CarLyricsViewController()
        car.sideBarForPreview = numbers.count > 2 ? numbers[2] : 0
        host.addChild(car)
        host.view.addSubview(car.view)
        car.didMove(toParent: host)

        let screen = scene.screen.bounds.size
        let scale = min(screen.height * 0.9 / size.width, screen.width * 0.94 / size.height)
        car.view.autoresizingMask = []
        car.view.bounds = CGRect(origin: .zero, size: size)
        car.view.center = CGPoint(x: screen.width / 2, y: screen.height / 2)
        car.view.transform = CGAffineTransform(rotationAngle: .pi / 2).scaledBy(x: scale, y: scale)
        car.view.clipsToBounds = true

        let w = UIWindow(windowScene: scene)
        w.windowLevel = .alert
        w.rootViewController = host
        w.isHidden = false
        window = w
        appLog(String(format: "car preview: %.0fx%.0f points, shown at %.2f of its size", size.width, size.height, scale))
    }
}
#endif
