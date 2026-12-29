import SwiftUI

/// Covers the app on a cold start while the logo draws itself. Home loads underneath, so it costs no waiting.
struct Splash: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var drawn = 0.0
    @State private var isLeaving = false
    let finished: () -> Void

    var body: some View {
        ZStack {
            Color.ground
            HumMark().trim(from: 0, to: drawn)
                .stroke(.accent, style: StrokeStyle(lineWidth: 18, lineCap: .round, lineJoin: .round))
                .frame(width: 150, height: 150)
                .scaleEffect(isLeaving && !reduceMotion ? 1.25 : 1)
        }
        .ignoresSafeArea()
        .opacity(isLeaving ? 0 : 1)
        .allowsHitTesting(!isLeaving)
        .accessibilityHidden(true)
        .task {
            if reduceMotion { drawn = 1 } else { withAnimation(.easeInOut(duration: 0.75)) { drawn = 1 } }
            try? await Task.sleep(for: .seconds(0.95))
            withAnimation(.easeOut(duration: 0.3)) { isLeaving = true } completion: { finished() }
        }
    }
}
