import SwiftUI

/// YouTube Music's own web player. Music is chosen and played here.
struct ListenTab: View {
    @EnvironmentObject private var player: WebPlayer
    @AppStorage(Prefs.seenWelcome) private var seenWelcome = false

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            WebPlayerView()
            if let failure = player.failure {
                VStack(spacing: 14) {
                    Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundStyle(.secondary)
                    Text("The player could not load").font(.headline)
                    Text(failure).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                    Button("Try again") { player.reload() }.buttonStyle(.borderedProminent).foregroundStyle(Brand.ink)
                }
                .padding(32)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color(.systemBackground))
            } else if player.isLoading && !player.snapshot.hasPlayer {
                ProgressView().controlSize(.large).tint(.white)
            }
        }
        .safeAreaInset(edge: .bottom) {
            if !seenWelcome && player.failure == nil {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Play your music here").font(.headline)
                    Text("This is YouTube Music's own player. Lyrics for what you play show in the Lyrics tab and on your car's screen.")
                        .font(.subheadline).foregroundStyle(.secondary)
                    Button("Got it") { withAnimation { seenWelcome = true } }
                        .buttonStyle(.borderedProminent).foregroundStyle(Brand.ink)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                }
                .padding(16)
                .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .padding(.horizontal, 12).padding(.bottom, 8)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
    }
}
