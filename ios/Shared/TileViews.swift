import AppIntents
import SwiftUI
import UIKit

/// The two brand colours, shared by the app and its tiles.
enum Brand {
    static let ink = Color(red: 0x14 / 255, green: 0x21 / 255, blue: 0x3D / 255)
    static let inkSoft = Color(red: 0x2A / 255, green: 0x37 / 255, blue: 0x56 / 255)
    static let amber = Color(red: 0xF5 / 255, green: 0xA5 / 255, blue: 0x24 / 255)
    static let inkUI = UIColor(red: 0x14 / 255, green: 0x21 / 255, blue: 0x3D / 255, alpha: 1)
}

enum TextDirection {
    /// True when the first letter belongs to a right-to-left script (Arabic, Kurdish Sorani, Persian, Hebrew).
    static func isRightToLeft(_ text: String) -> Bool {
        for scalar in text.unicodeScalars {
            if (0x0590...0x08FF).contains(scalar.value) || (0xFB1D...0xFEFC).contains(scalar.value) { return true }
            if scalar.properties.isAlphabetic { return false }
        }
        return false
    }
}

/// One line as a tile shows it.
struct LyricRow: Hashable {
    let text: String
    /// When the line starts and ends on the clock; nothing when the song is paused or has no real timing.
    var from: Date? = nil
    var to: Date? = nil
    /// The line's place in the song, for jumping to it.
    var seconds: Double? = nil
}

/// Everything the three tiles draw from.
struct TileModel {
    /// The line before the sung one (if any), the sung line, and the ones after it.
    var rows: [LyricRow] = []
    /// Which of `rows` is the sung line.
    var currentRow = 0
    /// The next-lines tile's page: five lines that light up one after another.
    var pageRows: [LyricRow] = []
    /// The sung line's number in the song, counted from 1 (0 before the first line).
    var number = 0
    var showNumbers = false
    /// Shown large when there are no lines to show.
    var message = "♪"
    var title = ""
    var artist = ""
    var tint: [Double]? = nil
    var cover: Data? = nil
    var songStart: Date? = nil
    var duration: Double = 0
    var position: Double = 0

    var background: Color {
        if let t = tint, t.count == 3 { return Color(red: t[0], green: t[1], blue: t[2]) }
        return Brand.ink
    }

    var songLine: String { title + (artist.isEmpty || title.isEmpty ? "" : " · ") + artist }

    /// Nothing to sing along to: the song's name, or an invitation to play one.
    static func quiet(_ shared: SharedLyrics?, cover: Data?) -> TileModel {
        var m = TileModel()
        m.title = shared?.title ?? ""
        m.artist = shared?.artist ?? ""
        m.message = m.title.isEmpty ? "Play a song in 7x Lyrics" : "♪"
        m.tint = shared?.tint
        m.cover = cover
        m.duration = shared?.duration ?? 0
        m.position = shared?.position ?? 0
        return m
    }

    /// The tiles' content for the shared song when line `index` is the one being sung (-1 before the first line).
    static func make(_ shared: SharedLyrics, cover: Data?, sung index: Int) -> TileModel {
        guard !shared.texts.isEmpty else { return quiet(shared, cover: cover) }
        func row(_ k: Int) -> LyricRow {
            guard let start = shared.startedAt, shared.synced else {
                return LyricRow(text: shared.texts[k], seconds: shared.synced ? shared.times[k] : nil)
            }
            let end = k + 1 < shared.times.count ? shared.times[k + 1] : shared.times[k] + 5
            return LyricRow(text: shared.texts[k], from: start.addingTimeInterval(shared.times[k]),
                            to: start.addingTimeInterval(end), seconds: shared.times[k])
        }
        var m = TileModel()
        let sung = min(max(index, 0), shared.texts.count - 1)
        let first = max(sung - 1, 0)
        m.currentRow = sung - first
        m.rows = (first..<min(sung + 3, shared.texts.count)).map(row)
        if index < 0 {
            // Before the first line: a quiet note on top, the opening lines waiting below.
            m.rows.insert(LyricRow(text: "♪"), at: 0)
            m.currentRow = 0
        }
        let pageFirst = min(max(shared.pageStart ?? sung, 0), shared.texts.count - 1)
        m.pageRows = (pageFirst..<min(pageFirst + 5, shared.texts.count)).map(row)
        m.number = index + 1
        m.showNumbers = shared.showNumbers ?? false
        m.title = shared.title
        m.artist = shared.artist
        m.tint = shared.tint
        m.cover = cover
        m.songStart = shared.startedAt
        m.duration = shared.duration ?? 0
        m.position = shared.position
        return m
    }

    /// The line that is being sung at `now` according to the shared song.
    static func sungIndex(_ shared: SharedLyrics, now: Date) -> Int {
        let position = shared.startedAt.map { now.timeIntervalSince($0) } ?? shared.position
        return shared.times.lastIndex(where: { $0 <= position }) ?? -1
    }

    /// Made-up lines for previews and placeholders.
    static func sample(filling: Bool = false, now: Date = .now) -> TileModel {
        let texts = DemoSong.lines
        let times = texts.indices.map { Double($0) * DemoSong.step }
        let shared = SharedLyrics(title: DemoSong.title, artist: DemoSong.artist, times: times, texts: texts,
                                  startedAt: filling ? now.addingTimeInterval(-DemoSong.step * 1.4) : nil,
                                  position: DemoSong.step * 1.4, synced: true, duration: 180, pageStart: 0)
        return make(shared, cover: nil, sung: 1)
    }
}

// The tiles themselves need iOS 17; the build for older iOS (see run.sh trollstore) leaves them out.
#if !LEGACY
/// A bar that fills between two moments. The system draws it, so inside a tile it keeps moving
/// between the tile's refreshes.
struct LiveBar: View {
    let from: Date
    let to: Date
    var color: Color = .white

    var body: some View {
        ProgressView(timerInterval: from...to, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
            .progressViewStyle(.linear)
            .tint(color)
    }
}

/// Words that fill with light while they are sung, left to right or right to left with the script.
struct FillRow: View {
    let text: String
    var from: Date? = nil
    var to: Date? = nil
    var size: CGFloat = 14
    var weight: Font.Weight = .semibold
    var limit = 2
    /// How visible the words are before they are sung.
    var dim = 0.45
    /// How visible the words are when the line carries no timing at all.
    var plain = 1.0

    var body: some View {
        let rtl = TextDirection.isRightToLeft(text)
        let words = { (opacity: Double) in
            Text(text)
                .font(.system(size: size, weight: weight)).foregroundStyle(.white.opacity(opacity))
                .minimumScaleFactor(limit == 1 ? 0.5 : 1).lineLimit(limit)
                .multilineTextAlignment(rtl ? .trailing : .leading)
                .frame(maxWidth: .infinity, alignment: rtl ? .trailing : .leading)
        }
        if let from, let to, to > from {
            words(dim).overlay {
                // The bar takes the words' own size, so the bright copy is laid out exactly like the dim one.
                LiveBar(from: from, to: to).scaleEffect(x: rtl ? -1 : 1, y: 40)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .mask { words(1) }
            }
        } else {
            words(plain)
        }
    }
}

/// The main tile: the line before, the sung line large, and the lines after it.
struct KaraokeTile: View {
    let model: TileModel

    /// The sung line cut into up to three short rows at word breaks, so each row can fill in turn.
    static func pieces(_ text: String) -> [String] {
        let words = text.split(separator: " ").map(String.init)
        guard words.count > 1 else { return [text] }
        let total = text.count
        let rows = min(3, max(1, Int((Double(total) / 13.0).rounded(.up))))
        let target = Int((Double(total) / Double(rows)).rounded(.up))
        var out: [String] = []
        var current = ""
        for word in words {
            if current.isEmpty { current = word }
            else if current.count + 1 + word.count <= target + 2 || out.count == rows - 1 { current += " " + word }
            else { out.append(current); current = word }
        }
        if !current.isEmpty { out.append(current) }
        return out
    }

    private func plain(_ text: String, size: CGFloat, opacity: Double) -> some View {
        let rtl = TextDirection.isRightToLeft(text)
        return Text(text)
            .font(.system(size: size, weight: .semibold)).foregroundStyle(.white.opacity(opacity))
            .lineLimit(1).truncationMode(.tail)
            .frame(maxWidth: .infinity, alignment: rtl ? .trailing : .leading)
    }

    @ViewBuilder private func sung(_ r: LyricRow) -> some View {
        let parts = KaraokeTile.pieces(r.text)
        let total = max(1, parts.reduce(0) { $0 + $1.count })
        let big: CGFloat = parts.count >= 3 ? 23 : 27
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(parts.enumerated()), id: \.offset) { index, part in
                let before = parts.prefix(index).reduce(0) { $0 + $1.count }
                if let from = r.from, let to = r.to, to > from {
                    let length = to.timeIntervalSince(from)
                    FillRow(text: part, from: from.addingTimeInterval(length * Double(before) / Double(total)),
                            to: from.addingTimeInterval(length * Double(before + part.count) / Double(total)),
                            size: big, weight: .bold, limit: 1, dim: 0.42)
                } else {
                    FillRow(text: part, size: big, weight: .bold, limit: 1)
                }
            }
        }
    }

    var body: some View {
        // Rows keep their natural height; whatever does not fit is cut off above the footer.
        VStack(alignment: .leading, spacing: 5) {
            if model.rows.isEmpty {
                Text(model.message).font(.system(size: 24, weight: .bold)).foregroundStyle(.white.opacity(0.9))
                    .minimumScaleFactor(0.5).lineLimit(4).frame(maxWidth: .infinity, alignment: .leading)
            } else {
                ForEach(Array(model.rows.prefix(model.currentRow + 3).enumerated()), id: \.offset) { index, r in
                    // Every row is a button: touching it jumps the song to that line (on the iPhone's Home Screen).
                    Button(intent: SeekLineIntent(seconds: r.seconds ?? -1)) {
                        Group {
                            if index == model.currentRow { sung(r) }
                            // The line before and the one after next are plain; the sung line and the next one fill.
                            else if index < model.currentRow { plain(r.text, size: 12, opacity: 0.85) }
                            else if index == model.currentRow + 1 { FillRow(text: r.text, from: r.from, to: r.to, size: 14, limit: 2, dim: 0.45, plain: 0.6) }
                            else { plain(r.text, size: 12, opacity: 0.32) }
                        }
                        .fixedSize(horizontal: false, vertical: true)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(r.seconds == nil)
                }
            }
        }
        .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: .topLeading)
        .clipped()
        .padding(.bottom, 14)
        .overlay(alignment: .bottomLeading) {
            Text((model.showNumbers && model.number > 0 ? "#\(model.number) · " : "") + model.songLine)
                .font(.system(size: 9)).foregroundStyle(.white.opacity(0.5)).lineLimit(1)
        }
    }
}

/// The page tile: five lines that light up as they are sung. The page turns every few lines.
struct NextLinesTile: View {
    let model: TileModel

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if model.pageRows.isEmpty {
                Text("♪").font(.system(size: 22, weight: .bold)).foregroundStyle(.white.opacity(0.5))
            } else {
                ForEach(Array(model.pageRows.enumerated()), id: \.offset) { _, r in
                    FillRow(text: r.text, from: r.from, to: r.to, size: 15, limit: 2, dim: 0.42, plain: 0.75)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: .topLeading)
        .clipped()
    }
}

/// The song tile: its name, artist and a progress bar that moves by itself. The cover is its background.
struct SongTile: View {
    let model: TileModel

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Spacer(minLength: 0)
            Text(model.title.isEmpty ? "7x Lyrics" : model.title)
                .font(.system(size: 17, weight: .bold)).foregroundStyle(.white).lineLimit(2)
            if !model.artist.isEmpty {
                Text(model.artist).font(.system(size: 13, weight: .medium)).foregroundStyle(.white.opacity(0.8)).lineLimit(1)
            }
            if model.duration > 0 {
                if let start = model.songStart {
                    LiveBar(from: start, to: start.addingTimeInterval(model.duration)).padding(.top, 3)
                } else {
                    ProgressView(value: min(max(model.position / model.duration, 0), 1)).progressViewStyle(.linear).tint(.white).padding(.top, 3)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
    }
}

/// The song tile's background: the cover under a shade that keeps the words readable.
struct SongTileBackground: View {
    let model: TileModel

    var body: some View {
        ZStack {
            model.background
            if let data = model.cover, let image = UIImage(data: data) {
                Image(uiImage: image).resizable().scaledToFill()
            }
            LinearGradient(colors: [.black.opacity(0.05), .black.opacity(0.78)], startPoint: .center, endPoint: .bottom)
        }
    }
}
#endif
