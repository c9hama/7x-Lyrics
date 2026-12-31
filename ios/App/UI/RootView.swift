import SwiftUI

enum AppTab: Int {
    case listen, lyrics, car, settings
}

struct RootView: View {
    @EnvironmentObject private var engine: LyricsEngine
    @State private var tab = AppTab.listen

    var body: some View {
        TabView(selection: $tab) {
            ListenTab()
                .tabItem { Label("Listen", systemImage: "music.note.house") }
                .tag(AppTab.listen)
            LyricsTab(tab: $tab)
                .tabItem { Label("Lyrics", systemImage: "quote.bubble") }
                .tag(AppTab.lyrics)
            CarTab()
                .tabItem { Label("Car", systemImage: "car") }
                .tag(AppTab.car)
            SettingsTab()
                .tabItem { Label("Settings", systemImage: "gearshape") }
                .tag(AppTab.settings)
        }
        .onAppear {
            engine.start()
            #if DEBUG
            DebugBridge.shared.onTab = { index in tab = AppTab(rawValue: index) ?? .listen }
            DebugBridge.shared.start()
            #endif
        }
    }
}
