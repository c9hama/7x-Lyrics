import SwiftUI
import UIKit
import WidgetKit

/// Follows the player: finds the playing song's lyrics, knows which line is being sung, and keeps
/// every place that shows lyrics up to date: the phone's lyrics screen, the system's "now playing"
/// display, the lock-screen and dashboard card, and the widget tiles.
@MainActor
final class LyricsEngine: ObservableObject {
    static let shared = LyricsEngine()

    @Published private(set) var hasSong = false
    @Published private(set) var title = ""
    @Published private(set) var artist = ""
    @Published private(set) var lines: [TimedLine] = []
    /// The line being sung; -1 before the first one.
    @Published private(set) var current = -1
    @Published private(set) var synced = true
    @Published private(set) var source = ""
    @Published private(set) var searching = false
    @Published private(set) var playing = false
    @Published private(set) var advert = false
    @Published private(set) var position = 0.0
    @Published private(set) var duration = 0.0
    @Published private(set) var cover: UIImage?
    @Published private(set) var tint = Brand.inkUI
    /// This song's timing correction in seconds; positive shows lines earlier.
    @Published private(set) var offset = 0.0

    /// How long before a line's own time each place is updated. Each value is the measured time an
    /// update takes to reach that place, so the line appears as it starts.
    private enum Lead {
        static let phone = 0.15
        static let nowPlaying = 0.5
        static let card = 1.4
        static let tiles = 1.8
    }

    private let player = WebPlayer.shared
    private let card = LiveCard()
    private var timer: Timer?
    private var songKey = ""
    private var videoId: String?
    private var coverAddress: String?
    private var shownNowPlaying = -2
    private var shownCard = -2
    private var shownTiles = -2
    private var pageStart = 0
    private var sharedSignature = ""
    private var nowPlayingOn = true
    private var cardOn = true
    /// Shows line numbers on the car's displays, for timing measurements during development.
    var showNumbers = false { didSet { shownNowPlaying = -2; shownCard = -2; shareWithTiles(force: true) } }

    private init() {}

    func start() {
        guard timer == nil else { return }
        Prefs.registerDefaults()
        nowPlayingOn = Prefs.showsNowPlayingLines
        cardOn = Prefs.showsDashboardCard
        IntentBridge.seek = { [weak self] seconds in self?.seek(toSongTime: seconds) }
        card.endLeftovers()
        player.onSnapshot = { [weak self] snapshot in self?.received(snapshot) }
        player.start()
        timer = Timer.scheduledTimer(withTimeInterval: 0.2, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
    }

    /// Where the song is right now, with this song's timing correction applied: the position the lines are matched against.
    var songPosition: Double {
        #if DEBUG
        if let demoStarted { return Date().timeIntervalSince(demoStarted).truncatingRemainder(dividingBy: demoLength) }
        #endif
        return player.positionNow + offset
    }

    // MARK: Actions from the screens

    func togglePlay() { player.togglePlay() }
    func next() { player.next() }
    func previous() { player.previous() }

    func seek(toLine index: Int) {
        guard lines.indices.contains(index), synced else { return }
        player.seek(to: max(lines[index].time - offset, 0))
        current = index
        position = max(lines[index].time - offset, 0)
        forgetShown()
    }

    /// A jump asked for by a tile's button, in the song's own time.
    func seek(toSongTime seconds: Double) {
        player.seek(to: max(seconds - offset, 0))
        forgetShown()
    }

    func adjustOffset(by step: Double) { setOffset(offset + step) }
    func resetOffset() { setOffset(0) }

    private func setOffset(_ value: Double) {
        offset = min(max((value * 10).rounded() / 10, -10), 10)
        if !songKey.isEmpty { Prefs.setOffset(offset, for: songKey) }
        forgetShown()
        shareWithTiles(force: true)
    }

    private func forgetShown() {
        shownNowPlaying = -2
        shownCard = -2
        shownTiles = -2
    }

    #if DEBUG
    // MARK: A made-up song, for screenshots and clips (real lyrics cannot be shown in public)

    private var demoStarted: Date?
    private let demoLength = 44.0

    /// Plays the made-up demo song on every display, in a loop, without the player. The cover is
    /// Documents/demo-cover.png if that file exists.
    func startDemo() {
        let words = DemoSong.lines + ["Hold on, the morning finds a way", "Paper boats, paper boats, home before the day"]
        var demo: [TimedLine] = []
        var time = 6.0
        for (i, text) in words.enumerated() {
            demo.append(TimedLine(time: time, text: text))
            // A longer silence after the fourth line, so the clip shows a break as well.
            time += i == 3 ? 12 : 3.6
        }
        songKey = "demo"
        videoId = nil
        hasSong = true
        advert = false
        searching = false
        title = DemoSong.title
        artist = DemoSong.artist
        lines = demo
        synced = true
        source = "demo"
        offset = 0
        duration = demoLength
        playing = true
        current = -1
        let file = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("demo-cover.png")
        cover = UIImage(contentsOfFile: file.path)
        tint = cover?.backdropColor ?? Brand.inkUI
        demoStarted = Date()
        forgetShown()
        appLog("demo: the made-up song is playing")
    }

    func stopDemo() {
        guard demoStarted != nil else { return }
        demoStarted = nil
        songKey = ""
        hasSong = false
        lines = []
        cover = nil
        tint = Brand.inkUI
        appLog("demo: off")
    }
    #endif

    // MARK: Following the player

    private func received(_ s: PlayerSnapshot) {
        #if DEBUG
        if demoStarted != nil { return }
        #endif
        if s.isAdvert != advert {
            advert = s.isAdvert
            appLog(advert ? "advert: started, muted; lyrics wait" : "advert: over")
            if advert {
                player.clearLine()
                forgetShown()
            }
        }
        guard !s.isAdvert else { return }
        let wasPlaying = playing
        playing = s.isPlaying
        duration = s.duration
        position = s.position
        hasSong = s.hasPlayer && !s.title.isEmpty
        if !s.title.isEmpty, s.duration > 0 { songChanged(s) }
        if wasPlaying != playing { playStateChanged() }
        shareWithTiles()
    }

    private func songChanged(_ s: PlayerSnapshot) {
        // The recording's id identifies the song; names alone can change while the same recording plays.
        let key = s.videoId ?? "\(s.title)|\(s.artist)|\(Int(s.duration))"
        if key == songKey {
            // The same recording can report another picture later: an advert before it shows its own first.
            if s.artworkURL != coverAddress { loadCover(s.artworkURL, for: key) }
            guard s.title != title || s.artist != artist else { return }
            title = s.title
            artist = s.artist
            if lines.isEmpty, !searching { lookUp(key, s) }
            return
        }
        songKey = key
        videoId = s.videoId
        title = s.title
        artist = s.artist
        lines = []
        current = -1
        synced = true
        source = ""
        offset = Prefs.offset(for: key)
        pageStart = 0
        forgetShown()
        player.clearLine()
        appLog(String(format: "lyrics: new song (%.0f s, recording id %@)", s.duration, s.videoId == nil ? "unknown" : "known"))
        loadCover(s.artworkURL, for: key)
        lookUp(key, s)
    }

    private func lookUp(_ key: String, _ s: PlayerSnapshot) {
        searching = true
        let started = Date()
        Task {
            let found = await SongLyrics.find(videoId: s.videoId, title: s.title, artist: s.artist, duration: s.duration)
            guard key == self.songKey else { return }
            self.searching = false
            if let found {
                self.lines = found.lines
                self.synced = found.synced
                self.source = found.source
                appLog(String(format: "lyrics: %d lines from %@ after %.1f s", found.lines.count, found.source, Date().timeIntervalSince(started)))
            } else {
                appLog(String(format: "lyrics: nothing found after %.1f s", Date().timeIntervalSince(started)))
                if self.cardOn, self.playing { self.card.show(self.quietCard()) }
            }
            self.forgetShown()
            self.shareWithTiles(force: true)
        }
    }

    /// Fetches the song's cover and takes the background colour from it.
    private func loadCover(_ address: String?, for key: String) {
        coverAddress = address
        guard let address, let url = URL(string: address), url.scheme == "https" else {
            cover = nil
            tint = Brand.inkUI
            SharedCover.save(nil)
            return
        }
        Task {
            guard let (data, _) = try? await URLSession.shared.data(from: url), let image = UIImage(data: data) else { return }
            guard key == self.songKey else { return }
            self.tint = image.backdropColor
            self.cover = image
            SharedCover.save(image.squareJPEG())
            // Redraw what is already on show in the new colours.
            self.shownNowPlaying = -2
            self.shareWithTiles(force: true)
        }
    }

    private func playStateChanged() {
        forgetShown()
        if !playing, cardOn, !lines.isEmpty { card.show(cardState(for: current, base: nil)) }
        shareWithTiles(force: true)
    }

    private func index(at position: Double) -> Int {
        var found = -1
        for (i, line) in lines.enumerated() where line.time <= position { found = i }
        return found
    }

    private func text(_ i: Int) -> String { lines.indices.contains(i) ? lines[i].text : "" }

    /// Five times a second: which line is being sung, and does any place need the next one yet?
    private func tick() {
        let wantsNowPlaying = Prefs.showsNowPlayingLines
        if wantsNowPlaying != nowPlayingOn {
            nowPlayingOn = wantsNowPlaying
            shownNowPlaying = -2
            if !wantsNowPlaying { player.clearLine() }
        }
        let wantsCard = Prefs.showsDashboardCard
        if wantsCard != cardOn {
            cardOn = wantsCard
            shownCard = -2
            if !wantsCard { card.end() }
        }
        guard hasSong, !advert, !lines.isEmpty else { return }
        let base = songPosition
        let now = index(at: base + Lead.phone)
        if now != current { current = now }
        guard playing else { return }

        if cardOn {
            let line = index(at: base + Lead.card)
            if line != shownCard {
                shownCard = line
                card.show(cardState(for: line, base: base))
            }
        }
        let tile = index(at: base + Lead.tiles)
        if tile != shownTiles {
            shownTiles = tile
            shareWithTiles(force: true, index: tile)
        }
        if nowPlayingOn {
            let line = index(at: base + Lead.nowPlaying)
            if line != shownNowPlaying {
                shownNowPlaying = line
                let picture = NowPlayingPicture.draw(previous: text(line - 1), current: line >= 0 ? text(line) : "♪", next: text(line + 1),
                                                     after: text(line + 2), cover: cover, tint: tint, number: showNumbers ? line + 1 : nil)
                player.showLine(line >= 0 ? text(line) : "♪", next: text(line + 1),
                                song: (synced ? "" : "Not synced · ") + title + (artist.isEmpty ? "" : " · " + artist), picture: picture)
            }
        }
    }

    // MARK: The card

    private func quietCard() -> LyricsAttributes.ContentState {
        LyricsAttributes.ContentState(title: title, artist: artist, line: "♪", next: "", index: 0)
    }

    /// The card's content for a line. With `base` (the song's position now) the words fill as they are sung;
    /// without it (paused) they stand still.
    private func cardState(for line: Int, base: Double?) -> LyricsAttributes.ContentState {
        var state = LyricsAttributes.ContentState(title: title, artist: artist, line: line >= 0 ? text(line) : "♪", next: text(line + 1),
                                                  index: line + 1, showNumber: showNumbers)
        guard let base, synced, playing else { return state }
        let zero = Date().addingTimeInterval(-base)
        func moment(_ i: Int) -> Date? {
            if lines.indices.contains(i) { return zero.addingTimeInterval(lines[i].time) }
            if i == lines.count, let last = lines.last { return zero.addingTimeInterval(last.time + 5) }
            return nil
        }
        state.start = line >= 0 ? moment(line) : nil
        state.end = moment(line + 1)
        state.nextEnd = moment(line + 2)
        return state
    }

    // MARK: The tiles

    /// The song as the tiles need it, for line `index` (nothing means "work it out from the clock").
    private func shared(index: Int?) -> SharedLyrics {
        let base = songPosition
        return SharedLyrics(title: title, artist: artist, times: lines.map(\.time), texts: lines.map(\.text),
                            startedAt: playing && !lines.isEmpty ? Date().addingTimeInterval(-base) : nil, position: base, synced: synced,
                            index: index, tint: tintValues, duration: duration > 0 ? duration : nil, pageStart: pageStart,
                            showNumbers: showNumbers ? true : nil)
    }

    private var tintValues: [Double]? {
        guard cover != nil else { return nil }
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        tint.getRed(&r, green: &g, blue: &b, alpha: &a)
        return [Double(r), Double(g), Double(b)]
    }

    /// What the tiles would show right now; used by the app's own preview of them.
    func tileModel() -> TileModel {
        guard hasSong else { return .sample(filling: true) }
        let s = shared(index: nil)
        guard !lines.isEmpty else { return .quiet(s, cover: cover?.squareJPEG()) }
        return .make(s, cover: cover?.squareJPEG(), sung: current)
    }

    /// Hands the song to the tiles and asks the system to redraw them. Without `index` this only
    /// happens when something changed (song, play state, a jump); with it, for every new line.
    private func shareWithTiles(force: Bool = false, index: Int? = nil) {
        #if !LEGACY   // no tiles in the build for older iOS
        guard hasSong || force else { return }
        let base = songPosition
        // The clock moment at which the song was at zero; it only moves on a jump or a stall.
        let anchor = Date().addingTimeInterval(-base).timeIntervalSinceReferenceDate
        let bucket = playing ? Int((anchor / 1.5).rounded()) : -1
        let signature = "\(songKey)|\(lines.count)|\(playing)|\(bucket)|\(playing ? 0 : Int(base))|\(offset)"
        guard force || signature != sharedSignature else { return }
        sharedSignature = signature

        // The page tile shows five lines and turns when the sung line reaches its fourth, or leaves the
        // page (a jump or a new song), so it needs redrawing only every few lines.
        var turnPage = false
        let sung = index ?? shownTiles
        if index == nil || sung < pageStart - 1 || sung >= pageStart + 3 {
            pageStart = max(sung, 0)
            turnPage = true
        }
        let status = shared(index: index).save()
        if status != 0 { appLog("tiles: could not share the song (status \(status))") }

        // Redraws asked at the same instant collide (all but one are dropped), so each tile is asked in turn.
        // The song tile is asked a second time later: it changes rarely, and a missed redraw would leave it
        // on the previous song until the next one.
        WidgetCenter.shared.reloadTimelines(ofKind: "Lyrics")
        if index == nil {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.3) { WidgetCenter.shared.reloadTimelines(ofKind: "LyricsNext") }
            for delay in [2.6, 9.0] {
                DispatchQueue.main.asyncAfter(deadline: .now() + delay) { WidgetCenter.shared.reloadTimelines(ofKind: "LyricsSong") }
            }
        } else if turnPage {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.3) { WidgetCenter.shared.reloadTimelines(ofKind: "LyricsNext") }
        }
        #if DEBUG
        if let index { appLog(String(format: "tiles: line %d asked at %.1f s", index + 1, base)) }
        #endif
        #endif
    }
}
