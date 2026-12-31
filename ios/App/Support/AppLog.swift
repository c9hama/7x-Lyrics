import Foundation
import os

private let logger = Logger(subsystem: "com.sevenxdevs.lyrics", category: "app")

/// A line in the system log. Development builds also keep the lines in Documents/app.log, which
/// can be copied off the phone. Song names and lyric words are never logged.
func appLog(_ message: String) {
    logger.info("\(message, privacy: .public)")
    RecentLog.shared.add(message)
    #if DEBUG
    DebugLog.shared.add(message)
    #endif
}

/// The last few hundred lines, kept in memory so a tester can copy them (Settings > Copy diagnostics).
final class RecentLog: @unchecked Sendable {
    static let shared = RecentLog()
    private let queue = DispatchQueue(label: "com.sevenxdevs.lyrics.recent")
    private var lines: [String] = []
    private let stamp: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "HH:mm:ss"
        return f
    }()

    func add(_ message: String) {
        let line = stamp.string(from: Date()) + " " + message
        queue.async {
            self.lines.append(line)
            if self.lines.count > 300 { self.lines.removeFirst(self.lines.count - 300) }
        }
    }

    var text: String { queue.sync { lines.joined(separator: "\n") } }
}

#if DEBUG
final class DebugLog: @unchecked Sendable {
    static let shared = DebugLog()
    private let queue = DispatchQueue(label: "com.sevenxdevs.lyrics.log")
    private let url = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("app.log")
    private let stamp: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "HH:mm:ss.SSS"
        return f
    }()

    private init() {
        // Start each run with an empty file, so it never grows without bound.
        try? Data().write(to: url)
    }

    func add(_ message: String) {
        let line = stamp.string(from: Date()) + " " + message + "\n"
        queue.async { [url] in
            guard let data = line.data(using: .utf8), let handle = try? FileHandle(forWritingTo: url) else { return }
            defer { try? handle.close() }
            _ = try? handle.seekToEnd()
            try? handle.write(contentsOf: data)
        }
    }
}
#endif
