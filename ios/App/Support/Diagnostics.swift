import AVFoundation
import UIKit

/// What a tester can copy and paste into a report: the phone, the iOS version, whether the car gave
/// this app a screen, and the app's recent log. Song names and lyric words are never part of it.
@MainActor
enum Diagnostics {
    /// How the car connected to the app in this run, if it did ("a drawing window, 400x240 points").
    static var carScreen: String?
    static var carScreenShowing = false
    static var playerLoaded = false

    static func text() -> String {
        let info = Bundle.main.infoDictionary
        let version = "\(info?["CFBundleShortVersionString"] as? String ?? "?") (\(info?["CFBundleVersion"] as? String ?? "?"))"
        #if LEGACY
        let variant = "TrollStore build"
        #else
        let variant = "standard build"
        #endif
        var system = utsname()
        uname(&system)
        let model = withUnsafePointer(to: &system.machine) { $0.withMemoryRebound(to: CChar.self, capacity: 1) { String(cString: $0) } }
        let carAudio = AVAudioSession.sharedInstance().currentRoute.outputs.contains { $0.portType == .carAudio }
        let engine = LyricsEngine.shared
        let lyrics = engine.lines.isEmpty ? (engine.searching ? "being looked up" : "none") : "\(engine.lines.count) lines, \(engine.synced ? "timed" : "not timed"), from \(engine.source)"
        var out: [String] = []
        out.append("7x Lyrics diagnostics")
        out.append("App: \(version), \(variant)")
        out.append("iPhone: \(model), iOS \(UIDevice.current.systemVersion)")
        out.append("Sound goes to the car (CarPlay): \(carAudio ? "yes" : "no")")
        out.append("Car screen given to this app: \(carScreen ?? "no, not in this run")\(carScreen != nil ? (carScreenShowing ? ", showing now" : ", not showing now") : "")")
        out.append("Player page loaded: \(playerLoaded ? "yes" : "no")")
        out.append("Song: \(engine.hasSong ? (engine.playing ? "playing" : "paused") : "none")\(engine.advert ? ", advert running" : ""); lyrics: \(lyrics)")
        out.append("Car look setting: \(Prefs.carLookValue)")
        out.append("--- recent log ---")
        out.append(RecentLog.shared.text)
        return out.joined(separator: "\n")
    }
}
