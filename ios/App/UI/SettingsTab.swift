import SwiftUI

struct SettingsTab: View {
    @EnvironmentObject private var player: WebPlayer
    @AppStorage(Prefs.keepScreenOn) private var keepScreenOn = true
    @AppStorage(Prefs.carLook) private var carLook = "auto"
    @State private var copied = false

    private var version: String {
        let info = Bundle.main.infoDictionary
        return "\(info?["CFBundleShortVersionString"] as? String ?? "?") (\(info?["CFBundleVersion"] as? String ?? "?"))"
    }

    /// For people trying a test build: what to copy into a report, and where to send it.
    private var testing: some View {
        Section {
            Button(copied ? "Copied. Paste it into your report" : "Copy diagnostics") {
                UIPasteboard.general.string = Diagnostics.text()
                copied = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 3) { copied = false }
            }
            Link("Report what you see", destination: URL(string: "https://github.com/c9hama/7x-Lyrics/discussions/5")!)
        } header: {
            Text("Testing")
        } footer: {
            Text("Copies this iPhone's model and iOS version, whether the car gave the app a screen, and the app's recent log. No song names and no lyrics.")
        }
    }

    var body: some View {
        Stack {
            Form {
                #if LEGACY
                testing
                #endif

                Section {
                    Toggle("Keep the screen on in Lyrics", isOn: $keepScreenOn)
                } header: {
                    Text("Lyrics")
                } footer: {
                    Text("Lyrics come from YouTube Music's own synced lyrics first, then from LRCLIB, the open lyrics database. To move a song's lines earlier or later, use the timer button on the Lyrics screen.")
                }

                Section {
                    Picker("Look", selection: $carLook) {
                        Text("Auto").tag("auto")
                        Text("Light").tag("light")
                        Text("Dark").tag("dark")
                    }
                } header: {
                    Text("Car screen")
                } footer: {
                    Text("Auto follows the car: light by day, dark at night. This applies to the full-screen lyrics view.")
                }

                Section {
                    Button("Reload the player") { player.reload() }
                    Button("Open the player's start page") { player.goHome() }
                } header: {
                    Text("Player")
                } footer: {
                    Text("The Listen tab is YouTube Music's web player. Signing in there is between you and Google; this app never sees your password.")
                }

                Section {
                    Text("To look up lyrics, the app sends the playing song's name, artist and length to LRCLIB, and its recording id to YouTube Music. Nothing else leaves the phone, and the app has no account or tracking of its own.")
                        .font(.subheadline).foregroundStyle(.secondary)
                } header: {
                    Text("Privacy")
                }

                #if !LEGACY
                testing
                #endif

                Section("About") {
                    HStack {
                        Text("Version")
                        Spacer()
                        Text(version).foregroundStyle(.secondary)
                    }
                    Link("7x Lyrics on GitHub", destination: URL(string: "https://github.com/c9hama/7x-Lyrics")!)
                    Link("7X Devs", destination: URL(string: "https://7xdevs.com")!)
                    Text("Free software under the GPL-3.0 licence. Not affiliated with YouTube or Google.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Settings")
        }
    }
}
