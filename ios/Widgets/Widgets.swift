import AppIntents
import SwiftUI
import WidgetKit

@main
struct SlideWidgets: WidgetBundle {
    var body: some Widget {
        OnThisDayWidget()
        GoalWidget()
        FreeSpaceWidget()
        QuickRoundControl()
    }
}

struct QuickRoundControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "quick-round") {
            ControlWidgetButton(action: StartRoundIntent()) { Label("Quick round", systemImage: "bolt.fill") }
        }
        .displayName("Quick round")
        .description("A few random photos and videos to sort.")
    }
}

/// A ring with something in the middle, for the goal and the free space.
struct Ring<Center: View>: View {
    let fraction: Double
    let width: CGFloat
    @ViewBuilder let center: Center

    var body: some View {
        ZStack {
            Circle().stroke(Color.accent.opacity(0.2), lineWidth: width)
            Circle().trim(from: 0, to: fraction)
                .stroke(Color.accent, style: StrokeStyle(lineWidth: width, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .widgetAccentable()
            center
        }
        .padding(width / 2)
    }
}

extension Color {
    /// `accentColor` is the system's blue in a widget.
    static let accent = Color("AccentColor")
}
