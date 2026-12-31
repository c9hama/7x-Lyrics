import SwiftUI

/// What the app shows on the car's screen, with a live preview of the tiles and how to set them up.
struct CarTab: View {
    @EnvironmentObject private var engine: LyricsEngine
    @AppStorage(Prefs.nowPlayingLines) private var nowPlayingLines = true
    @AppStorage(Prefs.dashboardCard) private var dashboardCard = true

    var body: some View {
        Stack {
            List {
                #if LEGACY
                // The build for TrollStore: the car shows the full-screen lyrics view.
                Section {
                    place(symbol: "rectangle.inset.filled", title: "Full-screen lyrics",
                          detail: "Connect the iPhone to the car and open 7x Lyrics on the car's screen. Play a song in the Listen tab and the car shows its lyrics, line by line.")
                    place(symbol: "playpause.fill", title: "Buttons on the car's screen",
                          detail: "Previous, play or pause, and next. Tap the lyrics for Earlier and Later, which correct a song's timing, and Lines, whose arrows step through the lines.")
                } header: {
                    Text("In the car")
                } footer: {
                    Text("This build asks CarPlay for a screen of its own. iOS only allows that for apps Apple has approved for CarPlay, which is why it is installed with TrollStore.")
                }
                #else
                Section {
                    preview
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                } footer: {
                    Text(engine.hasSong ? "The tiles as they look right now for the playing song." : "The tiles with made-up lines. Play a song to see them follow it.")
                }

                Section("Where lyrics show in the car") {
                    place(symbol: "square.grid.2x2.fill", title: "Widgets page",
                          detail: "The Lyrics tile shows the sung line large and fills it as it is sung. On a small screen it takes up most of the page.")
                    Toggle(isOn: $nowPlayingLines) {
                        place(symbol: "play.rectangle.fill", title: "Now Playing",
                              detail: "The sung line takes the place of the song's title, and a lyrics picture the place of the cover.")
                    }
                    Toggle(isOn: $dashboardCard) {
                        place(symbol: "rectangle.grid.1x2.fill", title: "Dashboard",
                              detail: "A card with the sung line, under the music controls. The same card shows on the Lock Screen.")
                    }
                }

                Section {
                    step(1, "Connect the iPhone to the car, so CarPlay knows it.")
                    step(2, "On the iPhone, open Settings, then General, then CarPlay, and choose your car.")
                    step(3, "Open Widgets and add Lyrics, from 7x Lyrics.")
                    step(4, "Wide car screen? Add Lyrics: song and Lyrics: page too, each in its own stack, on either side of Lyrics.")
                } header: {
                    Text("Add the tiles, once")
                } footer: {
                    Text("The tiles and the Dashboard card need iOS 26 or later. Everything keeps working with the phone locked.")
                }

                Section {
                    place(symbol: "rectangle.inset.filled", title: "Full-screen lyrics",
                          detail: "A full-screen view for the car is built into this app, but iOS only shows it for apps Apple has approved for CarPlay. It stays switched off until then.")
                } header: {
                    Text("Not available yet")
                }
                #endif
            }
            .navigationTitle("Car")
        }
    }

    #if !LEGACY
    private var preview: some View {
        // Rebuilt every few seconds, so the made-up lines keep filling when nothing is playing.
        TimelineView(.periodic(from: .now, by: 8)) { _ in
            let model = engine.tileModel()
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    tile { SongTile(model: model) } background: { SongTileBackground(model: model) }
                    tile { KaraokeTile(model: model) } background: { model.background }
                    tile { NextLinesTile(model: model) } background: { model.background }
                }
                .padding(.horizontal, 16).padding(.vertical, 14)
            }
            .background(Color.black.opacity(0.9), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Preview of the three lyrics tiles")
        }
    }

    private func tile<Content: View, Background: View>(@ViewBuilder _ content: () -> Content, @ViewBuilder background: () -> Background) -> some View {
        content()
            .padding(14)
            .frame(width: 166, height: 166)
            .background { background() }
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
            .environment(\.colorScheme, .dark)
    }

    #endif

    private func place(symbol: String, title: String, detail: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: symbol).font(.title3).foregroundStyle(Brand.amber).frame(width: 30)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.body.weight(.semibold))
                Text(detail).font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 2)
    }

    private func step(_ number: Int, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text("\(number)").font(.subheadline.weight(.bold).monospacedDigit()).foregroundStyle(Brand.ink)
                .frame(width: 24, height: 24).background(Brand.amber, in: Circle())
                .accessibilityHidden(true)
            Text(text).font(.subheadline)
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Step \(number). \(text)")
    }
}
