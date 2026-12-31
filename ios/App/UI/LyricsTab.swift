import SwiftUI

/// The playing song's lyrics on the phone, in the Android app's design: the sung line large and
/// bright, the lines around it fading, the cover's colour behind them. Touch a line to jump to it.
struct LyricsTab: View {
    @EnvironmentObject private var engine: LyricsEngine
    @Binding var tab: AppTab
    @AppStorage(Prefs.keepScreenOn) private var keepScreenOn = true
    @State private var showTiming = false
    @State private var visible = false

    var body: some View {
        ZStack {
            background
            if !engine.hasSong {
                message(symbol: "music.note", title: "Nothing is playing",
                        detail: "Start a song in Listen and its lyrics appear here.", action: ("Open Listen", { tab = .listen }))
            } else {
                VStack(spacing: 0) {
                    header
                    if showTiming { timing }
                    if engine.advert {
                        message(symbol: "speaker.slash", title: "An advert is playing", detail: "It is muted. The lyrics continue after it.", action: nil)
                    } else if engine.lines.isEmpty {
                        if engine.searching {
                            VStack(spacing: 12) {
                                ProgressView().tint(.white)
                                Text("Looking for lyrics…").font(.subheadline).foregroundStyle(.white.opacity(0.7))
                            }
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        } else {
                            message(symbol: "text.badge.xmark", title: "No lyrics found", detail: "Neither YouTube Music nor LRCLIB has lyrics for this song.", action: nil)
                        }
                    } else {
                        lyrics
                    }
                    controls
                }
            }
        }
        .onAppear { visible = true; updateScreenLock() }
        .onDisappear { visible = false; updateScreenLock() }
        .onChangeCompat(of: engine.playing) { _ in updateScreenLock() }
        .onChangeCompat(of: keepScreenOn) { _ in updateScreenLock() }
    }

    /// Keeps the screen awake while lyrics are being followed here (handy on a phone mount).
    private func updateScreenLock() {
        UIApplication.shared.isIdleTimerDisabled = visible && keepScreenOn && engine.playing
    }

    private var background: some View {
        // The cover sits in an overlay, so however large it is drawn it cannot widen the screen's layout.
        LinearGradient(colors: [Color(engine.tint), Color(engine.tint).opacity(0.45), .black], startPoint: .top, endPoint: .bottom)
            .background(Color.black)
            .overlay {
                if let cover = engine.cover {
                    Image(uiImage: cover).resizable().scaledToFill().blur(radius: 50).opacity(0.28)
                }
            }
            .clipped()
            .ignoresSafeArea()
        .animation(.easeInOut(duration: 0.6), value: engine.title)
    }

    private func message(symbol: String, title: String, detail: String, action: (String, () -> Void)?) -> some View {
        VStack(spacing: 12) {
            Image(systemName: symbol).font(.system(size: 40)).foregroundStyle(.white.opacity(0.6))
            Text(title).font(.title3.bold()).foregroundStyle(.white)
            Text(detail).font(.subheadline).foregroundStyle(.white.opacity(0.7)).multilineTextAlignment(.center)
            if let action {
                Button(action.0, action: action.1).buttonStyle(.borderedProminent).foregroundStyle(Brand.ink).padding(.top, 6)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var header: some View {
        HStack(spacing: 12) {
            Group {
                if let cover = engine.cover {
                    Image(uiImage: cover).resizable().scaledToFill()
                } else {
                    ZStack { Brand.inkSoft; Image(systemName: "music.note").foregroundStyle(.white.opacity(0.6)) }
                }
            }
            .frame(width: 48, height: 48).clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(engine.title).font(.headline).foregroundStyle(.white).lineLimit(1)
                Text(engine.artist).font(.subheadline).foregroundStyle(.white.opacity(0.7)).lineLimit(1)
            }
            Spacer(minLength: 8)
            if !engine.lines.isEmpty && engine.synced {
                Button { withAnimation(.easeInOut(duration: 0.2)) { showTiming.toggle() } } label: {
                    Image(systemName: "timer").font(.title3)
                        .foregroundStyle(showTiming || engine.offset != 0 ? Brand.amber : .white.opacity(0.85))
                        .frame(width: 44, height: 44)
                }
                .accessibilityLabel("Timing")
                .accessibilityValue(offsetText)
            }
        }
        .padding(.horizontal, 20).padding(.top, 10).padding(.bottom, 6)
    }

    private var offsetText: String {
        engine.offset == 0 ? "On time" : String(format: "%+.1f s", engine.offset)
    }

    private var timing: some View {
        VStack(spacing: 8) {
            HStack(spacing: 12) {
                Button { engine.adjustOffset(by: -0.5) } label: { Text("Later").frame(maxWidth: .infinity, minHeight: 36) }
                    .buttonStyle(.bordered).tint(.white)
                Text(offsetText).font(.callout.monospacedDigit().weight(.semibold)).foregroundStyle(.white).frame(minWidth: 76)
                Button { engine.adjustOffset(by: 0.5) } label: { Text("Earlier").frame(maxWidth: .infinity, minHeight: 36) }
                    .buttonStyle(.bordered).tint(.white)
            }
            HStack {
                Text("Lines arriving late? Tap Earlier. This is remembered for this song.")
                    .font(.footnote).foregroundStyle(.white.opacity(0.65))
                Spacer(minLength: 8)
                if engine.offset != 0 { Button("Reset") { engine.resetOffset() }.font(.footnote.weight(.semibold)) }
            }
        }
        .padding(14)
        .background(.white.opacity(0.1), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .padding(.horizontal, 16).padding(.bottom, 4)
        .transition(.opacity.combined(with: .move(edge: .top)))
    }

    private var lyrics: some View {
        ScrollViewReader { proxy in
            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 16) {
                    if !engine.synced {
                        Label("These lyrics have no timing, so the highlighted line is an estimate.", systemImage: "exclamationmark.circle")
                            .font(.footnote).foregroundStyle(.white.opacity(0.7))
                    }
                    ForEach(Array(engine.lines.enumerated()), id: \.offset) { index, line in
                        let isCurrent = index == engine.current
                        let rtl = TextDirection.isRightToLeft(line.text)
                        Button { engine.seek(toLine: index) } label: {
                            Text(line.text)
                                .font(isCurrent ? Font.system(.title).weight(.bold) : Font.system(.title3).weight(.semibold))
                                .foregroundStyle(.white.opacity(isCurrent ? 1 : max(0.22, 0.6 - Double(abs(index - engine.current)) * 0.09)))
                                .multilineTextAlignment(rtl ? .trailing : .leading)
                                .frame(maxWidth: .infinity, alignment: rtl ? .trailing : .leading)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(!engine.synced)
                        .id(index)
                        .accessibilityAddTraits(isCurrent ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 24).padding(.vertical, 110)
                .animation(.easeInOut(duration: 0.3), value: engine.current)
            }
            .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.12),
                                         .init(color: .black, location: 0.86), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
            .onChangeCompat(of: engine.current) { line in
                withAnimation(.easeInOut(duration: 0.4)) { proxy.scrollTo(max(line, 0), anchor: .center) }
            }
            .onAppear { proxy.scrollTo(max(engine.current, 0), anchor: .center) }
        }
    }

    private func clock(_ seconds: Double) -> String {
        let s = max(Int(seconds.rounded(.down)), 0)
        return String(format: "%d:%02d", s / 60, s % 60)
    }

    private var controls: some View {
        VStack(spacing: 6) {
            ProgressView(value: engine.duration > 0 ? min(max(engine.position / engine.duration, 0), 1) : 0)
                .tint(.white)
                .animation(.linear(duration: 1), value: engine.position)
                .accessibilityLabel("Position in the song")
            HStack {
                Text(clock(engine.position))
                Spacer()
                Text(clock(engine.duration))
            }
            .font(.caption.monospacedDigit()).foregroundStyle(.white.opacity(0.6))
            HStack(spacing: 36) {
                Button { engine.previous() } label: { Image(systemName: "backward.end.fill").font(.title2).frame(width: 52, height: 52) }
                    .accessibilityLabel("Previous song")
                Button { engine.togglePlay() } label: {
                    Image(systemName: engine.playing ? "pause.fill" : "play.fill").font(.system(size: 30)).frame(width: 64, height: 64)
                        .background(.white.opacity(0.14), in: Circle())
                }
                .accessibilityLabel(engine.playing ? "Pause" : "Play")
                Button { engine.next() } label: { Image(systemName: "forward.end.fill").font(.title2).frame(width: 52, height: 52) }
                    .accessibilityLabel("Next song")
            }
            .foregroundStyle(.white)
        }
        .padding(.horizontal, 24).padding(.top, 4).padding(.bottom, 10)
    }
}
