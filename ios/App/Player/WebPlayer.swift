import AVFAudio
import SwiftUI
import WebKit

/// What the player is doing, as last reported by the page.
struct PlayerSnapshot: Equatable {
    var videoId: String?
    var title = ""
    var artist = ""
    var artworkURL: String?
    var position = 0.0
    var duration = 0.0
    var isPlaying = false
    var isAdvert = false
    /// False until the page has a player element (nothing has been played yet).
    var hasPlayer = false
    /// When this was reported.
    var at = Date()
}

/// YouTube Music's own web player, running inside the app. Because the music plays here, the app
/// knows the exact recording and position, and is the one the system treats as "now playing".
@MainActor
final class WebPlayer: NSObject, ObservableObject, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate {
    static let shared = WebPlayer()
    static let home = URL(string: "https://music.youtube.com")!

    let webView: WKWebView
    @Published private(set) var snapshot = PlayerSnapshot()
    @Published private(set) var isLoading = false
    @Published private(set) var failure: String?
    /// Called for every report from the page, about once a second.
    var onSnapshot: ((PlayerSnapshot) -> Void)?
    private var started = false

    private override init() {
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.allowsAirPlayForMediaPlayback = true
        config.websiteDataStore = .default()
        let controller = WKUserContentController()
        config.userContentController = controller
        webView = WKWebView(frame: .zero, configuration: config)
        super.init()
        controller.add(self, name: "sevenx")
        controller.addUserScript(WKUserScript(source: PlayerScripts.reporter, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        controller.addUserScript(WKUserScript(source: PlayerScripts.keeper, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        // Present as Safari on an iPad, so the site serves its full web player and not an "open the app" page.
        webView.customUserAgent = "Mozilla/5.0 (iPad; CPU OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsBackForwardNavigationGestures = true
        webView.isOpaque = false
        webView.backgroundColor = .black
        webView.scrollView.backgroundColor = .black
        #if DEBUG
        if #available(iOS 16.4, *) { webView.isInspectable = true }
        #endif
    }

    /// Gets the sound system ready and opens the player's start page. Safe to call more than once.
    func start() {
        guard !started else { return }
        started = true
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback)
            try session.setActive(true)
        } catch {
            appLog("player: sound system said: \(error.localizedDescription)")
        }
        load(Self.home)
    }

    func load(_ url: URL) {
        failure = nil
        webView.load(URLRequest(url: url))
    }

    func reload() {
        failure = nil
        if webView.url == nil { load(Self.home) } else { webView.reload() }
    }

    func goHome() { load(Self.home) }

    // MARK: Controls

    /// Where the song is right now: the last reported position, moved on by the clock while playing.
    var positionNow: Double {
        snapshot.position + (snapshot.isPlaying ? Date().timeIntervalSince(snapshot.at) : 0)
    }

    private func run(_ script: String) { webView.evaluateJavaScript(script, completionHandler: nil) }

    func togglePlay() { run("(function(){var v=document.querySelector('video'); if(!v){return;} if(v.paused){v.play();}else{v.pause();}})();") }
    func next() { run("(function(){var b=document.querySelector('.next-button')||document.querySelector('[aria-label=\"Next\"]'); if(b){b.click();}})();") }
    func previous() { run("(function(){var b=document.querySelector('.previous-button')||document.querySelector('[aria-label=\"Previous\"]'); if(b){b.click();}})();") }

    func seek(to seconds: Double) {
        guard seconds.isFinite, seconds >= 0 else { return }
        run("(function(){var v=document.querySelector('video'); if(v){v.currentTime=\(seconds);}})();")
        // Reflect the jump at once; the page's next report confirms it.
        snapshot.position = seconds
        snapshot.at = Date()
    }

    // MARK: What the system shows as "now playing"

    private func quoted(_ text: String) -> String {
        let data = try? JSONSerialization.data(withJSONObject: [text])
        let encoded = data.flatMap { String(data: $0, encoding: .utf8) } ?? "[\"\"]"
        return String(encoded.dropFirst().dropLast())
    }

    /// Shows a lyric line where the system shows the song's title: on the Lock Screen and on CarPlay's Now Playing screen.
    func showLine(_ line: String, next: String, song: String, picture: UIImage?) {
        let data = picture?.pngData()?.base64EncodedString()
        let image = data.map { "'data:image/png;base64,\($0)'" } ?? "null"
        run("window.__setLine && window.__setLine(\(quoted(line)), \(quoted(next)), \(quoted(song)), \(image));")
    }

    /// Hands the system display back to the song's own title and cover.
    func clearLine() { run("window.__clearLine && window.__clearLine();") }

    #if DEBUG
    /// Runs a script in the page and logs what it returns. For tests driven from the Mac.
    func debugRun(_ script: String, label: String) {
        webView.evaluateJavaScript(script) { result, error in
            appLog("page script [\(label)]: \(error.map { "error: " + $0.localizedDescription } ?? "\(result ?? "nothing")")")
        }
    }
    #endif

    // MARK: Page loading

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) { isLoading = true }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        isLoading = false
        appLog("player: page loaded")
        Diagnostics.playerLoaded = true
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { failed(error) }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { failed(error) }

    private func failed(_ error: Error) {
        isLoading = false
        // A navigation replaced by another one is not a failure.
        guard (error as NSError).code != NSURLErrorCancelled else { return }
        if webView.url == nil || snapshot.hasPlayer == false { failure = error.localizedDescription }
        appLog("player: page failed to load (code \((error as NSError).code))")
    }

    /// Links that ask for a new window (sign-in, for one) open in the same view.
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for navigationAction: WKNavigationAction,
                 windowFeatures: WKWindowFeatures) -> WKWebView? {
        if navigationAction.targetFrame == nil { webView.load(navigationAction.request) }
        return nil
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        appLog("player: the page's process ended; reloading")
        webView.reload()
    }

    // MARK: Reports from the page

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let d = message.body as? [String: Any] else { return }
        if let event = d["event"] as? String {
            // The frequent ones (a stall, a wait for data) would crowd out everything else in a tester's log.
            var worthKeeping = !(event.contains("stalled") || event.contains("waiting"))
            #if DEBUG
            worthKeeping = true
            #endif
            if worthKeeping { appLog(String(format: "page: %@ at %.1f s", event, d["at"] as? Double ?? -1)) }
            return
        }
        var s = PlayerSnapshot()
        s.videoId = (d["vid"] as? String).flatMap { $0.isEmpty ? nil : $0 }
        s.title = d["title"] as? String ?? ""
        s.artist = d["artist"] as? String ?? ""
        s.artworkURL = d["art"] as? String
        s.isAdvert = d["ad"] as? Bool ?? false
        let duration = d["duration"] as? Double ?? 0
        s.duration = duration.isFinite ? duration : 0
        s.position = d["time"] as? Double ?? 0
        if let paused = d["paused"] as? Bool {
            s.hasPlayer = true
            s.isPlaying = !paused
        }
        s.at = Date()
        snapshot = s
        onSnapshot?(s)
    }
}

/// Puts the player's page on screen.
struct WebPlayerView: UIViewRepresentable {
    func makeUIView(context: Context) -> WKWebView { WebPlayer.shared.webView }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}
