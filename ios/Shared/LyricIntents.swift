#if !LEGACY
import AppIntents
#endif
import Foundation

/// How a button inside a tile reaches the player. The app fills this in when it starts; in the
/// widget's own process it stays empty.
enum IntentBridge {
    nonisolated(unsafe) static var seek: ((Double) -> Void)?
}

#if !LEGACY
/// Jumps the song to a line. Declared as an audio intent, so the system runs it inside the app
/// (which is the one playing). CarPlay does not pass touches to tiles; this is for the tile on
/// the iPhone's own Home Screen.
struct SeekLineIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Jump to this line"
    static var isDiscoverable: Bool = false

    @Parameter(title: "Seconds") var seconds: Double

    init() {}
    init(seconds: Double) { self.seconds = seconds }

    func perform() async throws -> some IntentResult {
        let target = seconds
        await MainActor.run {
            guard target >= 0 else { return }
            IntentBridge.seek?(target)
        }
        return .result()
    }
}
#endif
