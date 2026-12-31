import Foundation

struct TimedLine {
    let time: Double
    let text: String
}

/// Where lyrics come from, in the Android app's order: YouTube Music's own synced lyrics for the
/// exact recording, then LRCLIB (the open lyrics database), then text without timing.
enum SongLyrics {
    static func parse(_ lrc: String) -> [TimedLine] {
        guard let stamp = try? NSRegularExpression(pattern: #"\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]"#) else { return [] }
        var out: [TimedLine] = []
        for raw in lrc.split(whereSeparator: \.isNewline) {
            let line = String(raw) as NSString
            let matches = stamp.matches(in: line as String, range: NSRange(location: 0, length: line.length))
            guard let last = matches.last else { continue }
            let words = line.substring(from: last.range.location + last.range.length).trimmingCharacters(in: .whitespaces)
            for m in matches {
                let minutes = Double(line.substring(with: m.range(at: 1))) ?? 0
                let seconds = Double(line.substring(with: m.range(at: 2))) ?? 0
                var fraction = 0.0
                if m.range(at: 3).location != NSNotFound {
                    let digits = line.substring(with: m.range(at: 3))
                    fraction = (Double(digits) ?? 0) / pow(10, Double(digits.count))
                }
                out.append(TimedLine(time: minutes * 60 + seconds + fraction, text: words.isEmpty ? "♪" : words))
            }
        }
        return out.sorted { $0.time < $1.time }
    }

    /// Drops the decorations players add to titles, such as "(Official Video)" or "[Remastered]".
    static func clean(_ title: String) -> String {
        var t = title
        for pattern in [#"\s*[\(\[][^\)\]]*(official|video|audio|lyric|remaster|visuali[sz]er|live|version|feat\.?|ft\.?|prod\.?|HD|4K)[^\)\]]*[\)\]]"#,
                        #"\s+-\s+(official|lyric).*$"#] {
            t = t.replacingOccurrences(of: pattern, with: "", options: [.regularExpression, .caseInsensitive])
        }
        return t.trimmingCharacters(in: .whitespaces)
    }

    static func fetch(title: String, artist: String, duration: Double) async -> (lines: [TimedLine], how: String)? {
        let track = clean(title)
        let singer = artist.replacingOccurrences(of: " - Topic", with: "")
        func request(_ path: String, _ items: [URLQueryItem]) async -> Any? {
            var parts = URLComponents(string: "https://lrclib.net/api/" + path)
            parts?.queryItems = items
            guard let url = parts?.url else { return nil }
            var req = URLRequest(url: url, timeoutInterval: 12)
            req.setValue("7xLyrics-iOS/0.1 (https://github.com/c9hama/7x-Lyrics)", forHTTPHeaderField: "User-Agent")
            guard let (data, response) = try? await URLSession.shared.data(for: req),
                  (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
            return try? JSONSerialization.jsonObject(with: data)
        }
        // Exact match for this recording's length first.
        if duration > 0, let exact = await request("get", [
            URLQueryItem(name: "track_name", value: track), URLQueryItem(name: "artist_name", value: singer),
            URLQueryItem(name: "duration", value: String(Int(duration.rounded())))]) as? [String: Any],
           let synced = exact["syncedLyrics"] as? String, !synced.isEmpty {
            let lines = parse(synced)
            if !lines.isEmpty { return (lines, "exact match") }
        }
        // Otherwise the synced version whose length is closest.
        if let found = await request("search", [
            URLQueryItem(name: "track_name", value: track), URLQueryItem(name: "artist_name", value: singer)]) as? [[String: Any]] {
            let candidates = found.compactMap { item -> (Double, String)? in
                guard let synced = item["syncedLyrics"] as? String, !synced.isEmpty else { return nil }
                let length = (item["duration"] as? Double) ?? Double(item["duration"] as? Int ?? 0)
                return (abs(length - duration), synced)
            }
            if let best = candidates.min(by: { $0.0 < $1.0 }), duration <= 0 || best.0 <= 15 {
                let lines = parse(best.1)
                if !lines.isEmpty { return (lines, String(format: "closest version, %.0f s apart", best.0)) }
            }
        }
        return nil
    }
}

/// YouTube Music's own lyrics for one recording, the Android app's first source.
/// Because the web player tells us the exact video, no title search is needed.
enum YouTubeMusicLyrics {
    private static let base = "https://music.youtube.com/youtubei/v1/"
    private static let webClient: [String: Any] = ["clientName": "WEB_REMIX", "clientVersion": "1.20241120.01.00", "hl": "en"]
    private static let appVersion = "7.27.52"
    private static let appClient: [String: Any] = ["clientName": "ANDROID_MUSIC", "clientVersion": appVersion, "androidSdkVersion": 34, "hl": "en"]
    private static let appAgent = "com.google.android.apps.youtube.music/\(appVersion) (Linux; U; Android 14) gzip"

    private static func post(_ endpoint: String, _ body: [String: Any], client: [String: Any], agent: String) async -> Any? {
        guard let url = URL(string: base + endpoint + "?prettyPrint=false") else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        var full = body
        full["context"] = ["client": client]
        request.httpBody = try? JSONSerialization.data(withJSONObject: full)
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return try? JSONSerialization.jsonObject(with: data)
    }

    private static func findAll(_ node: Any?, _ key: String, _ out: inout [Any]) {
        if let dict = node as? [String: Any] {
            for (k, v) in dict {
                if k == key { out.append(v) }
                findAll(v, key, &out)
            }
        } else if let list = node as? [Any] {
            for v in list { findAll(v, key, &out) }
        }
    }

    /// Synced lines when the recording has them, otherwise its plain text, otherwise nothing.
    static func fetch(videoId: String) async -> (synced: [TimedLine]?, plain: String?) {
        let next = await post("next", ["videoId": videoId, "isAudioOnly": true], client: webClient, agent: "Mozilla/5.0")
        var ids: [Any] = []
        findAll(next, "browseId", &ids)
        guard let page = ids.compactMap({ $0 as? String }).first(where: { $0.hasPrefix("MPLY") }) else { return (nil, nil) }

        let timed = await post("browse", ["browseId": page], client: appClient, agent: appAgent)
        var data: [Any] = []
        findAll(timed, "timedLyricsData", &data)
        if let rows = data.first as? [[String: Any]], !rows.isEmpty {
            // The time arrives as text for some recordings and as a number for others.
            func milliseconds(_ value: Any?) -> Double? {
                if let text = value as? String { return Double(text) }
                if let number = value as? NSNumber { return number.doubleValue }
                return nil
            }
            let lines = rows.map { row -> TimedLine in
                let start = milliseconds((row["cueRange"] as? [String: Any])?["startTimeMilliseconds"]) ?? 0
                let words = (row["lyricLine"] as? String ?? "").trimmingCharacters(in: .whitespaces)
                return TimedLine(time: start / 1000, text: words.isEmpty ? "♪" : words)
            }.sorted { $0.time < $1.time }
            // Lines that all carry (nearly) the same time are not really synced: hand them on as plain text.
            let distinct = Set(lines.map { Int($0.time) }).count
            if lines.count >= 4 && distinct < max(2, lines.count / 3) {
                appLog("lyrics: the player's own lines carry no usable times (\(distinct) distinct for \(lines.count) lines)")
                return (nil, lines.map(\.text).filter { $0 != "♪" }.joined(separator: "\n"))
            }
            return (lines, nil)
        }

        let plain = await post("browse", ["browseId": page], client: webClient, agent: "Mozilla/5.0")
        var shelves: [Any] = []
        findAll(plain, "musicDescriptionShelfRenderer", &shelves)
        if let shelf = shelves.first as? [String: Any],
           let runs = (shelf["description"] as? [String: Any])?["runs"] as? [[String: Any]] {
            let text = runs.compactMap { $0["text"] as? String }.joined()
            if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return (nil, text) }
        }
        return (nil, nil)
    }
}

extension SongLyrics {
    struct Found {
        let lines: [TimedLine]
        let source: String
        let synced: Bool
    }

    /// Text without timing, spread over the song by line length, as the Android app does.
    static func spread(_ text: String, duration: Double) -> [TimedLine] {
        let rows = text.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        guard !rows.isEmpty, duration > 0 else { return [] }
        let start = min(12, duration * 0.06), end = duration * 0.96
        let total = rows.reduce(0) { $0 + max(10, $1.count) }
        var t = start
        var out: [TimedLine] = []
        for row in rows {
            out.append(TimedLine(time: t, text: row))
            t += (end - start) * Double(max(10, row.count)) / Double(total)
        }
        return out
    }

    /// The Android app's order: YouTube Music's synced lyrics, then LRCLIB, then text without timing.
    static func find(videoId: String?, title: String, artist: String, duration: Double) async -> Found? {
        var plain: String?
        if let videoId, !videoId.isEmpty {
            let own = await YouTubeMusicLyrics.fetch(videoId: videoId)
            if let lines = own.synced, !lines.isEmpty { return Found(lines: lines, source: "YouTube Music", synced: true) }
            plain = own.plain
        }
        if let open = await fetch(title: title, artist: artist, duration: duration) {
            return Found(lines: open.lines, source: "LRCLIB, \(open.how)", synced: true)
        }
        if let plain {
            let lines = spread(plain, duration: duration)
            if !lines.isEmpty { return Found(lines: lines, source: "YouTube Music, text without timing", synced: false) }
        }
        return nil
    }
}
