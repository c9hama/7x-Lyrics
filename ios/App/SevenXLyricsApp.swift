import SwiftUI

@main
struct SevenXLyricsApp: App {
    @StateObject private var player = WebPlayer.shared
    @StateObject private var engine = LyricsEngine.shared

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(player)
                .environmentObject(engine)
                .tint(Brand.amber)
                // The player's page and the lyrics are dark by nature, so the whole app is.
                .preferredColorScheme(.dark)
        }
    }
}
