import SlideCore
import SwiftUI

/// "Clear N GB". Counts what is deleted from the moment it is set.
struct GoalCard: View {
    @Environment(AppModel.self) private var model
    @State private var editing = false
    @State private var celebrates = false

    private var progress: CleanupProgress { model.progress }

    var body: some View {
        Card {
            if let goal = progress.goal {
                HStack(spacing: 16) {
                    ring
                    VStack(alignment: .leading, spacing: 4) {
                        Text(progress.isGoalReached ? "Goal reached" : "Goal: clear \(goal.targetBytes.sizeText)").font(.headline)
                        Text(progress.isGoalReached
                            ? "Well done. You cleared \(progress.towardsGoal.sizeText) since you set it."
                            : "\(progress.towardsGoal.sizeText) cleared, \(progress.remaining.sizeText) to go.")
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                    Menu("Goal options", systemImage: "ellipsis.circle") {
                        Button(progress.isGoalReached ? "New goal" : "Change", systemImage: "target") { editing = true }
                        Button("Remove", systemImage: "xmark", role: .destructive) { set(nil) }
                    }
                    .labelStyle(.iconOnly).font(.title3)
                }
            } else {
                Label("Set a goal", systemImage: "target").font(.headline)
                Text("Pick how much space to clear and watch the ring fill.").font(.subheadline).foregroundStyle(.secondary)
                Button("Set goal") { editing = true }.buttonStyle(.bordered).buttonBorderShape(.capsule).accessibilityIdentifier("setGoal")
            }
        }
        .overlay { if celebrates { Confetti().frame(height: 500) } }
        .sensoryFeedback(.success, trigger: celebrates) { _, now in now }
        .task(id: progress.isGoalReached) {
            guard progress.isGoalReached else { return celebrates = false }
            if (try? await model.stats.claimCelebration()) == true { celebrates = true }
        }
        .sheet(isPresented: $editing) { GoalSheet { set($0) } }
    }

    private var ring: some View {
        ZStack {
            Circle().stroke(.tint.opacity(0.2), lineWidth: 8)
            Circle().trim(from: 0, to: progress.fraction)
                .stroke(.tint, style: StrokeStyle(lineWidth: 8, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.spring(response: 0.8, dampingFraction: 0.75), value: progress.fraction)
            if progress.isGoalReached {
                Image(systemName: "checkmark").font(.title3.bold()).foregroundStyle(.tint)
            } else {
                Text(progress.fraction, format: .percent.precision(.fractionLength(0))).font(.caption.bold()).monospacedDigit()
            }
        }
        .frame(width: 62, height: 62)
        .accessibilityElement(children: .combine)
    }

    private func set(_ bytes: Int64?) { Task { try? await model.stats.setGoal(bytes) } }
}

private struct GoalSheet: View {
    let save: (Int64) -> Void
    @State private var custom = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(Goal.presets, id: \.self) { bytes in
                        Button(bytes.sizeText) { finish(bytes) }.accessibilityIdentifier("goal-\(bytes / 1_000_000_000)")
                    }
                } footer: {
                    Text("Only what you delete from now on counts.")
                }
                Section("Other amount") {
                    HStack {
                        TextField("0", text: $custom).keyboardType(.decimalPad)
                        Text("GB").foregroundStyle(.secondary)
                        Button("Set") { if let bytes = Goal.bytes(fromGigabytes: custom) { finish(bytes) } }
                            .disabled(Goal.bytes(fromGigabytes: custom) == nil)
                    }
                    if !custom.isEmpty, Goal.bytes(fromGigabytes: custom) == nil {
                        Text("Enter an amount between 0 and 1,000 GB.").font(.footnote).foregroundStyle(.secondary)
                    }
                }
            }
            .navigationTitle("Clear up space")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }

    private func finish(_ bytes: Int64) {
        save(bytes)
        dismiss()
    }
}
