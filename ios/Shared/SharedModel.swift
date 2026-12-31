#if !LEGACY
import ActivityKit
#endif
import Foundation
import Security

/// Everything the app hands to its widget tiles goes through one keychain access group.
/// An app group would be the usual way, but a free Apple account's signing cannot register one,
/// while it does allow a keychain group under the team's own prefix.
enum SharedStore {
    static let group = "com.sevenxdevs.lyrics.shared"

    /// The entry's place in the keychain. `grouped` names the group the app and its tiles were built to
    /// share. Without it the entry goes to whichever group comes first for this copy of the app, which
    /// is what still works when the app was signed again by someone else's tool and Apple ID: such
    /// tools give the app and its tiles a common first group, but not the one named here.
    private static func query(_ name: String, grouped: Bool) -> [String: Any] {
        var q: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                kSecAttrService as String: "com.sevenxdevs.lyrics." + name,
                                kSecAttrAccount as String: "current"]
        if grouped {
            let prefix = Bundle.main.object(forInfoDictionaryKey: "AppIdentifierPrefix") as? String ?? ""
            q[kSecAttrAccessGroup as String] = prefix + group
        }
        return q
    }

    static func read(_ name: String) -> Data? {
        for grouped in [true, false] {
            var q = query(name, grouped: grouped)
            q[kSecReturnData as String] = true
            q[kSecMatchLimit as String] = kSecMatchLimitOne
            var out: CFTypeRef?
            if SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data { return data }
        }
        return nil
    }

    /// Stores the data, or removes the entry when given nothing. Returns the keychain's status; 0 means done.
    @discardableResult
    static func write(_ name: String, _ data: Data?) -> Int32 {
        var status: Int32 = 0
        for grouped in [true, false] {
            SecItemDelete(query(name, grouped: grouped) as CFDictionary)
            guard let data else { continue }
            var add = query(name, grouped: grouped)
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
            status = SecItemAdd(add as CFDictionary, nil)
            if status == errSecSuccess { return 0 }
        }
        return status
    }
}

/// The playing song as the tiles need it: every line with its time, and where the song is.
struct SharedLyrics: Codable {
    var title: String
    var artist: String
    var times: [Double]
    var texts: [String]
    /// The moment on the clock at which the song's position was zero, while it is playing.
    var startedAt: Date?
    /// The position at the time of writing, used while paused.
    var position: Double
    /// False when the lines carry no real timing (they are then shown without the fill effect).
    var synced: Bool
    /// The line the app wants shown right now. It asks a little early, to allow for the trip to the car's screen.
    var index: Int? = nil
    /// The cover's colour (red, green, blue) for the tiles' background.
    var tint: [Double]? = nil
    /// The song's length in seconds, for the song tile's progress bar.
    var duration: Double? = nil
    /// The first line of the page shown by the next-lines tile, which turns like a page.
    var pageStart: Int? = nil
    /// Shows line numbers in the tiles, for timing measurements during development.
    var showNumbers: Bool? = nil

    static func load() -> SharedLyrics? {
        guard let data = SharedStore.read("lines") else { return nil }
        return try? JSONDecoder().decode(SharedLyrics.self, from: data)
    }

    @discardableResult
    func save() -> Int32 {
        guard let data = try? JSONEncoder().encode(self) else { return -1 }
        return SharedStore.write("lines", data)
    }
}

/// The playing song's cover as a small JPEG.
enum SharedCover {
    static func load() -> Data? { SharedStore.read("cover") }
    static func save(_ data: Data?) { SharedStore.write("cover", data) }
}

/// What the lock-screen and dashboard card shows. One card lives across songs, so the song's
/// name travels with each update.
#if LEGACY
/// Older iOS has no Live Activities; the card's state type is kept so the rest of the app reads the same.
protocol CardAttributes {}
#else
typealias CardAttributes = ActivityAttributes
#endif

struct LyricsAttributes: CardAttributes {
    struct ContentState: Codable, Hashable {
        var title: String
        var artist: String
        var line: String
        var next: String
        var index: Int
        /// When the line starts and ends, and when the next one ends, so the words can fill as they are sung.
        var start: Date? = nil
        var end: Date? = nil
        var nextEnd: Date? = nil
        var showNumber: Bool = false
    }
    var startedAt: Date
}

/// A made-up song for previews and placeholders, so no real lyrics are ever shown as samples.
enum DemoSong {
    static let title = "Paper Boats"
    static let artist = "The Examples"
    static let lines = [
        "Hold on, the current knows the way",
        "Paper boats, paper boats, drifting into day",
        "Every word we couldn't say",
        "Floating somewhere far away",
        "Ink on the water, ink on the sky",
        "Folded corners, wave goodbye",
    ]
    static let step: TimeInterval = 4
}
