import Foundation

public enum DeckSort: String, CaseIterable, Sendable { case standard, date, name, size, left }

/// The months of one year that are shown, or of every year when `year` is nil. `done` and `total` count hidden ones too.
public struct MonthGroup: Equatable, Sendable, Identifiable {
    public let year: Int?
    public let months: [DeckEntry]
    public let done: Int
    public let total: Int

    public var id: Int { year ?? 0 }
}

/// What the Swipe tab lists after searching, hiding and sorting.
public struct ArrangedDecks: Equatable, Sendable {
    public let onThisDay: DeckEntry?
    public let builtIns: [DeckEntry]
    public let saved: [DeckEntry]
    public let albums: [DeckEntry]
    public let months: [MonthGroup]
    /// Months with nothing left to sort, out of `monthsTotal`; hidden ones count too.
    public let monthsDone: Int
    public let monthsTotal: Int

    public var isEmpty: Bool { onThisDay == nil && builtIns.isEmpty && saved.isEmpty && albums.isEmpty && months.isEmpty }
}

public enum DeckArranger {
    /// `title` gives the name a deck is shown with: searching and sorting by name use it.
    public static func arrange(_ shelf: DeckShelf, query: String = "", sort: DeckSort = .standard, hideFinished: Bool = false, title: (DeckEntry) -> String) -> ArrangedDecks {
        let words = fold(query).split(whereSeparator: \.isWhitespace)
        func isShown(_ deck: DeckEntry) -> Bool {
            if hideFinished, deck.isFinished { return false }
            if words.isEmpty { return true }
            let name = fold(title(deck))
            return words.allSatisfy { name.contains($0) }
        }
        let months = sorted(shelf.months.filter(isShown), by: sort, title: title)
        var groups: [MonthGroup] = []
        if sort == .standard || sort == .date {
            let everything = Dictionary(grouping: shelf.months, by: year)
            let shown = Dictionary(grouping: months, by: year)
            groups = shown.keys.sorted(by: >).map { key in
                let whole = everything[key] ?? []
                return MonthGroup(year: key, months: shown[key] ?? [], done: whole.count(where: \.isFinished), total: whole.count)
            }
        } else if !months.isEmpty {
            groups = [MonthGroup(year: nil, months: months, done: shelf.months.count(where: \.isFinished), total: shelf.months.count)]
        }
        return ArrangedDecks(
            onThisDay: shelf.onThisDay.flatMap { isShown($0) ? $0 : nil },
            builtIns: shelf.builtIns.filter(isShown),
            saved: shelf.saved.filter(isShown),
            albums: sorted(shelf.albums.filter(isShown), by: sort, title: title),
            months: groups,
            monthsDone: shelf.months.count(where: \.isFinished),
            monthsTotal: shelf.months.count
        )
    }

    /// "Surprise me": any month or album that still has something to sort.
    public static func surprise(_ shelf: DeckShelf, using generator: inout some RandomNumberGenerator) -> DeckEntry? {
        (shelf.months + shelf.albums).filter { !$0.isFinished }.randomElement(using: &generator)
    }

    private static func year(_ deck: DeckEntry) -> Int {
        if case .month(let year, _) = deck.id { year } else { 0 }
    }

    private static func sorted(_ decks: [DeckEntry], by sort: DeckSort, title: (DeckEntry) -> String) -> [DeckEntry] {
        switch sort {
        case .standard: decks
        case .date: decks.sorted { $0.newestMillis > $1.newestMillis }
        case .name: decks.map { ($0, title($0)) }.sorted { $0.1.localizedStandardCompare($1.1) == .orderedAscending }.map(\.0)
        case .size: decks.sorted { $0.totalBytes > $1.totalBytes }
        case .left: decks.sorted { $0.undecidedCount > $1.undecidedCount }
        }
    }

    /// Lower case without accents, so "cafe" finds "Café".
    private static func fold(_ text: String) -> String {
        text.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil)
    }
}
