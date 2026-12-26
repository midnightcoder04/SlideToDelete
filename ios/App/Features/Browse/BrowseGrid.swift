import SlideCore
import SwiftUI
import UIKit

/// The picture grid. UIKit, for dragging two fingers over pictures to select them, pinching to change the size of the
/// pictures, and opening one out of its place.
struct BrowseGrid: UIViewControllerRepresentable {
    let model: BrowseModel
    let app: AppModel
    /// Read here, so SwiftUI calls update when one of them changes.
    let version: Int
    let selection: Set<Int64>
    let isSelecting: Bool
    @Binding var level: Int

    func makeUIViewController(context: Context) -> BrowseGridController {
        BrowseGridController(model: model, app: app, level: level) { level = $0 }
    }

    func updateUIViewController(_ controller: BrowseGridController, context: Context) {
        controller.update(version: version, selection: selection, isSelecting: isSelecting)
    }
}

final class BrowseGridController: UIViewController, UICollectionViewDelegate, UICollectionViewDataSourcePrefetching {
    /// Wanted width of a picture for each pinch step.
    private static let widths: [CGFloat] = [190, 122, 88, 60]
    private static let spacing: CGFloat = 2

    private let model: BrowseModel
    private let app: AppModel
    private var level: Int
    private let levelChanged: (Int) -> Void
    private var collection: UICollectionView!
    private var source: UICollectionViewDiffableDataSource<Int, Int64>!
    private var titles: [Int: String] = [:]
    private var shown: [Int64: BrowseRow] = [:]
    private var shownVersion = -1
    private var pinchStep: CGFloat = 1

    init(model: BrowseModel, app: AppModel, level: Int, levelChanged: @escaping (Int) -> Void) {
        self.model = model
        self.app = app
        self.level = min(max(0, level), Self.widths.count - 1)
        self.levelChanged = levelChanged
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        collection = UICollectionView(frame: view.bounds, collectionViewLayout: layout(level))
        collection.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        collection.backgroundColor = .clear
        collection.delegate = self
        collection.prefetchDataSource = self
        collection.allowsMultipleSelectionDuringEditing = true
        collection.alwaysBounceVertical = true
        collection.accessibilityIdentifier = "browseGrid"
        view.addSubview(collection)
        setContentScrollView(collection)
        collection.addGestureRecognizer(UIPinchGestureRecognizer(target: self, action: #selector(pinched)))

        let cell = UICollectionView.CellRegistration<GridCell, Int64> { [weak self] cell, path, id in
            guard let self, let row = shown[id] else { return }
            cell.show(row, pixels: pixels(at: path))
        }
        source = UICollectionViewDiffableDataSource(collectionView: collection) { view, path, id in
            view.dequeueConfiguredReusableCell(using: cell, for: path, item: id)
        }
        let header = UICollectionView.SupplementaryRegistration<UICollectionViewListCell>(elementKind: UICollectionView.elementKindSectionHeader) { [weak self] view, _, path in
            guard let self else { return }
            var content = UIListContentConfiguration.header()
            content.text = source.sectionIdentifier(for: path.section).flatMap { self.titles[$0] }
            content.textProperties.font = .preferredFont(forTextStyle: .headline)
            content.textProperties.color = .label
            content.axesPreservingSuperviewLayoutMargins = []
            content.directionalLayoutMargins = NSDirectionalEdgeInsets(top: 14, leading: 16, bottom: 8, trailing: 16)
            view.contentConfiguration = content
            view.backgroundConfiguration = .clear()
        }
        source.supplementaryViewProvider = { view, _, path in view.dequeueConfiguredReusableSupplementary(using: header, for: path) }
    }

    // MARK: Contents

    func update(version: Int, selection: Set<Int64>, isSelecting: Bool) {
        loadViewIfNeeded()
        if version != shownVersion {
            shownVersion = version
            apply(model.rows ?? [])
        }
        if collection.isEditing != isSelecting { collection.isEditing = isSelecting }
        let current = Set((collection.indexPathsForSelectedItems ?? []).compactMap(source.itemIdentifier))
        guard current != selection else { return }
        for id in current.subtracting(selection) { source.indexPath(for: id).map { collection.deselectItem(at: $0, animated: false) } }
        for id in selection.subtracting(current) { collection.selectItem(at: source.indexPath(for: id), animated: false, scrollPosition: []) }
    }

    private func apply(_ rows: [BrowseRow]) {
        let old = shown
        shown = Dictionary(uniqueKeysWithValues: rows.map { ($0.id, $0) })
        var snapshot = NSDiffableDataSourceSnapshot<Int, Int64>()
        titles = [:]
        if model.query.order == .newest || model.query.order == .oldest {
            var section: [Int64] = [], key: Int?
            func close() {
                guard let key, !section.isEmpty else { return }
                snapshot.appendSections([key])
                snapshot.appendItems(section)
                section = []
            }
            let calendar = Calendar.decks
            // Rows are in order of date, so the month only has to be worked out when one leaves the current month.
            var month: DateInterval?
            for row in rows {
                if month.map({ row.date < $0.start || row.date >= $0.end }) ?? true {
                    close()
                    month = calendar.dateInterval(of: .month, for: row.date)
                    let parts = calendar.dateComponents([.year, .month], from: row.date)
                    key = (parts.year ?? 0) * 100 + (parts.month ?? 0)
                    titles[key!] = row.date.formatted(.dateTime.month(.wide).year())
                }
                section.append(row.id)
            }
            close()
        } else {
            snapshot.appendSections([0])
            snapshot.appendItems(rows.map(\.id))
        }
        let sameItems = snapshot.itemIdentifiers == source.snapshot().itemIdentifiers
        if sameItems {
            let changed = collection.indexPathsForVisibleItems.compactMap(source.itemIdentifier).filter { old[$0] != shown[$0] }
            var current = source.snapshot()
            current.reconfigureItems(changed)
            source.apply(current, animatingDifferences: false)
        } else {
            // Animating is for a few pictures coming or going, not for another filter.
            let few = !old.isEmpty && abs(old.count - rows.count) < 200 && rows.count < 5000
            source.apply(snapshot, animatingDifferences: few)
        }
    }

    // MARK: Layout

    private func layout(_ level: Int) -> UICollectionViewCompositionalLayout {
        UICollectionViewCompositionalLayout { [weak self] section, environment in
            let width = environment.container.effectiveContentSize.width
            let columns = max(2, Int((width / Self.widths[level]).rounded()))
            let item = NSCollectionLayoutItem(layoutSize: .init(widthDimension: .fractionalWidth(1 / CGFloat(columns)), heightDimension: .fractionalHeight(1)))
            let side = (width - Self.spacing * CGFloat(columns - 1)) / CGFloat(columns)
            let group = NSCollectionLayoutGroup.horizontal(layoutSize: .init(widthDimension: .fractionalWidth(1), heightDimension: .absolute(side)), repeatingSubitem: item, count: columns)
            group.interItemSpacing = .fixed(Self.spacing)
            let result = NSCollectionLayoutSection(group: group)
            result.interGroupSpacing = Self.spacing
            if self?.titles.isEmpty == false {
                let header = NSCollectionLayoutBoundarySupplementaryItem(
                    layoutSize: .init(widthDimension: .fractionalWidth(1), heightDimension: .estimated(44)),
                    elementKind: UICollectionView.elementKindSectionHeader, alignment: .top
                )
                result.boundarySupplementaryItems = [header]
            }
            return result
        }
    }

    private func pixels(at path: IndexPath) -> CGSize {
        let side = collection.layoutAttributesForItem(at: path)?.size.width ?? Self.widths[level]
        // Rounded up in steps, so the prepared pictures fit whatever the exact cell width is.
        let pixels = (side * traitCollection.displayScale / 60).rounded(.up) * 60
        return CGSize(width: pixels, height: pixels)
    }

    @objc private func pinched(_ pinch: UIPinchGestureRecognizer) {
        if pinch.state == .began { pinchStep = 1 }
        guard pinch.state == .changed else { return }
        let relative = pinch.scale / pinchStep
        let next = relative > 1.35 ? level - 1 : relative < 0.72 ? level + 1 : level
        guard next != level, Self.widths.indices.contains(next) else { return }
        pinchStep = pinch.scale
        level = next
        levelChanged(next)
        UISelectionFeedbackGenerator().selectionChanged()
        let visible = collection.indexPathsForVisibleItems
        collection.setCollectionViewLayout(layout(next), animated: true) { [weak self] _ in
            guard let self else { return }
            // Bigger cells need sharper pictures.
            var current = source.snapshot()
            current.reconfigureItems(visible.compactMap(source.itemIdentifier).filter { current.indexOfItem($0) != nil })
            source.apply(current, animatingDifferences: false)
        }
    }

    // MARK: Loading ahead

    func collectionView(_ view: UICollectionView, prefetchItemsAt paths: [IndexPath]) { cache(paths, start: true) }
    func collectionView(_ view: UICollectionView, cancelPrefetchingForItemsAt paths: [IndexPath]) { cache(paths, start: false) }

    private func cache(_ paths: [IndexPath], start: Bool) {
        guard let first = paths.first else { return }
        let ids = paths.compactMap { source.itemIdentifier(for: $0) }.compactMap { shown[$0]?.assetID }
        ImageLoader.preload(ids, pixels: pixels(at: first), start: start)
    }

    // MARK: Selecting

    func collectionView(_ view: UICollectionView, shouldBeginMultipleSelectionInteractionAt path: IndexPath) -> Bool { true }
    func collectionView(_ view: UICollectionView, didBeginMultipleSelectionInteractionAt path: IndexPath) {
        view.isEditing = true
        model.isSelecting = true
    }

    func collectionView(_ view: UICollectionView, didSelectItemAt path: IndexPath) {
        guard view.isEditing, let id = source.itemIdentifier(for: path) else { return view.deselectItem(at: path, animated: false) }
        model.selection.insert(id)
    }

    func collectionView(_ view: UICollectionView, didDeselectItemAt path: IndexPath) {
        if let id = source.itemIdentifier(for: path) { model.selection.remove(id) }
    }

    // MARK: Opening

    func collectionView(_ view: UICollectionView, performPrimaryActionForItemAt path: IndexPath) {
        guard !view.isEditing, let id = source.itemIdentifier(for: path) else { return }
        open(id)
    }

    private func open(_ id: Int64) {
        let position = ViewerPosition(id)
        let viewer = UIHostingController(rootView: ViewerView(model: model, position: position).environment(app).environment(app.preferences))
        viewer.modalPresentationStyle = .fullScreen
        viewer.view.backgroundColor = .black
        let options = UIViewController.Transition.ZoomOptions()
        options.interactiveDismissShouldBegin = { context in !position.isZoomed && context.willBegin }
        viewer.preferredTransition = .zoom(options: options) { [weak self] _ in
            guard let self, let path = source.indexPath(for: position.id) else { return nil }
            if !collection.indexPathsForVisibleItems.contains(path) {
                collection.scrollToItem(at: path, at: .centeredVertically, animated: false)
                collection.layoutIfNeeded()
            }
            return collection.cellForItem(at: path)
        }
        present(viewer, animated: true)
    }

    func collectionView(_ view: UICollectionView, contextMenuConfigurationForItemsAt paths: [IndexPath], point: CGPoint) -> UIContextMenuConfiguration? {
        guard !view.isEditing, let path = paths.first, let id = source.itemIdentifier(for: path), let row = shown[id] else { return nil }
        return UIContextMenuConfiguration(identifier: nil) {
            let preview = UIHostingController(rootView: GridPreview(assetID: row.assetID))
            preview.preferredContentSize = CGSize(width: 340, height: 420)
            return preview
        } actionProvider: { [model] _ in
            var actions: [UIAction] = []
            if row.isStaged {
                actions.append(UIAction(title: String(localized: "Take off the delete list"), image: UIImage(systemName: "arrow.uturn.backward")) { _ in model.unstage([id]) })
            } else if !row.isProtected {
                actions.append(UIAction(title: String(localized: "Add to the delete list"), image: UIImage(systemName: "trash"), attributes: .destructive) { _ in model.stage([id]) })
            }
            if !row.isKept { actions.append(UIAction(title: String(localized: "Keep"), image: UIImage(systemName: "checkmark")) { _ in model.keep([id]) }) }
            actions.append(UIAction(title: String(localized: "Share"), image: UIImage(systemName: "square.and.arrow.up")) { _ in model.sharing = SharedItems(assetIDs: [row.assetID]) })
            actions.append(UIAction(title: String(localized: "Select"), image: UIImage(systemName: "checkmark.circle")) { _ in
                model.isSelecting = true
                model.selection = [id]
            })
            return UIMenu(children: actions)
        }
    }

    func collectionView(_ view: UICollectionView, willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration, animator: any UIContextMenuInteractionCommitAnimating) {
        guard let preview = animator.previewViewController as? UIHostingController<GridPreview>,
              let row = shown.values.first(where: { $0.assetID == preview.rootView.assetID }) else { return }
        animator.addCompletion { [weak self] in self?.open(row.id) }
    }
}

struct GridPreview: View {
    let assetID: String
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color.black
            if let image { Image(uiImage: image).resizable().scaledToFit() }
        }
        .task {
            for await result in ImageLoader.images(assetID: assetID, pixels: CGSize(width: 1200, height: 1200), fill: false, allowDownload: false) { image = result.image }
        }
    }
}

/// A picture with its small marks. Plain layers, so fast scrolling stays cheap.
private final class GridCell: UICollectionViewCell {
    private let picture = UIImageView()
    private let shade = UIView()
    private let duration = UILabel()
    private let badge = UIImageView()
    private let tick = UIImageView()
    private var task: Task<Void, Never>?
    private var key = ""

    override init(frame: CGRect) {
        super.init(frame: frame)
        contentView.clipsToBounds = true
        contentView.backgroundColor = .secondarySystemFill
        picture.contentMode = .scaleAspectFill
        picture.clipsToBounds = true
        shade.backgroundColor = UIColor.black.withAlphaComponent(0.45)
        duration.font = .systemFont(ofSize: 12, weight: .semibold)
        duration.textColor = .white
        for view in [duration, badge, tick] as [UIView] {
            view.layer.shadowColor = UIColor.black.cgColor
            view.layer.shadowOpacity = 0.7
            view.layer.shadowRadius = 1.5
            view.layer.shadowOffset = .zero
        }
        badge.contentMode = .center
        for view in [picture, shade, duration, badge, tick] as [UIView] { contentView.addSubview(view) }
        isAccessibilityElement = true
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func layoutSubviews() {
        super.layoutSubviews()
        let bounds = contentView.bounds
        picture.frame = bounds
        shade.frame = bounds
        let text = duration.sizeThatFits(bounds.size)
        duration.frame = CGRect(x: bounds.maxX - text.width - 6, y: bounds.maxY - text.height - 4, width: text.width, height: text.height)
        duration.isHidden = bounds.width < 56
        badge.frame = CGRect(x: 4, y: bounds.maxY - 22, width: 20, height: 18)
        tick.frame = CGRect(x: bounds.maxX - 28, y: 5, width: 23, height: 23)
    }

    func show(_ row: BrowseRow, pixels: CGSize) {
        duration.text = row.isVideo ? Duration.milliseconds(row.durationMillis ?? 0).formatted(.time(pattern: .minuteSecond)) : nil
        let symbol = row.isStaged ? "trash.fill" : row.isProtected ? "lock.fill" : row.isKept ? "checkmark" : row.isFavorite ? "heart.fill" : nil
        badge.image = symbol.flatMap { UIImage(systemName: $0, withConfiguration: UIImage.SymbolConfiguration(pointSize: 12, weight: .bold)) }
        badge.tintColor = .white
        picture.alpha = row.isStaged ? 0.45 : 1
        let marks = [row.isStaged ? String(localized: "On the delete list") : nil, row.isKept ? String(localized: "Kept") : nil, row.isProtected ? String(localized: "Protected") : nil]
        accessibilityLabel = ([
            row.isVideo ? String(localized: "Video") : String(localized: "Photo"), row.date.formatted(date: .long, time: .omitted), row.sizeBytes?.sizeText,
        ] + marks).compactMap(\.self).joined(separator: ", ")
        setNeedsLayout()

        let new = "\(row.assetID)-\(Int(pixels.width))"
        guard new != key else { return }
        if !key.hasPrefix(row.assetID) { picture.image = nil }
        key = new
        task?.cancel()
        task = Task { [weak self] in
            for await result in ImageLoader.images(assetID: row.assetID, pixels: pixels, fill: true, allowDownload: false) {
                guard !Task.isCancelled else { return }
                self?.picture.image = result.image
            }
        }
    }

    override func prepareForReuse() {
        super.prepareForReuse()
        task?.cancel()
        key = ""
        picture.image = nil
    }

    override func updateConfiguration(using state: UICellConfigurationState) {
        super.updateConfiguration(using: state)
        shade.isHidden = !(state.isEditing && state.isSelected)
        tick.isHidden = !state.isEditing
        if state.isEditing {
            let palette = UIImage.SymbolConfiguration(paletteColors: state.isSelected ? [.white, UIColor(Color.brandFill)] : [.white])
            tick.image = UIImage(systemName: state.isSelected ? "checkmark.circle.fill" : "circle", withConfiguration: palette)
        }
        accessibilityTraits = state.isEditing && state.isSelected ? [.image, .button, .selected] : [.image, .button]
    }
}
