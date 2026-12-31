import Foundation

/// The listener's choices, kept in the app's settings store.
enum Prefs {
    static let nowPlayingLines = "nowPlayingLines"
    static let dashboardCard = "dashboardCard"
    static let keepScreenOn = "keepScreenOn"
    static let seenWelcome = "seenWelcome"
    /// The car screen's look: "auto" (follows the car's day and night), "light" or "dark".
    static let carLook = "carLook"
    private static let offsets = "songOffsets"

    static func registerDefaults() {
        // In the build with the full-screen car view, the car's Now Playing screen keeps the song's own name and cover.
        #if LEGACY
        let linesInNowPlaying = false
        #else
        let linesInNowPlaying = true
        #endif
        UserDefaults.standard.register(defaults: [nowPlayingLines: linesInNowPlaying, dashboardCard: true, keepScreenOn: true])
    }

    static var showsNowPlayingLines: Bool { UserDefaults.standard.bool(forKey: nowPlayingLines) }
    static var showsDashboardCard: Bool { UserDefaults.standard.bool(forKey: dashboardCard) }
    static var carLookValue: String { UserDefaults.standard.string(forKey: carLook) ?? "auto" }

    /// A song's own timing correction in seconds (positive shows lines earlier), remembered per recording.
    static func offset(for song: String) -> Double {
        (UserDefaults.standard.dictionary(forKey: offsets) as? [String: Double])?[song] ?? 0
    }

    static func setOffset(_ value: Double, for song: String) {
        var all = (UserDefaults.standard.dictionary(forKey: offsets) as? [String: Double]) ?? [:]
        if abs(value) < 0.01 { all[song] = nil } else { all[song] = value }
        // Keep the list from growing without bound: drop the oldest entries beyond a few hundred.
        if all.count > 400 { for key in all.keys.sorted().prefix(all.count - 400) { all[key] = nil } }
        UserDefaults.standard.set(all, forKey: offsets)
    }
}
