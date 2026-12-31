#if DEBUG
import Foundation
import UIKit

/// Development builds only: lets the app be driven from the Mac while it runs on a phone nobody
/// is touching. Commands arrive as launch arguments ("--auto a,b") or as a line of text written to
/// Documents/command.txt:
///   js:<label>:<base64 script>   run a script in the player's page and log what it returns
///   numbers-on / numbers-off     show line numbers on the car's displays, for timing measurements
///   tab:<0-3>                    switch to a tab
///   reload / home                reload the player, or open its start page
///   look:<auto|light|dark>       choose the car screen's look
///   demo-on / demo-off           play a made-up song (original words) on every display, for clips and screenshots
///   slow-on / slow-off           slow the car view's change of line down, to look at it
///   diagnostics                  write what Settings > Copy diagnostics would copy to Documents/diagnostics.txt
///   nudge:<seconds>              move this song's lines earlier (positive) or later, as the car's buttons do
///   carsays:<day|night|off>      stand in for the car's own day and night signal (off: back to the real one)
///   car:<w>x<h>[:<bar>] / car:off  show the car's lyrics view on the phone at a car screen's size in points,
///                                with the car's side bar <bar> points wide (turned on its side to fit)
@MainActor
final class DebugBridge {
    static let shared = DebugBridge()
    var onTab: ((Int) -> Void)?
    private var timer: Timer?

    func start() {
        guard timer == nil else { return }
        let arguments = ProcessInfo.processInfo.arguments
        if let flag = arguments.firstIndex(of: "--auto"), arguments.count > flag + 1 { run(arguments[flag + 1]) }
        let file = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("command.txt")
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            Task { @MainActor in
                guard let text = try? String(contentsOf: file, encoding: .utf8) else { return }
                try? FileManager.default.removeItem(at: file)
                self?.run(text.trimmingCharacters(in: .whitespacesAndNewlines))
            }
        }
        appLog("started on iOS \(UIDevice.current.systemVersion)")
    }

    private func run(_ actions: String) {
        for action in actions.split(separator: ",").map(String.init) {
            switch action {
            case "numbers-on": LyricsEngine.shared.showNumbers = true
            case "numbers-off": LyricsEngine.shared.showNumbers = false
            case "reload": WebPlayer.shared.reload()
            case "carsays:day": CarLyricsViewController.carStyle = .light
            case "carsays:night": CarLyricsViewController.carStyle = .dark
            case "carsays:off": CarLyricsViewController.carStyle = nil
            case _ where action.hasPrefix("nudge:"): LyricsEngine.shared.adjustOffset(by: Double(action.dropFirst(6)) ?? 0)
            case "demo-on": LyricsEngine.shared.startDemo()
            case "demo-off": LyricsEngine.shared.stopDemo()
            case "diagnostics":
                let file = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("diagnostics.txt")
                try? Diagnostics.text().write(to: file, atomically: true, encoding: .utf8)
            case "slow-on": CarLyricsViewController.slowMotion = true
            case "slow-off": CarLyricsViewController.slowMotion = false
            case _ where action.hasPrefix("look:"): UserDefaults.standard.set(String(action.dropFirst(5)), forKey: Prefs.carLook)
            case _ where action.hasPrefix("car:"): CarPreview.show(String(action.dropFirst(4)))
            case _ where action.hasPrefix("tab:"): onTab?(Int(action.dropFirst(4)) ?? 0)
            case _ where action.hasPrefix("js:"):
                let parts = action.split(separator: ":", maxSplits: 2).map(String.init)
                if parts.count == 3, let data = Data(base64Encoded: parts[2]), let script = String(data: data, encoding: .utf8) {
                    WebPlayer.shared.debugRun(script, label: parts[1])
                }
            default: appLog("unknown command: \(action.prefix(20))")
            }
        }
    }
}
#endif
