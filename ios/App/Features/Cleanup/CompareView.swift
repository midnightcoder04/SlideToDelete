import SlideCore
import SwiftUI

/// Two pictures at a time, zooming together. The one that is kept meets the next, until one is left.
struct CompareView: View {
    let items: [SmartItem]
    let done: (_ losers: [Int64]) -> Void
    @State private var left: SmartItem
    @State private var right: SmartItem
    @State private var next = 2
    @State private var losers: [Int64] = []
    @State private var zoom: CGFloat = 1
    @State private var pan: CGSize = .zero
    @State private var zoomStart: CGFloat?
    @State private var panStart: CGSize?
    @Environment(\.dismiss) private var dismiss

    init(items: [SmartItem], done: @escaping ([Int64]) -> Void) {
        self.items = items
        self.done = done
        _left = State(initialValue: items[0])
        _right = State(initialValue: items[1])
    }

    var body: some View {
        NavigationStack {
            GeometryReader { geometry in
                let isWide = geometry.size.width > geometry.size.height
                let layout = isWide ? AnyLayout(HStackLayout(spacing: 6)) : AnyLayout(VStackLayout(spacing: 6))
                layout {
                    side(left) { choose(left, over: right) }
                    side(right) { choose(right, over: left) }
                }
            }
            .background(.black)
            .contentShape(.rect)
            .gesture(magnify.simultaneously(with: drag))
            .onTapGesture(count: 2) {
                withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) {
                    zoom = zoom > 1 ? 1 : 3
                    pan = .zero
                }
            }
            .navigationTitle("\(min(next, items.count)) of \(items.count)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { Button("Keep both") { advance(keeping: left) }.accessibilityIdentifier("keepBoth") }
            }
        }
        .edgeBack { dismiss() }
        .environment(\.colorScheme, .dark)
        .sensoryFeedback(.impact(weight: .light), trigger: losers)
    }

    private func side(_ item: SmartItem, keep: @escaping () -> Void) -> some View {
        ComparePicture(assetID: item.assetID)
            .id(item.id)
            .scaleEffect(zoom)
            .offset(pan)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .clipped()
            .overlay(alignment: .bottom) {
                Button(action: keep) { Label("Keep this", systemImage: "checkmark").fontWeight(.semibold) }
                    .buttonStyle(.glassProminent).tint(SwipeAction.keep.color).controlSize(.large).padding(12)
                    .accessibilityIdentifier("keepThis")
            }
            .overlay(alignment: .topLeading) {
                Text(item.sizeBytes?.sizeText ?? "").font(.footnote.weight(.semibold)).foregroundStyle(.white).shadow(radius: 2).padding(12)
            }
            .transition(.scale(scale: 0.8).combined(with: .opacity))
    }

    private func choose(_ winner: SmartItem, over loser: SmartItem) {
        // Kept and protected ones never go on the list, whatever is chosen here.
        if !loser.isSpared { losers.append(loser.id) }
        advance(keeping: winner)
    }

    private func advance(keeping winner: SmartItem) {
        guard next < items.count else {
            done(losers)
            dismiss()
            return
        }
        withAnimation(.spring(response: 0.4, dampingFraction: 0.75)) {
            if winner.id == left.id { right = items[next] } else { left = items[next] }
            next += 1
            zoom = 1
            pan = .zero
        }
    }

    private var magnify: some Gesture {
        MagnifyGesture()
            .onChanged { value in
                let start = zoomStart ?? zoom
                zoomStart = start
                zoom = min(8, max(1, start * value.magnification))
            }
            .onEnded { _ in
                zoomStart = nil
                if zoom < 1.05 { withAnimation(.smooth) { zoom = 1; pan = .zero } }
            }
    }

    private var drag: some Gesture {
        DragGesture()
            .onChanged { value in
                guard zoom > 1 else { return }
                let start = panStart ?? pan
                panStart = start
                pan = CGSize(width: start.width + value.translation.width, height: start.height + value.translation.height)
            }
            .onEnded { _ in panStart = nil }
    }
}

private struct ComparePicture: View {
    let assetID: String
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color.black
            if let image { Image(uiImage: image).resizable().scaledToFit() } else { ProgressView() }
        }
        .task {
            for await result in ImageLoader.images(assetID: assetID, pixels: CGSize(width: 3000, height: 3000), fill: false, allowDownload: false) { image = result.image }
        }
    }
}
