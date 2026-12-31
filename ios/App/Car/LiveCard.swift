#if !LEGACY
import ActivityKit
import Foundation

/// The lyrics card on the Lock Screen and on CarPlay's dashboard. One card is started when music
/// starts (the system only lets an app start one while it is on screen) and then kept across songs.
@MainActor
final class LiveCard {
    private var activity: Activity<LyricsAttributes>?
    private var lastState: LyricsAttributes.ContentState?
    private var saidSwitchedOff = false

    /// Removes cards left over from an earlier run of the app.
    func endLeftovers() {
        let old = Activity<LyricsAttributes>.activities
        guard !old.isEmpty else { return }
        Task { for card in old { await card.end(nil, dismissalPolicy: .immediate) } }
    }

    func show(_ state: LyricsAttributes.ContentState) {
        guard state != lastState else { return }
        lastState = state
        guard ActivityAuthorizationInfo().areActivitiesEnabled else {
            // The listener (or the phone's settings) has Live Activities off for this app; the card cannot show.
            if !saidSwitchedOff { saidSwitchedOff = true; appLog("card: Live Activities are switched off for this app on this iPhone") }
            return
        }
        if let activity {
            Task { await activity.update(.init(state: state, staleDate: nil)) }
        } else {
            do {
                activity = try Activity.request(attributes: LyricsAttributes(startedAt: Date()), content: .init(state: state, staleDate: nil), pushType: nil)
                appLog("card: started")
            } catch {
                appLog("card: could not start (\(error.localizedDescription))")
            }
        }
    }

    func end() {
        lastState = nil
        guard let current = activity else { return }
        activity = nil
        Task { await current.end(nil, dismissalPolicy: .immediate) }
        appLog("card: ended")
    }
}
#else
import Foundation

/// The build for older iOS has no card: Live Activities start with iOS 16.1.
@MainActor
final class LiveCard {
    func endLeftovers() {}
    func show(_ state: LyricsAttributes.ContentState) {}
    func end() {}
}
#endif
