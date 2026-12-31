import ActivityKit
import SwiftUI
import WidgetKit

@main
struct LyricsWidgets: WidgetBundle {
    var body: some Widget {
        LyricsWidget()
        NextLinesWidget()
        SongWidget()
        LyricsCard()
    }
}

struct TileEntry: TimelineEntry {
    let date: Date
    let model: TileModel
}

/// Builds the tiles' timeline from the song the app shared. The app reloads the tiles whenever a
/// new line is about to be sung; the entries after the first are a fallback for when it cannot.
struct TileProvider: TimelineProvider {
    /// Only the song tile shows the cover and can do without an entry for every line.
    var forSongTile = false

    func placeholder(in context: Context) -> TileEntry { TileEntry(date: .now, model: .sample()) }

    func getSnapshot(in context: Context, completion: @escaping (TileEntry) -> Void) {
        if context.isPreview { completion(placeholder(in: context)); return }
        completion(entries(now: .now).first ?? placeholder(in: context))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<TileEntry>) -> Void) {
        completion(Timeline(entries: entries(now: .now), policy: .never))
    }

    private func entries(now: Date) -> [TileEntry] {
        let shared = SharedLyrics.load()
        let cover = forSongTile ? SharedCover.load() : nil
        guard let shared, !shared.texts.isEmpty else { return [TileEntry(date: now, model: .quiet(shared, cover: cover))] }
        let current = shared.index ?? TileModel.sungIndex(shared, now: now)
        var out = [TileEntry(date: now, model: .make(shared, cover: cover, sung: current))]
        guard let start = shared.startedAt, !forSongTile else { return out }
        for i in max(current + 1, 0)..<shared.texts.count {
            out.append(TileEntry(date: start.addingTimeInterval(shared.times[i]), model: .make(shared, cover: nil, sung: i)))
        }
        return out
    }
}

struct LyricsWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "Lyrics", provider: TileProvider()) { entry in
            KaraokeTile(model: entry.model)
                .containerBackground(for: .widget) { entry.model.background }
        }
        .configurationDisplayName("Lyrics")
        .description("The line being sung, large, with the next lines under it.")
        .supportedFamilies([.systemSmall])
        .containerBackgroundRemovable(false)
    }
}

struct NextLinesWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "LyricsNext", provider: TileProvider()) { entry in
            NextLinesTile(model: entry.model)
                .containerBackground(for: .widget) { entry.model.background }
        }
        .configurationDisplayName("Lyrics: page")
        .description("A page of lines that light up as they are sung. On a wide car screen, place it to the right of Lyrics.")
        .supportedFamilies([.systemSmall])
        .containerBackgroundRemovable(false)
    }
}

struct SongWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "LyricsSong", provider: TileProvider(forSongTile: true)) { entry in
            SongTile(model: entry.model)
                .containerBackground(for: .widget) { SongTileBackground(model: entry.model) }
        }
        .configurationDisplayName("Lyrics: song")
        .description("The playing song's cover, name and progress. On a wide car screen, place it to the left of Lyrics.")
        .supportedFamilies([.systemSmall])
        .containerBackgroundRemovable(false)
    }
}

/// The card on the Lock Screen and on CarPlay's dashboard. The app sends each line; the words fill by themselves.
struct LyricsCard: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: LyricsAttributes.self) { context in
            CardContent(state: context.state)
                .activityBackgroundTint(Brand.ink)
                .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.center) {
                    FillRow(text: context.state.line, from: context.state.start, to: context.state.end, size: 16, weight: .bold, limit: 2, dim: 0.5)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    Text(context.state.title).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                }
            } compactLeading: {
                Image(systemName: "music.note").foregroundStyle(Brand.amber)
            } compactTrailing: {
                Image(systemName: "quote.bubble").foregroundStyle(Brand.amber)
            } minimal: {
                Image(systemName: "music.note").foregroundStyle(Brand.amber)
            }
        }
        .supplementalActivityFamilies([.small])
    }
}

struct CardContent: View {
    @Environment(\.activityFamily) private var family
    let state: LyricsAttributes.ContentState

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            // The sung line fills as it is sung; the next line starts filling by itself if an update is late.
            FillRow(text: state.line, from: state.start, to: state.end, size: family == .small ? 17 : 20, weight: .bold, limit: 2, dim: 0.5)
            if !state.next.isEmpty {
                FillRow(text: state.next, from: state.end, to: state.nextEnd, size: 13, weight: .medium, limit: 1, dim: 0.55, plain: 0.6)
            }
            if family != .small || state.showNumber {
                Text((state.showNumber ? "#\(state.index) · " : "") + state.title + (state.artist.isEmpty ? "" : " · " + state.artist))
                    .font(.system(size: 10)).foregroundStyle(.white.opacity(0.5)).lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
    }
}
