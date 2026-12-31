import CarPlay
import Combine
import UIKit

/// The app's own screen in the car. iOS only connects it when the app holds one of Apple's CarPlay
/// permissions, which this app does not have yet; until then this code stays dormant (it runs in
/// Xcode's simulator, which does not check).
///
/// - With the navigation permission the app gets a window to draw in, and shows `CarLyricsView`.
/// - With the audio permission it only gets Apple's ready-made screens, and shows the lyrics as a list.
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate, CPMapTemplateDelegate {
    private var interfaceController: CPInterfaceController?
    private var window: CPWindow?
    private var mapTemplate: CPMapTemplate?
    private var listTemplate: CPListTemplate?
    private var watcher: AnyCancellable?
    private var playWatcher: AnyCancellable?
    private var shownRange = ""

    // MARK: A window to draw in

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene,
                                  didConnect interfaceController: CPInterfaceController, to window: CPWindow) {
        appLog("car screen: connected with a drawing window, \(Int(window.bounds.width))x\(Int(window.bounds.height)) points")
        Diagnostics.carScreen = "yes, a drawing window, \(Int(window.bounds.width))x\(Int(window.bounds.height)) points"
        self.interfaceController = interfaceController
        self.window = window
        if #available(iOS 15.4, *) { CarLyricsViewController.carStyle = templateApplicationScene.contentStyle }
        LyricsEngine.shared.start()

        window.rootViewController = CarLyricsViewController()

        // Touches on the drawn area never reach an app in the car; these system buttons do.
        let map = CPMapTemplate()
        map.mapDelegate = self
        map.automaticallyHidesNavigationBar = true
        map.hidesButtonsWithNavigationBar = false
        let play = button("pause.fill") { LyricsEngine.shared.togglePlay() }
        map.mapButtons = [
            button("backward.end.fill") { LyricsEngine.shared.previous() },
            play,
            button("forward.end.fill") { LyricsEngine.shared.next() },
        ]
        // The middle button shows what a press will do: pause while the song plays, play while it stands still.
        playWatcher = LyricsEngine.shared.$playing.removeDuplicates().receive(on: DispatchQueue.main).sink { playing in
            play.image = UIImage(systemName: playing ? "pause.fill" : "play.fill")
        }
        // Lines running late or early for this song? These move them by half a second; the view says by how much.
        map.leadingNavigationBarButtons = [
            CPBarButton(title: "Earlier") { _ in LyricsEngine.shared.adjustOffset(by: 0.5) },
            CPBarButton(title: "Later") { _ in LyricsEngine.shared.adjustOffset(by: -0.5) },
        ]
        // "Lines" shows the system's arrow pad; up and down then step through the lines.
        map.trailingNavigationBarButtons = [CPBarButton(title: "Lines") { [weak self] _ in
            guard let map = self?.mapTemplate else { return }
            if map.isPanningInterfaceVisible { map.dismissPanningInterface(animated: true) } else { map.showPanningInterface(animated: true) }
        }]
        mapTemplate = map
        interfaceController.setRootTemplate(map, animated: false, completion: nil)
    }

    /// The car tells its apps when it turns from day to night and back; the lyrics view's Auto look follows.
    @available(iOS 15.4, *)
    func contentStyleDidChange(_ contentStyle: UIUserInterfaceStyle) {
        CarLyricsViewController.carStyle = contentStyle
        appLog("car screen: the car says \(contentStyle == .light ? "day" : "night")")
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        Diagnostics.carScreenShowing = true
        appLog("car screen: became active")
    }

    func sceneWillResignActive(_ scene: UIScene) {
        Diagnostics.carScreenShowing = false
        appLog("car screen: will resign active")
    }

    func sceneWillEnterForeground(_ scene: UIScene) { appLog("car screen: will enter foreground") }
    func sceneDidEnterBackground(_ scene: UIScene) { appLog("car screen: entered background") }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene,
                                  didDisconnect interfaceController: CPInterfaceController, from window: CPWindow) {
        self.interfaceController = nil
        self.window = nil
        mapTemplate = nil
        playWatcher = nil
        CarLyricsViewController.carStyle = nil
    }

    private func button(_ symbol: String, _ action: @escaping () -> Void) -> CPMapButton {
        let b = CPMapButton { _ in action() }
        b.image = UIImage(systemName: symbol)
        return b
    }

    func mapTemplate(_ mapTemplate: CPMapTemplate, panWith direction: CPMapTemplate.PanDirection) {
        let engine = LyricsEngine.shared
        guard !engine.lines.isEmpty else { return }
        let step = direction.contains(.up) ? -1 : (direction.contains(.down) ? 1 : 0)
        guard step != 0 else { return }
        engine.seek(toLine: min(max(engine.current + step, 0), engine.lines.count - 1))
    }

    // MARK: Ready-made screens only

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene,
                                  didConnect interfaceController: CPInterfaceController) {
        appLog("car screen: connected with ready-made screens only")
        Diagnostics.carScreen = "yes, ready-made screens only"
        self.interfaceController = interfaceController
        LyricsEngine.shared.start()
        let list = CPListTemplate(title: "Lyrics", sections: [])
        list.emptyViewTitleVariants = ["Play a song in 7x Lyrics on your iPhone"]
        listTemplate = list
        interfaceController.setRootTemplate(list, animated: false, completion: nil)
        let engine = LyricsEngine.shared
        watcher = engine.$current.combineLatest(engine.$lines, engine.$title)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in self?.refreshList() }
    }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene,
                                  didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        self.interfaceController = nil
        listTemplate = nil
        watcher = nil
    }

    /// The list as a lyrics view: the line before, the sung line (marked as playing) and the lines after.
    /// Touching a row jumps the song to that line.
    private func refreshList() {
        guard let list = listTemplate else { return }
        let engine = LyricsEngine.shared
        let lines = engine.lines
        guard !lines.isEmpty else {
            if shownRange != "empty" { shownRange = "empty"; list.updateSections([]) }
            return
        }
        let current = max(engine.current, 0)
        let from = max(0, current - 1), to = min(lines.count - 1, current + 5)
        let range = "\(from)-\(to)/\(engine.current)"
        guard range != shownRange else { return }
        shownRange = range
        let items: [CPListItem] = (from...to).map { i in
            let item = CPListItem(text: lines[i].text, detailText: nil)
            item.isPlaying = (i == engine.current)
            item.handler = { _, done in
                LyricsEngine.shared.seek(toLine: i)
                done()
            }
            return item
        }
        list.updateSections([CPListSection(items: items, header: engine.title + (engine.artist.isEmpty ? "" : " · " + engine.artist), sectionIndexTitle: nil)])
    }
}
