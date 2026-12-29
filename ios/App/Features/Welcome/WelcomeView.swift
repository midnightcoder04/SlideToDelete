import SlideCore
import SwiftUI

/// First start: what the app does, what each swipe does, what happens to deleted items, then photo access.
struct WelcomeView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var page: Int? = 0

    private var denied: Bool { model.access == .denied || model.access == .restricted }
    private var isLast: Bool { denied || page == Self.pages - 1 }
    private static let pages = 4
    private static let choicePage = 1

    var body: some View {
        VStack(spacing: 0) {
            if denied {
                Page(title: "Photo access is off", text: "Turn it on in Settings, under Photos, and choose Full Access. Without it there is nothing to sort.") { Emblem(symbol: "photo.badge.exclamationmark", color: .orange) }
            } else {
                ScrollView(.horizontal) {
                    HStack(spacing: 0) {
                        Page(title: "Free up space, one swipe at a time", text: "Every photo and video gets a card. Swipe left to delete, right to keep, up to decide later.") { DemoPile().accessibilityHidden(true) }.id(0)
                        Page(title: "Make the swipes yours", text: "Tap a side to choose what that swipe does, or keep the usual ones. You can change them later in Tools.") {
                            VStack(spacing: 4) {
                                SwipePad(actions: Bindable(model.preferences).actions).frame(maxWidth: 400)
                                // Keeps its place, so nothing moves after the first choice.
                                Button("Back to the usual ones") { model.preferences.actions = .standard }
                                    .font(.subheadline).frame(minHeight: 44)
                                    .opacity(model.preferences.actions == .standard ? 0 : 1)
                                    .disabled(model.preferences.actions == .standard)
                                    .accessibilityHidden(model.preferences.actions == .standard)
                            }
                        }
                        .id(Self.choicePage)
                        Page(title: "Nothing goes without your say", text: "Deleting only makes a list. You check it, confirm, and items stay in Recently Deleted for up to 30 days.") { Emblem(symbol: "arrow.uturn.backward.circle.fill", color: SwipeAction.keep.color) }.id(2)
                        Page(title: "Your photos stay yours", text: "Everything happens on this device. No account, no ads, no tracking. Next, iOS asks for access to your photos: choose Full Access to sort all of them.") { Emblem(symbol: "lock.shield.fill", color: .brandFill) }.id(3)
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: $page)
                .scrollIndicators(.hidden)
                HStack(spacing: 8) {
                    ForEach(0..<Self.pages, id: \.self) { i in
                        Capsule().fill(i == page ? AnyShapeStyle(.tint) : AnyShapeStyle(.quaternary)).frame(width: i == page ? 22 : 8, height: 8)
                    }
                }
                .animation(.spring(response: 0.35, dampingFraction: 0.7), value: page)
                .padding(.vertical, 18)
                .accessibilityHidden(true)
            }
            Button(action: next) {
                Text(denied ? "Open Settings" : isLast ? "Continue" : page == Self.choicePage ? "Use these swipes" : "Next").fontWeight(.semibold).frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .tint(.brandFill)
            .controlSize(.extraLarge)
            .frame(maxWidth: 460)
            .padding(.horizontal, 24)
            .accessibilityIdentifier("welcomeNext")
            Button("Choose albums instead") { Task { await model.requestAccess(thenChooseAlbums: true) } }
                .font(.subheadline)
                .frame(minHeight: 44)
                // Keeps its place, so the button above does not move between pages.
                .opacity(isLast && !denied ? 1 : 0)
                .disabled(!isLast || denied)
                .accessibilityHidden(!isLast || denied)
                .accessibilityIdentifier("welcomeAlbums")
        }
        .overlay(alignment: .topLeading) {
            if !denied, let page, page > 0 {
                Button("Back", systemImage: "chevron.backward") { withAnimation(.smooth) { self.page = page - 1 } }
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
                    .padding(.horizontal, 14).padding(.vertical, 6)
            }
        }
    }

    private func next() {
        if denied {
            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
        } else if isLast {
            Task { await model.requestAccess() }
        } else {
            withAnimation(.smooth) { page = (page ?? 0) + 1 }
        }
    }
}

private struct Page<Art: View>: View {
    let title: LocalizedStringResource
    let text: LocalizedStringResource
    @ViewBuilder let art: Art

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                art.frame(minHeight: 270)
                Text(title).font(.largeTitle.bold()).fixedSize(horizontal: false, vertical: true)
                Text(text).font(.body).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
            .multilineTextAlignment(.center)
            .padding(24)
            .frame(maxWidth: 520)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .containerRelativeFrame(.horizontal)
    }
}

private struct Emblem: View {
    let symbol: String
    let color: Color

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 92))
            .foregroundStyle(color.gradient)
            .frame(width: 190, height: 190)
            .background(color.opacity(0.13), in: .circle)
            .accessibilityHidden(true)
    }
}

/// A small pile that swipes itself: left, right, up.
private struct DemoPile: View {
    private static let order: [SwipeAction] = [.delete, .keep, .later]
    private static let directions: [SwipeDirection] = [.left, .right, .up]
    @State private var step = 0
    @State private var offset: CGSize = .zero
    @State private var shown = 1.0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            card(step + 2).scaleEffect(0.84).offset(y: 40).opacity(0.5)
            card(step + 1).scaleEffect(0.92).offset(y: 20).opacity(0.8)
            card(step)
                .overlay {
                    let action = Self.order[step % 3]
                    Image(systemName: action.symbol).font(.system(size: 40, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 84, height: 84).background(action.color, in: .circle)
                        .opacity(min(1, (abs(offset.width) + abs(offset.height)) / 60))
                }
                .rotationEffect(.degrees(offset.width / 14))
                .offset(offset)
                .opacity(shown)
        }
        .task {
            guard !reduceMotion else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(0.9))
                let v = Self.directions[step % 3].vector
                withAnimation(.spring(response: 0.5, dampingFraction: 0.7)) { offset = CGSize(width: v.width * 70, height: v.height * 60) }
                try? await Task.sleep(for: .seconds(0.7))
                withAnimation(.easeIn(duration: 0.28)) {
                    offset = CGSize(width: v.width * 260, height: v.height * 260)
                    shown = 0
                }
                try? await Task.sleep(for: .seconds(0.3))
                step += 1
                offset = .zero
                shown = 1
            }
        }
    }

    private func card(_ index: Int) -> some View {
        let colors: [[Color]] = [[.orange, .pink], [.teal, .blue], [.green, .mint], [.purple, .indigo]]
        let symbols = ["mountain.2.fill", "cup.and.saucer.fill", "leaf.fill", "moon.stars.fill"]
        return RoundedRectangle(cornerRadius: 26, style: .continuous)
            .fill(LinearGradient(colors: colors[index % 4], startPoint: .topLeading, endPoint: .bottomTrailing))
            .overlay { Image(systemName: symbols[index % 4]).font(.system(size: 58)).foregroundStyle(.white.opacity(0.85)) }
            .frame(width: 160, height: 210)
            .shadow(color: .black.opacity(0.18), radius: 10, y: 5)
    }
}
