import AVKit
import SlideCore
import SwiftUI

/// Which picture the viewer is on. Shared with the grid, so closing goes back to the right place.
@Observable
final class ViewerPosition {
    var id: Int64
    @ObservationIgnored var isZoomed = false

    init(_ id: Int64) { self.id = id }
}

/// One picture at a time, over everything the browser lists.
struct ViewerView: View {
    let model: BrowseModel
    let position: ViewerPosition
    @State private var showsBars = true
    @State private var showsInfo = false
    @State private var sharing: SharedItems?
    @State private var reading: SharedItems?
    @State private var trimming: TrimTarget?
    @State private var hasQueued = false
    @State private var isLive = false
    @Environment(AppModel.self) private var app
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss

    private var row: BrowseRow? { model.row(position.id) }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            Pager(model: model, position: position, soundOn: preferences.videoSoundOn) { withAnimation(.smooth(duration: 0.2)) { showsBars.toggle() } }
                .ignoresSafeArea()
        }
        .overlay(alignment: .top) { if showsBars { top.transition(.opacity) } }
        .overlay(alignment: .bottom) { if showsBars, let row { bottom(row).transition(.opacity) } }
        .statusBarHidden(!showsBars)
        // The browser underneath is off screen and has stopped listening.
        .task { await model.observe() }
        .environment(\.colorScheme, .dark)
        .sheet(isPresented: $showsInfo) { ItemInfo(id: position.id, store: model.store) }
        .sheet(item: $reading) { TextSheet(assetID: $0.id) }
        .fullScreenCover(item: $trimming) { TrimView(target: $0).inApp(app) }
        .alert("A smaller copy is on its way", isPresented: $hasQueued) {} message: { Text("See Save space in Tools. The original goes on the delete list once the copy has been checked.") }
        .task(id: position.id) { isLive = (try? await model.store.item(position.id))?.isLivePhoto ?? false }
        .sheet(item: $sharing) { ShareSheet(assetIDs: $0.assetIDs) }
        .sensoryFeedback(.selection, trigger: row?.isStaged)
        .onChange(of: row == nil) { _, gone in
            // Deleted elsewhere, or no longer matching the filter.
            if gone { dismiss() }
        }
    }

    private func shrink(_ row: BrowseRow, _ kind: ShrinkKind) {
        Task {
            try? await app.shrinker.add([row.id], kind: kind, settings: preferences.shrinkSettings)
            hasQueued = true
        }
    }

    private var top: some View {
        HStack {
            Button("Close", systemImage: "xmark") { dismiss() }
            Spacer()
            if let row {
                VStack(spacing: 0) {
                    Text(row.date.formatted(date: .abbreviated, time: .omitted)).font(.headline)
                    Text(row.sizeBytes?.sizeText ?? String(localized: "Size unknown")).font(.caption).opacity(0.8)
                }
                .foregroundStyle(.white)
                .shadow(radius: 3)
            }
            Spacer()
            if let row, !row.isVideo { Button("Copy text", systemImage: "text.viewfinder") { reading = SharedItems(assetIDs: [row.assetID]) } }
            Menu("More", systemImage: "ellipsis") {
                Button("Details", systemImage: "info.circle") { showsInfo = true }
                if let row, !row.isStaged {
                    if row.isVideo {
                        Button("Shorten", systemImage: "scissors") { trimming = TrimTarget(id: row.id, assetID: row.assetID) }
                        Button("Make a smaller copy", systemImage: "arrow.down.right.and.arrow.up.left") { shrink(row, .video) }
                    } else if isLive {
                        Button("Keep only the still", systemImage: "livephoto.slash") { shrink(row, .still) }
                    } else {
                        Button("Make a smaller copy", systemImage: "arrow.down.right.and.arrow.up.left") { shrink(row, .photo) }
                    }
                }
            }
            .accessibilityIdentifier("viewerMore")
        }
        .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
        .padding(.horizontal, 16)
    }

    private func bottom(_ row: BrowseRow) -> some View {
        GlassEffectContainer(spacing: 12) {
            HStack(spacing: 12) {
                Button("Share", systemImage: "square.and.arrow.up") { sharing = SharedItems(assetIDs: [row.assetID]) }
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
                if row.isProtected {
                    Label("Protected", systemImage: "lock.fill").foregroundStyle(.white).padding(.horizontal, 18).padding(.vertical, 12).glassEffect()
                } else {
                    Button(row.isStaged ? "Take off the list" : "Delete", systemImage: row.isStaged ? "arrow.uturn.backward" : "trash.fill") {
                        if row.isStaged { model.unstage([row.id]) } else { model.stage([row.id]) }
                    }
                    .buttonStyle(.glassProminent)
                    .tint(row.isStaged ? Color(white: 0.35) : SwipeAction.delete.color)
                    .contentTransition(.symbolEffect(.replace))
                    .accessibilityIdentifier("viewerDelete")
                }
                Button("Keep", systemImage: row.isKept ? "checkmark.circle.fill" : "checkmark") {
                    if row.isKept { model.unstage([row.id]) } else { model.keep([row.id]) }
                }
                .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
                .tint(row.isKept ? SwipeAction.keep.color : nil)
            }
            .controlSize(.large)
        }
        .padding(.bottom, 14)
    }
}

private struct ItemInfo: View {
    let id: Int64
    let store: BrowseStore
    @State private var item: MediaItem?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            details
                .navigationTitle("Details")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .task(id: id) { item = try? await store.item(id) }
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }

    private var details: some View {
        List {
            if let item {
                if let name = item.fileName { LabeledContent("Name", value: name) }
                LabeledContent("Kind", value: item.kindText)
                LabeledContent("Taken", value: item.date.formatted(date: .long, time: .shortened))
                LabeledContent("Size", value: item.sizeText)
                LabeledContent("Dimensions") { Text(verbatim: "\(item.width) × \(item.height)") }
                if let duration = item.durationText { LabeledContent("Length", value: duration) }
            }
        }
    }
}

private struct Pager: UIViewControllerRepresentable {
    let model: BrowseModel
    let position: ViewerPosition
    let soundOn: Bool
    let tapped: () -> Void

    final class Coordinator: NSObject, UIPageViewControllerDataSource, UIPageViewControllerDelegate {
        var parent: Pager
        init(_ parent: Pager) { self.parent = parent }

        func page(_ id: Int64, offset: Int) -> UIViewController? {
            guard let index = parent.model.index[id], let rows = parent.model.rows, rows.indices.contains(index + offset) else { return nil }
            let row = rows[index + offset]
            if row.isVideo { return VideoPage(row, soundOn: parent.soundOn) }
            return PhotoPage(row, tapped: parent.tapped) { [position = parent.position] in position.isZoomed = $0 }
        }

        func pageViewController(_ pager: UIPageViewController, viewControllerBefore page: UIViewController) -> UIViewController? {
            (page as? any ViewerPage).flatMap { self.page($0.row.id, offset: -1) }
        }

        func pageViewController(_ pager: UIPageViewController, viewControllerAfter page: UIViewController) -> UIViewController? {
            (page as? any ViewerPage).flatMap { self.page($0.row.id, offset: 1) }
        }

        func pageViewController(_ pager: UIPageViewController, didFinishAnimating finished: Bool, previousViewControllers: [UIViewController], transitionCompleted: Bool) {
            guard let page = pager.viewControllers?.first as? any ViewerPage else { return }
            parent.position.id = page.row.id
            parent.position.isZoomed = false
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIViewController(context: Context) -> UIPageViewController {
        let pager = UIPageViewController(transitionStyle: .scroll, navigationOrientation: .horizontal, options: [.interPageSpacing: 20])
        pager.dataSource = context.coordinator
        pager.delegate = context.coordinator
        if let first = context.coordinator.page(position.id, offset: 0) { pager.setViewControllers([first], direction: .forward, animated: false) }
        return pager
    }

    func updateUIViewController(_ pager: UIPageViewController, context: Context) { context.coordinator.parent = self }
}

private protocol ViewerPage: UIViewController { var row: BrowseRow { get } }

private func cloudButton(_ title: String, action: @escaping () -> Void) -> UIButton {
    var configuration = UIButton.Configuration.glass()
    configuration.title = title
    configuration.image = UIImage(systemName: "icloud.and.arrow.down")
    configuration.imagePadding = 6
    let button = UIButton(configuration: configuration, primaryAction: UIAction { action in
        (action.sender as? UIButton)?.configuration?.showsActivityIndicator = true
        (action.sender as? UIButton)?.isEnabled = false
    })
    button.addAction(UIAction { _ in action() }, for: .primaryActionTriggered)
    button.translatesAutoresizingMaskIntoConstraints = false
    return button
}

/// A photo that can be pinched and double tapped.
private final class PhotoPage: UIViewController, ViewerPage, UIScrollViewDelegate {
    let row: BrowseRow
    private let tapped: () -> Void
    private let zoomed: (Bool) -> Void
    private let scroll = UIScrollView()
    private let picture = UIImageView()
    private var task: Task<Void, Never>?
    private var cloud: UIButton?

    init(_ row: BrowseRow, tapped: @escaping () -> Void, zoomed: @escaping (Bool) -> Void) {
        self.row = row
        self.tapped = tapped
        self.zoomed = zoomed
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        scroll.frame = view.bounds
        scroll.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        scroll.maximumZoomScale = 6
        scroll.delegate = self
        scroll.showsHorizontalScrollIndicator = false
        scroll.showsVerticalScrollIndicator = false
        scroll.contentInsetAdjustmentBehavior = .never
        picture.contentMode = .scaleAspectFit
        picture.isAccessibilityElement = true
        picture.accessibilityTraits = .image
        picture.accessibilityLabel = String(localized: "Photo") + ", " + row.date.formatted(date: .long, time: .omitted)
        scroll.addSubview(picture)
        view.addSubview(scroll)
        let double = UITapGestureRecognizer(target: self, action: #selector(doubleTapped))
        double.numberOfTapsRequired = 2
        let single = UITapGestureRecognizer(target: self, action: #selector(singleTapped))
        single.require(toFail: double)
        scroll.addGestureRecognizer(double)
        scroll.addGestureRecognizer(single)
        load(allowDownload: false)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        if scroll.zoomScale == 1 {
            picture.frame = scroll.bounds
            scroll.contentSize = scroll.bounds.size
        }
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        scroll.setZoomScale(1, animated: false)
    }

    private func load(allowDownload: Bool) {
        task?.cancel()
        task = Task { [weak self, row] in
            for await result in ImageLoader.images(assetID: row.assetID, pixels: CGSize(width: 4000, height: 4000), fill: false, allowDownload: allowDownload) {
                guard let self, !Task.isCancelled else { return }
                picture.image = result.image
                showCloud(result.isOnlyInCloud)
            }
        }
    }

    private func showCloud(_ on: Bool) {
        cloud?.removeFromSuperview()
        cloud = nil
        guard on else { return }
        let button = cloudButton(String(localized: "Load full quality")) { [weak self] in self?.load(allowDownload: true) }
        view.addSubview(button)
        NSLayoutConstraint.activate([
            button.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            button.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 64),
        ])
        cloud = button
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { picture }

    func scrollViewDidEndZooming(_ scrollView: UIScrollView, with view: UIView?, atScale scale: CGFloat) { zoomed(scale > 1.01) }

    @objc private func singleTapped() { tapped() }

    @objc private func doubleTapped(_ tap: UITapGestureRecognizer) {
        if scroll.zoomScale > 1.01 {
            scroll.setZoomScale(1, animated: true)
        } else {
            let point = tap.location(in: picture), size = CGSize(width: scroll.bounds.width / 3, height: scroll.bounds.height / 3)
            scroll.zoom(to: CGRect(x: point.x - size.width / 2, y: point.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
    }
}

/// A video with the system's own controls. Held on the right half it plays fast, on the left half backward.
private final class VideoPage: AVPlayerViewController, ViewerPage, UIGestureRecognizerDelegate {
    let row: BrowseRow
    private let soundOn: Bool
    private var isShown = false
    private var cloud: UIButton?
    private let skimmer = Skimmer()

    init(_ row: BrowseRow, soundOn: Bool) {
        self.row = row
        self.soundOn = soundOn
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        allowsPictureInPicturePlayback = false
        updatesNowPlayingInfoCenter = false
        let player = AVPlayer()
        player.isMuted = !soundOn
        self.player = player
        // Keeps the system's line clear of the buttons above and below.
        additionalSafeAreaInsets = UIEdgeInsets(top: 56, left: 0, bottom: 76, right: 0)
        let hold = UILongPressGestureRecognizer(target: self, action: #selector(held))
        hold.minimumPressDuration = 0.35
        hold.delegate = self
        view.addGestureRecognizer(hold)
        load(allowDownload: false)
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

    /// Not on the controls: a finger resting on the line is about to drag it.
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        touch.location(in: view).y < view.bounds.height - view.safeAreaInsets.bottom - 90 && touch.location(in: view).y > view.safeAreaInsets.top
    }

    @objc private func held(_ hold: UILongPressGestureRecognizer) {
        guard let player, player.currentItem?.status == .readyToPlay else { return }
        switch hold.state {
        case .began: skimmer.start(hold.location(in: view).x < view.bounds.midX ? .back : .forward, on: player)
        case .ended, .cancelled, .failed: skimmer.stop(on: player)
        default: break
        }
    }

    private func load(allowDownload: Bool) {
        Task { [weak self, row] in
            let item = await VideoController.playerItem(row.assetID, allowDownload: allowDownload)
            guard let self else { return }
            cloud?.removeFromSuperview()
            cloud = nil
            if let item {
                player?.replaceCurrentItem(with: item.value)
                if isShown { player?.play() }
            } else {
                let button = cloudButton(String(localized: "Play from iCloud")) { [weak self] in self?.load(allowDownload: true) }
                view.addSubview(button)
                NSLayoutConstraint.activate([button.centerXAnchor.constraint(equalTo: view.centerXAnchor), button.centerYAnchor.constraint(equalTo: view.centerYAnchor)])
                cloud = button
            }
        }
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        isShown = true
        try? AVAudioSession.sharedInstance().setCategory(soundOn ? .playback : .ambient)
        player?.play()
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        isShown = false
        if let player { skimmer.stop(on: player, plays: false) }
        player?.pause()
    }
}
