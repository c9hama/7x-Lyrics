import UIKit

/// The full-screen lyrics view for the car, in the Android app's design: the sung line large and
/// filling with light as it is sung, the other lines smaller and fainter around it and scrolling as the
/// song moves on, the cover on the right fading into a background of its colour.
///
/// It is built with UIKit and Core Animation on purpose. In the car's window, SwiftUI content is only
/// redrawn when a touch arrives (seen in the simulator: a SwiftUI version froze between touches while
/// a plain label beside it kept updating), whereas these redraw by themselves.
///
/// The iPhone only gives an app a screen of its own in the car when Apple has granted it a CarPlay
/// permission that allows drawing (navigation apps have it). Until this app holds one, nothing shows
/// this view on a real car; it runs in Xcode's simulator, which does not check.
final class CarLyricsViewController: UIViewController {
    private let engine = LyricsEngine.shared
    /// Set by the development preview to stand in for the car's side bar; in the car the system's own inset is used.
    var sideBarForPreview: CGFloat?

    private let backdrop = CAGradientLayer()
    private let coverView = UIImageView()
    private let coverFade = CAGradientLayer()
    /// A shade down the right edge, so the car's own buttons stay readable on a bright cover.
    private let buttonShade = CAGradientLayer()
    private let linesHost = UIView()
    private let column = LyricsColumnView()
    /// Whether the car says it is day or night, when it has told the app; otherwise the view's own surroundings say.
    static var carStyle: UIUserInterfaceStyle?
    /// Development only: slows the change of line down so it can be looked at.
    static var slowMotion = false
    /// How long before a line's own time it starts moving into place, so that it has arrived when its words begin.
    private static let arrival = 0.35
    private let messageLabel = UILabel()
    private let titleLabel = UILabel()
    private let artistLabel = UILabel()
    private let timeLabel = UILabel()
    private let progressTrack = UIView()
    private let progressFill = UIView()
    private var timer: Timer?

    // What is on screen now, to tell when something needs redrawing.
    private var shownCover: UIImage?
    private var shownTint: UIColor?
    private var shownSong = "\u{0}"
    private var shownIndex = Int.min
    private var shownPlaying = false
    private var shownLinesKey = ""
    private var shownMessage = ""
    private var shownSize = CGSize.zero
    private var shownLeft: CGFloat = -1
    private var shownSecond = -1
    private var timeWidth: CGFloat = 0
    private var shownDimmed = false
    /// What the column shows: the song's lines, with a break wherever the singing stops for a while.
    private var items: [CarItem] = []
    // A short note in the artist's row after the timing was corrected from the car.
    private var notedSong = "\u{0}"
    private var notedOffset = 0.0
    private var note = ""
    private var noteUntil: Date?
    /// When the search for the playing song's lyrics began; the "looking" message only shows if it takes a while.
    private var searchingSince: Date?
    private var shownLight: Bool?
    private var palette = Palette.dark(Brand.inkUI)
    private var shownOffset = 0.0
    private var lastPosition = 0.0

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        backdrop.startPoint = CGPoint(x: 0, y: 0)
        backdrop.endPoint = CGPoint(x: 1, y: 1)
        view.layer.addSublayer(backdrop)

        coverView.contentMode = .scaleAspectFill
        coverView.clipsToBounds = true
        coverFade.startPoint = CGPoint(x: 0, y: 0.5)
        coverFade.endPoint = CGPoint(x: 1, y: 0.5)
        coverFade.colors = [UIColor.clear.cgColor, UIColor.black.withAlphaComponent(0.05).cgColor, UIColor.black.withAlphaComponent(0.75).cgColor, UIColor.black.cgColor]
        coverView.layer.mask = coverFade
        view.addSubview(coverView)
        buttonShade.startPoint = CGPoint(x: 0, y: 0.5)
        buttonShade.endPoint = CGPoint(x: 1, y: 0.5)
        view.layer.addSublayer(buttonShade)

        linesHost.clipsToBounds = true
        view.addSubview(linesHost)
        linesHost.addSubview(column)

        messageLabel.numberOfLines = 3
        view.addSubview(messageLabel)
        view.addSubview(titleLabel)
        view.addSubview(artistLabel)
        timeLabel.textAlignment = .right
        view.addSubview(timeLabel)
        view.addSubview(progressTrack)
        view.addSubview(progressFill)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        timer?.invalidate()
        // The view reads the song's state several times a second and redraws only what changed.
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.refresh() }
        }
        refresh()
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        timer?.invalidate()
        timer = nil
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        refresh()
    }

    override func viewSafeAreaInsetsDidChange() {
        super.viewSafeAreaInsetsDidChange()
        refresh()
    }

    // MARK: Measurements

    private struct Metrics {
        let size: CGSize
        /// Left edge of the usable area (after the car's own side bar).
        let left: CGFloat
        let big: CGFloat
        let coverShare: CGFloat
        var areaWidth: CGFloat { size.width - left }
        var textX: CGFloat { left + areaWidth * 0.045 }
        /// The words stop short of the cover; without a cover they use most of the width.
        var textWidth: CGFloat { areaWidth * (coverShare > 0 ? 1 - coverShare - 0.07 : 0.84) - areaWidth * 0.045 }
        var coverFrame: CGRect {
            let w = areaWidth * (coverShare + 0.12)
            return CGRect(x: size.width - w, y: 0, width: w, height: size.height)
        }
    }

    private func metrics() -> Metrics {
        let size = view.bounds.size
        let left = sideBarForPreview ?? view.safeAreaInsets.left
        let area = size.width - left
        let wide = area / max(size.height, 1) >= 1.9
        return Metrics(size: size, left: left, big: min(size.height * 0.145, area * 0.07),
                       coverShare: engine.cover == nil ? 0 : (wide ? 0.30 : 0.34))
    }

    // MARK: Redrawing what changed

    private func refresh() {
        guard isViewLoaded, view.bounds.width > 0 else { return }
        let m = metrics()
        // The look: dark words on a light wash of the cover's colour by day, white on a dark wash at night.
        // "Auto" follows the car, which tells its screens whether it is day or night.
        let look = Prefs.carLookValue
        let carSays = CarLyricsViewController.carStyle ?? traitCollection.userInterfaceStyle
        let light = look == "light" || (look != "dark" && carSays == .light)
        let restyled = light != shownLight || engine.tint != shownTint
        if restyled {
            if shownLight != nil {
                // Colours change together, in a short fade, so dusk or a new song does not flip the screen in one frame.
                let fade = CATransition()
                fade.type = .fade
                fade.duration = 0.6
                view.layer.add(fade, forKey: "look")
            }
            #if DEBUG
            if shownLight != light { appLog("car view: \(light ? "light" : "dark") look (setting \(look), the car says \(carSays == .light ? "day" : "night"))") }
            #endif
            shownLight = light
            palette = light ? .light(engine.tint) : .dark(engine.tint)
        }
        // The car's side bar can take its place after the first layout, which moves everything as a resize does.
        let resized = m.size != shownSize || m.left != shownLeft || restyled
        shownSize = m.size
        shownLeft = m.left

        // Background and cover, in the cover's colour.
        if resized { CATransaction.begin(); CATransaction.setDisableActions(true); backdrop.frame = view.bounds; CATransaction.commit() }
        if resized {
            shownTint = engine.tint
            CATransaction.begin(); CATransaction.setDisableActions(true)
            backdrop.colors = palette.backdrop
            buttonShade.colors = [palette.shade.withAlphaComponent(0).cgColor, palette.shade.cgColor]
            CATransaction.commit()
            view.backgroundColor = palette.light ? UIColor(cgColor: palette.backdrop[2]) : .black
            messageLabel.textColor = palette.ink.withAlphaComponent(0.8)
            titleLabel.textColor = palette.ink
            artistLabel.textColor = palette.ink.withAlphaComponent(0.7)
            timeLabel.textColor = palette.ink.withAlphaComponent(0.6)
            progressTrack.backgroundColor = palette.ink.withAlphaComponent(0.22)
            progressFill.backgroundColor = palette.ink.withAlphaComponent(0.9)
        }
        if engine.cover !== shownCover || resized {
            let changed = engine.cover !== shownCover
            shownCover = engine.cover
            coverView.frame = m.coverFrame
            CATransaction.begin(); CATransaction.setDisableActions(true)
            coverFade.frame = coverView.bounds
            // The cover only comes up where the words end, so its own lettering cannot run under them.
            let edge = Double(max(min((m.textX + m.textWidth - m.coverFrame.minX) / max(m.coverFrame.width, 1), 0.5), 0))
            coverFade.locations = [0, NSNumber(value: edge), NSNumber(value: edge + 0.24), NSNumber(value: edge + 0.46)]
            let shade = m.areaWidth * 0.22
            buttonShade.frame = CGRect(x: m.size.width - shade, y: 0, width: shade, height: m.size.height)
            buttonShade.isHidden = engine.cover == nil
            CATransaction.commit()
            if changed {
                UIView.transition(with: coverView, duration: 0.6, options: [.transitionCrossDissolve, .allowUserInteraction]) {
                    self.coverView.image = self.engine.cover
                }
            }
        }

        // The song's name, artist and progress along the bottom.
        let song = engine.hasSong ? engine.title + "\u{1}" + engine.artist + "\u{1}\(engine.synced)" : ""
        if song != notedSong {
            // A new song brings its own remembered correction; that is not news.
            notedSong = song
            notedOffset = engine.offset
            noteUntil = nil
        } else if engine.offset != notedOffset {
            notedOffset = engine.offset
            note = engine.offset == 0 ? "Lines on time" : String(format: "Lines %.1f s %@", abs(engine.offset), engine.offset > 0 ? "earlier" : "later")
            noteUntil = Date().addingTimeInterval(2.5)
        }
        let footerHeight = layoutFooter(m, songChanged: song != shownSong || resized)
        shownSong = song
        if engine.hasSong, engine.duration > 0 {
            let fraction = CGFloat(min(max(engine.songPosition / engine.duration, 0), 1))
            progressFill.frame = CGRect(x: progressTrack.frame.minX, y: progressTrack.frame.minY, width: progressTrack.frame.width * fraction, height: progressTrack.frame.height)
        }

        // Either a message or the lines.
        let hostFrame = CGRect(x: m.textX, y: m.size.height * 0.03, width: m.textWidth, height: m.size.height * 0.97 - footerHeight - m.size.height * 0.03)
        linesHost.frame = hostFrame
        let message: String
        if engine.advert { message = "An advert is playing.\nLyrics continue after it." }
        else if !engine.hasSong { message = "Play a song in 7x Lyrics on your iPhone" }
        else if engine.lines.isEmpty, engine.searching {
            // Most searches take under a second; saying so each time would only flicker.
            if searchingSince == nil { searchingSince = Date() }
            message = Date().timeIntervalSince(searchingSince ?? Date()) > 1.5 ? "Looking for lyrics…" : ""
        }
        else if engine.lines.isEmpty { message = "No lyrics for this song" }
        else { message = "" }
        if !(engine.lines.isEmpty && engine.searching) { searchingSince = nil }
        if message != shownMessage || resized {
            if !resized {
                let fade = CATransition()
                fade.type = .fade
                fade.duration = 0.3
                messageLabel.layer.add(fade, forKey: "message")
                linesHost.layer.add(fade, forKey: "message")
            }
            shownMessage = message
            messageLabel.font = .systemFont(ofSize: m.big * 0.7, weight: .semibold)
            messageLabel.text = message
            messageLabel.frame = hostFrame
            messageLabel.isHidden = message.isEmpty
            column.isHidden = !message.isEmpty
            if !message.isEmpty {
                column.clear()
                shownIndex = Int.min
                shownLinesKey = ""
            }
        }
        guard message.isEmpty else { return }

        // A jump shows as the position moving by more than the clock did.
        let position = engine.songPosition
        let jumped = abs(position - lastPosition) > 1.5
        lastPosition = position
        let lines = engine.lines
        let linesKey = "\(engine.title)\u{1}\(lines.count)\u{1}\(engine.synced)"
        if linesKey != shownLinesKey {
            items = makeItems()
            #if DEBUG
            let breaks = items.filter(\.isBreak).map { String(format: "%.0f", $0.time) }
            if !lines.isEmpty { appLog("car view: \(lines.count) lines, \(breaks.count) breaks" + (breaks.isEmpty ? "" : " at " + breaks.joined(separator: ", ") + " s")) }
            #endif
        }
        // With real timing the line is taken a moment early, so it has arrived when its words begin.
        let index = engine.synced ? item(at: position + CarLyricsViewController.arrival) : engine.current
        if linesKey != shownLinesKey || resized {
            // Breaks sit on the side most of the song's lines start on.
            let rightToLeft = lines.filter { TextDirection.isRightToLeft($0.text) }.count
            let lettered = lines.filter { LyricLineView.hasLetters($0.text) }.count
            column.load(items: items, frame: linesHost.bounds, big: m.big, palette: palette, rightToLeftSong: rightToLeft * 2 > lettered)
            column.show(active: index, timing: timing(for: index), animated: false)
        } else if index != shownIndex {
            column.show(active: index, timing: timing(for: index), animated: true)
        } else if engine.playing != shownPlaying || engine.offset != shownOffset || jumped {
            column.setFill(timing(for: index))
        }
        shownLinesKey = linesKey
        shownIndex = index
        shownPlaying = engine.playing
        shownOffset = engine.offset
        // While paused the lines step back a little, so a glance tells that the song is standing still.
        let dimmed = !engine.playing
        if dimmed != shownDimmed {
            shownDimmed = dimmed
            UIView.animate(withDuration: 0.3, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction]) { self.linesHost.alpha = dimmed ? 0.6 : 1 }
        }
    }

    private static func clock(_ seconds: Int) -> String { String(format: "%d:%02d", max(seconds, 0) / 60, max(seconds, 0) % 60) }

    /// The song's lines as the column shows them. Where the singing stops for a while (before the first
    /// line, where the lyrics mark it with "♪" or an empty line, or in a long silence after a line) there
    /// is a break: three dots that fill up until the next line starts.
    private func makeItems() -> [CarItem] {
        let lines = engine.lines
        guard engine.synced else { return lines.map { CarItem(text: $0.text, time: $0.time, end: $0.time, isBreak: false) } }
        func wordless(_ text: String) -> Bool { !text.unicodeScalars.contains { $0.properties.isAlphabetic || $0.properties.numericType != nil } }
        var result: [CarItem] = []
        if let first = lines.first, first.time >= 5, !wordless(first.text) {
            result.append(CarItem(text: "", time: 0, end: first.time, isBreak: true))
        }
        for (i, line) in lines.enumerated() {
            let next = i + 1 < lines.count ? lines[i + 1].time : nil
            if wordless(line.text) {
                result.append(CarItem(text: "", time: line.time, end: next ?? line.time + 8, isBreak: true))
                continue
            }
            // The words fill at a singing pace, not stretched over a long pause that follows the line.
            let gap = (next ?? line.time + 5) - line.time
            let length = max(min(gap, max(1.5, Double(line.text.count) * 0.11 + 0.8)), 0.3)
            result.append(CarItem(text: line.text, time: line.time, end: line.time + length, isBreak: false))
            if let next, next - (line.time + length) >= 7 {
                result.append(CarItem(text: "", time: line.time + length + 1.2, end: next, isBreak: true))
            }
        }
        return result
    }

    private func item(at position: Double) -> Int {
        var found = -1
        for (i, item) in items.enumerated() where item.time <= position { found = i }
        return found
    }

    /// When the sung item started and how long it takes to fill, on the clock. Nothing without real timing.
    private func timing(for index: Int) -> LyricsColumnView.Timing? {
        guard engine.synced, items.indices.contains(index) else { return nil }
        let item = items[index]
        return LyricsColumnView.Timing(elapsed: engine.songPosition - item.time, length: max(item.end - item.time, 0.3), running: engine.playing)
    }

    /// Places the title, artist and progress bar; returns the height they take from the bottom.
    private func layoutFooter(_ m: Metrics, songChanged: Bool) -> CGFloat {
        let visible = engine.hasSong
        titleLabel.isHidden = !visible
        artistLabel.isHidden = !visible
        progressTrack.isHidden = !visible
        progressFill.isHidden = !visible
        timeLabel.isHidden = !visible || engine.duration <= 0
        guard visible else { return m.size.height * 0.05 }
        if songChanged {
            timeLabel.font = .monospacedDigitSystemFont(ofSize: m.big * 0.34, weight: .regular)
            shownSecond = -1
            titleLabel.font = .systemFont(ofSize: m.big * 0.44, weight: .semibold)
            artistLabel.font = .systemFont(ofSize: m.big * 0.36, weight: .regular)
            titleLabel.text = engine.title
        }
        var artist = engine.synced || engine.lines.isEmpty ? engine.artist : "Not synced · " + engine.artist
        if let until = noteUntil {
            if Date() < until { artist = note } else { noteUntil = nil }
        }
        if artistLabel.text != artist { artistLabel.text = artist }
        let titleHeight = ceil(titleLabel.font.lineHeight), artistHeight = ceil(artistLabel.font.lineHeight)
        let bottom = m.size.height * 0.05
        let barY = m.size.height - bottom - 3
        progressTrack.frame = CGRect(x: m.textX, y: barY, width: m.textWidth, height: 3)
        progressTrack.layer.cornerRadius = 1.5
        progressFill.layer.cornerRadius = 1.5
        // How far the song is, at the end of the artist's row.
        let second = Int(max(engine.songPosition, 0))
        if second != shownSecond {
            shownSecond = second
            timeLabel.text = CarLyricsViewController.clock(second) + " / " + CarLyricsViewController.clock(Int(engine.duration))
            timeWidth = ceil(timeLabel.sizeThatFits(CGSize(width: 1000, height: 100)).width)
        }
        let time = timeLabel.isHidden ? 0 : timeWidth + 8
        artistLabel.frame = CGRect(x: m.textX, y: barY - 6 - artistHeight, width: max(m.textWidth - time, 0), height: artistHeight)
        timeLabel.frame = CGRect(x: m.textX + m.textWidth - timeWidth, y: artistLabel.frame.minY, width: timeWidth, height: artistHeight)
        titleLabel.frame = CGRect(x: m.textX, y: artistLabel.frame.minY - 2 - titleHeight, width: m.textWidth, height: titleHeight)
        return m.size.height - titleLabel.frame.minY + m.size.height * 0.03
    }
}

/// One thing the column shows: a line of the song, or a break in the singing.
private struct CarItem {
    let text: String
    /// When it starts in the song, and when its fill is complete (a line: its words sung; a break: the next line starting).
    let time: Double
    let end: Double
    let isBreak: Bool
}

/// Where one line rests for a given sung line.
private struct LinePlace {
    let top: CGFloat
    let scale: CGFloat
    /// How strong the line's plain words are, and its lit (sung) copy on top of them.
    let words: CGFloat
    let lit: CGFloat
}

/// The lines as one column that scrolls. Every line stays one object for as long as it is near the
/// sung one. When the song moves on, each line travels to its new place: the sung line shrinks and
/// dims as the next one rises and grows into the middle, and the lines below follow a moment later.
/// Nothing is swapped or cross-faded, so the eye can follow each line the whole way.
private final class LyricsColumnView: UIView {
    struct Timing {
        /// Seconds since the sung line started (negative if it has not started yet).
        let elapsed: Double
        /// Seconds the words take to fill.
        let length: Double
        /// False while paused: the fill stands still.
        let running: Bool
    }

    /// How large the other lines are beside the sung one.
    private static let small: CGFloat = 0.56

    private var items: [CarItem] = []
    private var lineViews: [Int: LyricLineView] = [:]
    private var big: CGFloat = 20
    private var palette = Palette.dark(Brand.inkUI)
    private var rightToLeftSong = false
    private var active = Int.min
    private let edges = CAGradientLayer()

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        // Lines soften as they near the top and the bottom, instead of being cut off.
        edges.colors = [UIColor.clear.cgColor, UIColor.black.cgColor, UIColor.black.cgColor, UIColor.clear.cgColor]
        edges.locations = [0, 0.1, 0.86, 1]
        layer.mask = edges
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    func clear() {
        lineViews.values.forEach { $0.removeFromSuperview() }
        lineViews = [:]
        items = []
        active = Int.min
    }

    /// Takes a song's lines; nothing shows until `show` says which one is sung.
    func load(items: [CarItem], frame: CGRect, big: CGFloat, palette: Palette, rightToLeftSong: Bool) {
        clear()
        self.frame = frame
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        edges.frame = bounds
        CATransaction.commit()
        self.items = items
        self.big = big
        self.palette = palette
        self.rightToLeftSong = rightToLeftSong
    }

    /// Restarts the sung line's fill, after a pause, a jump within the line or a timing correction.
    func setFill(_ timing: Timing?) {
        lineViews[active]?.setFill(timing)
        lineViews[active]?.setBreathing(timing?.running ?? true)
    }

    /// Makes line `a` the sung one (-1: the song has not reached its first line). A step of a line or two
    /// scrolls; a longer jump dissolves.
    func show(active a: Int, timing: Timing?, animated: Bool) {
        let was = active
        active = a
        let slow: Double = CarLyricsViewController.slowMotion ? 8 : 1
        let known = Set(lineViews.keys)
        let places = self.places(for: a)
        // A line that only now comes into range starts where it will rest, unseen.
        for (i, place) in places where !known.contains(i) { lineViews[i]?.apply(place, hidden: true, columnWidth: bounds.width) }
        let step = was == Int.min ? Int.max : a - was
        let scrolls = animated && abs(step) <= 2
        if animated && !scrolls {
            let dissolve = CATransition()
            dissolve.type = .fade
            dissolve.duration = 0.3 * slow
            layer.add(dissolve, forKey: "jump")
        }
        for (i, line) in Array(lineViews) {
            guard let place = places[i] else {
                // Out of range now.
                lineViews[i] = nil
                if scrolls {
                    UIView.animate(withDuration: 0.2 * slow, delay: 0, options: [.beginFromCurrentState], animations: { line.alpha = 0 },
                                   completion: { _ in line.removeFromSuperview() })
                } else {
                    line.removeFromSuperview()
                }
                continue
            }
            let move = { line.apply(place, hidden: false, columnWidth: self.bounds.width) }
            guard scrolls else {
                line.settle()
                UIView.performWithoutAnimation(move)
                continue
            }
            // The lines ahead in the direction of travel follow a moment later, one after the other.
            let behind = max(step >= 0 ? i - a + 1 : a - i + 1, 0)
            let delay = min(Double(behind) * 0.03, 0.12)
            UIView.animate(withDuration: 0.65 * slow, delay: delay * slow, usingSpringWithDamping: 0.9, initialSpringVelocity: 0,
                           options: [.allowUserInteraction, .beginFromCurrentState], animations: move)
        }
        lineViews[a]?.setFill(timing)
        for (i, line) in lineViews { line.setBreathing(i == a && (timing?.running ?? true)) }
    }

    private func lineView(_ i: Int) -> LyricLineView? {
        guard i >= -1, i < items.count else { return nil }
        if let line = lineViews[i] { return line }
        // Before the first item there is a break too: the song has not reached its lyrics yet.
        let text = i >= 0 ? items[i].text : ""
        let isBreak = i < 0 || items[i].isBreak || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let onRight = !isBreak && LyricLineView.hasLetters(text) ? TextDirection.isRightToLeft(text) : rightToLeftSong
        let line = LyricLineView(text: text, isBreak: isBreak, width: bounds.width, big: big, startsOnRight: onRight, ink: palette.ink)
        addSubview(line)
        lineViews[i] = line
        return line
    }

    /// Where every line near the sung one rests. The sung line keeps its middle at the same height
    /// whatever its length, so the eye has one place to look; the others stack above and below it.
    private func places(for a: Int) -> [Int: LinePlace] {
        guard let sung = lineView(a) else { return [:] }
        var result: [Int: LinePlace] = [:]
        let small = LyricsColumnView.small
        let gap = big * 0.34
        var top = bounds.height * 0.46 - sung.naturalHeight / 2
        top = max(min(top, bounds.height * 0.88 - sung.naturalHeight), bounds.height * 0.08)
        result[a] = LinePlace(top: top, scale: 1, words: palette.unsung, lit: 1)

        // Above: the line just sung, and one more that is on its way out.
        var y = top
        for (n, i) in [a - 1, a - 2].enumerated() {
            guard let line = lineView(i) else { break }
            y -= gap * (n == 0 ? 1 : 0.8) + line.naturalHeight * small
            result[i] = LinePlace(top: y, scale: small, words: n == 0 && i >= 0 ? palette.previous : 0, lit: 0)
        }
        // Below: the lines to come, fainter the further off, and one more that is on its way in.
        y = top + sung.naturalHeight
        let strengths = [palette.next, palette.after, palette.after * 0.5, 0]
        for n in 0..<strengths.count {
            guard let line = lineView(a + 1 + n) else { break }
            y += gap * (n == 0 ? 1 : 0.8)
            result[a + 1 + n] = LinePlace(top: y, scale: small, words: strengths[n], lit: 0)
            y += line.naturalHeight * small
        }
        return result
    }
}

/// One line of the song: its words, and a lit copy on top that is uncovered as the line is sung.
/// It is laid out once at the sung size; as another line it is the same picture made smaller, so
/// growing and shrinking never re-wraps it.
private final class LyricLineView: UIView {
    /// The line's height at the sung size.
    let naturalHeight: CGFloat
    private let startsOnRight: Bool
    private let wordsBox = UIView()
    private let litBox = UIView()

    private struct Row {
        /// What uncovers the lit copy: solid over the row's width, with a soft edge leading it.
        let cover: CAGradientLayer
        /// Where the cover sits when nothing is lit yet, and when the whole row is.
        let hidden: CGFloat
        let shown: CGFloat
        /// Where in the line's fill this row starts, and how much of it the row takes (0 to 1).
        let from: Double
        let share: Double
    }
    private var rows: [Row] = []

    /// The dots of a break (dim and lit copies), for their slow pulse.
    private var dotViews: [UIView] = []

    init(text: String, isBreak: Bool, width: CGFloat, big: CGFloat, startsOnRight: Bool, ink: UIColor) {
        // Wrapped to at most three rows; a smaller size is tried before cutting the line off.
        var font = UIFont.systemFont(ofSize: big, weight: .bold)
        var pieces: [String] = []
        if !isBreak {
            pieces = LyricLineView.wrap(text, font: font, width: width)
            for scale in [0.86, 0.74, 0.64] where pieces.count > 3 {
                font = .systemFont(ofSize: big * scale, weight: .bold)
                pieces = LyricLineView.wrap(text, font: font, width: width)
            }
            if pieces.count > 3 { pieces = Array(pieces.prefix(2)) + [pieces[2] + "…"] }
        }
        let rowHeight = ceil(font.lineHeight)
        naturalHeight = rowHeight * CGFloat(max(pieces.count, 1))
        self.startsOnRight = startsOnRight
        super.init(frame: CGRect(x: 0, y: 0, width: width, height: naturalHeight))
        isUserInteractionEnabled = false
        // It grows and shrinks from its top corner on the side its text starts.
        layer.anchorPoint = CGPoint(x: startsOnRight ? 1 : 0, y: 0)
        wordsBox.frame = bounds
        litBox.frame = bounds
        wordsBox.alpha = 0
        litBox.alpha = 0
        addSubview(wordsBox)
        addSubview(litBox)

        if isBreak {
            // Three dots that light up one after the other until the next line starts.
            let size = big * 0.34, space = big * 0.3
            let rowWidth = size * 3 + space * 2
            let frame = CGRect(x: startsOnRight ? width - rowWidth : 0, y: 0, width: rowWidth, height: rowHeight)
            func dots() -> UIView {
                let holder = UIView(frame: frame)
                for n in 0..<3 {
                    let dot = UIView(frame: CGRect(x: CGFloat(n) * (size + space), y: (rowHeight - size) / 2, width: size, height: size))
                    dot.backgroundColor = ink
                    dot.layer.cornerRadius = size / 2
                    holder.addSubview(dot)
                    dotViews.append(dot)
                }
                return holder
            }
            wordsBox.addSubview(dots())
            let lit = dots()
            litBox.addSubview(lit)
            rows.append(cover(lit, width: rowWidth, rowHeight: rowHeight, from: 0, share: 1))
            return
        }

        let characters = max(pieces.reduce(0) { $0 + $1.count }, 1)
        var before = 0
        for (n, piece) in pieces.enumerated() {
            let pieceWidth = min(ceil((piece as NSString).size(withAttributes: [.font: font]).width) + 2, width)
            let frame = CGRect(x: startsOnRight ? width - pieceWidth : 0, y: CGFloat(n) * rowHeight, width: pieceWidth, height: rowHeight)
            func label() -> UILabel {
                let l = UILabel(frame: frame)
                l.text = piece
                l.font = font
                l.textColor = ink
                l.lineBreakMode = .byTruncatingTail
                l.textAlignment = startsOnRight ? .right : .left
                return l
            }
            wordsBox.addSubview(label())
            let lit = label()
            litBox.addSubview(lit)
            rows.append(cover(lit, width: pieceWidth, rowHeight: rowHeight, from: Double(before) / Double(characters), share: Double(piece.count) / Double(characters)))
            before += piece.count
        }
    }

    /// Gives a lit row the cover that uncovers it from the side the script starts on. The cover slides
    /// over the row, and its leading edge is soft, so the light spreads along the words, not as a hard line.
    private func cover(_ lit: UIView, width: CGFloat, rowHeight: CGFloat, from: Double, share: Double) -> Row {
        let soft = rowHeight * 0.6
        let solid = Double(width / (width + soft))
        let cover = CAGradientLayer()
        cover.anchorPoint = CGPoint(x: 0, y: 0.5)
        cover.bounds = CGRect(x: 0, y: 0, width: width + soft, height: rowHeight)
        cover.startPoint = CGPoint(x: 0, y: 0.5)
        cover.endPoint = CGPoint(x: 1, y: 0.5)
        let hidden: CGFloat, shown: CGFloat
        if startsOnRight {
            cover.colors = [UIColor.clear.cgColor, UIColor.black.cgColor, UIColor.black.cgColor]
            cover.locations = [0, NSNumber(value: 1 - solid), 1]
            hidden = width
            shown = -soft
        } else {
            cover.colors = [UIColor.black.cgColor, UIColor.black.cgColor, UIColor.clear.cgColor]
            cover.locations = [0, NSNumber(value: solid), 1]
            hidden = -(width + soft)
            shown = 0
        }
        cover.position = CGPoint(x: shown, y: rowHeight / 2)
        lit.layer.mask = cover
        return Row(cover: cover, hidden: hidden, shown: shown, from: from, share: share)
    }

    /// A break's dots swell and shrink slowly, one after the other, while it is the sung item and the song plays.
    func setBreathing(_ on: Bool) {
        for (n, dot) in dotViews.enumerated() {
            dot.layer.removeAnimation(forKey: "breathe")
            guard on else { continue }
            let place = n % 3
            let pulse = CABasicAnimation(keyPath: "transform.scale")
            pulse.fromValue = 0.8
            pulse.toValue = 1.15
            pulse.duration = 0.8
            pulse.autoreverses = true
            pulse.repeatCount = .infinity
            pulse.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            pulse.beginTime = dot.layer.convertTime(CACurrentMediaTime(), from: nil) + Double(startsOnRight ? 2 - place : place) * 0.22
            pulse.fillMode = .backwards
            dot.layer.add(pulse, forKey: "breathe")
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    static func hasLetters(_ text: String) -> Bool { text.unicodeScalars.contains { $0.properties.isAlphabetic } }

    /// Splits text into the rows it takes at this font and width.
    static func wrap(_ text: String, font: UIFont, width: CGFloat) -> [String] {
        guard !text.isEmpty, width > 10 else { return [text] }
        let storage = NSTextStorage(string: text, attributes: [.font: font])
        let manager = NSLayoutManager()
        let container = NSTextContainer(size: CGSize(width: width, height: .greatestFiniteMagnitude))
        container.lineFragmentPadding = 0
        manager.addTextContainer(container)
        storage.addLayoutManager(manager)
        var rows: [String] = []
        let whole = text as NSString
        manager.enumerateLineFragments(forGlyphRange: NSRange(location: 0, length: manager.numberOfGlyphs)) { _, _, _, glyphs, _ in
            let range = manager.characterRange(forGlyphRange: glyphs, actualGlyphRange: nil)
            let row = whole.substring(with: range).trimmingCharacters(in: .whitespacesAndNewlines)
            if !row.isEmpty { rows.append(row) }
        }
        return rows.isEmpty ? [text] : rows
    }

    /// Puts the line in a place: where its top is, how large it is, and how strong its two copies are.
    func apply(_ place: LinePlace, hidden: Bool, columnWidth: CGFloat) {
        center = CGPoint(x: startsOnRight ? columnWidth : 0, y: place.top)
        transform = CGAffineTransform(scaleX: place.scale, y: place.scale)
        wordsBox.alpha = hidden ? 0 : place.words
        litBox.alpha = hidden ? 0 : place.lit
    }

    /// Stops any move under way, so the line can be placed at once.
    func settle() {
        layer.removeAllAnimations()
        wordsBox.layer.removeAllAnimations()
        litBox.layer.removeAllAnimations()
        alpha = 1
    }

    /// Starts, or freezes, the uncovering of the lit copy. Without timing the whole line is lit.
    func setFill(_ timing: LyricsColumnView.Timing?) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        for row in rows {
            row.cover.removeAnimation(forKey: "fill")
            guard let timing else {
                row.cover.position.x = row.shown
                continue
            }
            let elapsed = timing.elapsed - row.from * timing.length
            let length = max(row.share * timing.length, 0.05)
            let done = min(max(elapsed / length, 0), 1)
            row.cover.position.x = timing.running ? row.shown : row.hidden + (row.shown - row.hidden) * CGFloat(done)
            guard timing.running, done < 1 else { continue }
            // Core Animation runs the fill; a start in the past simply means it is already under way.
            let fill = CABasicAnimation(keyPath: "position.x")
            fill.fromValue = row.hidden
            fill.toValue = row.shown
            fill.duration = length
            fill.beginTime = row.cover.convertTime(CACurrentMediaTime(), from: nil) - elapsed
            fill.fillMode = .both
            fill.timingFunction = CAMediaTimingFunction(name: .linear)
            fill.isRemovedOnCompletion = false
            row.cover.add(fill, forKey: "fill")
        }
        CATransaction.commit()
    }
}

/// The colours of one look, taken from the cover's colour.
private struct Palette {
    let light: Bool
    /// The background, from the top left corner to the bottom right.
    let backdrop: [CGColor]
    /// The colour of the words; the sung ones at full strength.
    let ink: UIColor
    /// How strong the not yet sung part of the sung line is, and each of its neighbours. The sung line's
    /// own words are never fainter than the next line's, or the next line would look like the one to read.
    let unsung: CGFloat
    let previous: CGFloat
    let next: CGFloat
    let after: CGFloat
    /// Laid behind the car's own buttons on the right, so they stay readable over a cover.
    let shade: UIColor

    static func dark(_ tint: UIColor) -> Palette {
        Palette(light: false, backdrop: [tint.cgColor, tint.withAlphaComponent(0.55).cgColor, UIColor.black.cgColor],
                ink: .white, unsung: 0.5, previous: 0.36, next: 0.48, after: 0.24, shade: UIColor.black.withAlphaComponent(0.7))
    }

    /// By day: a bright wash of the cover's colour, and words in a deep shade of it. The other lines are
    /// darker and less faded than at night, because a bright screen in sunlight needs more contrast.
    static func light(_ tint: UIColor) -> Palette {
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        tint.getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        func wash(_ saturation: CGFloat, _ brightness: CGFloat) -> CGColor {
            UIColor(hue: h, saturation: s * saturation, brightness: brightness, alpha: 1).cgColor
        }
        return Palette(light: true, backdrop: [wash(0.2, 0.97), wash(0.3, 0.93), wash(0.42, 0.87)],
                       ink: UIColor(hue: h, saturation: min(s, 0.65), brightness: 0.17, alpha: 1),
                       unsung: 0.55, previous: 0.45, next: 0.55, after: 0.36, shade: UIColor.black.withAlphaComponent(0.4))
    }
}
