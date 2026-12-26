import SwiftUI
import WidgetKit

struct OnThisDayEntry: TimelineEntry {
    enum Content {
        case photo(UIImage?, count: Int)
        case nothing
        /// The app has not looked that far ahead, or was never opened.
        case unknown
    }

    let date: Date
    let content: Content
}

struct OnThisDayProvider: TimelineProvider {
    func placeholder(in context: Context) -> OnThisDayEntry { OnThisDayEntry(date: .now, content: .photo(nil, count: 5)) }

    func getSnapshot(in context: Context, completion: @escaping (OnThisDayEntry) -> Void) {
        let entry = entry(.now, context.displaySize)
        if context.isPreview, case .photo = entry.content {} else if context.isPreview { return completion(placeholder(in: context)) }
        completion(entry)
    }

    /// Today and tomorrow. Pictures are heavy, so later days are read when they come.
    func getTimeline(in context: Context, completion: @escaping (Timeline<OnThisDayEntry>) -> Void) {
        let calendar = Calendar.current, today = calendar.startOfDay(for: .now)
        let tomorrow = calendar.date(byAdding: .day, value: 1, to: today) ?? .now.addingTimeInterval(86400)
        completion(Timeline(entries: [entry(.now, context.displaySize), entry(tomorrow, context.displaySize)], policy: .after(tomorrow.addingTimeInterval(3600))))
    }

    private func entry(_ date: Date, _ size: CGSize) -> OnThisDayEntry {
        guard let day = WidgetSnapshot.read()?.days.first(where: { Calendar.current.isDate($0.date, inSameDayAs: date) }) else { return OnThisDayEntry(date: date, content: .unknown) }
        guard day.count > 0 else { return OnThisDayEntry(date: date, content: .nothing) }
        let file = day.cover.flatMap { WidgetSnapshot.covers?.appending(path: $0) }
        let photo = file.flatMap { UIImage(contentsOfFile: $0.path(percentEncoded: false)) }
        return OnThisDayEntry(date: date, content: .photo(photo.map { cropped($0, to: size) }, count: day.count))
    }

    /// iOS refuses to show a widget with a picture that is too large. The limit depends on the device: about 500,000
    /// pixels on an iPad, for all sizes of widget.
    private func cropped(_ image: UIImage, to size: CGSize) -> UIImage {
        guard size.width > 0, size.height > 0, image.size.width > 0, image.size.height > 0 else { return image }
        let format = UIGraphicsImageRendererFormat()
        format.scale = min(3, (350_000 / (size.width * size.height)).squareRoot())
        format.opaque = true
        let fill = max(size.width / image.size.width, size.height / image.size.height)
        let drawn = CGSize(width: image.size.width * fill, height: image.size.height * fill)
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            image.draw(in: CGRect(x: (size.width - drawn.width) / 2, y: (size.height - drawn.height) / 2, width: drawn.width, height: drawn.height))
        }
    }
}

struct OnThisDayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "on-this-day", provider: OnThisDayProvider()) { OnThisDayView(entry: $0) }
            .configurationDisplayName("On this day")
            .description("A photo from this day in an earlier year, and how many are left to sort.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

struct OnThisDayView: View {
    let entry: OnThisDayEntry

    var body: some View {
        switch entry.content {
        case .photo(let image, let count):
            VStack(alignment: .leading, spacing: 1) {
                Spacer()
                Text("On this day").font(.headline)
                Text("\(count) from earlier years").font(.caption).opacity(0.9)
            }
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, alignment: .leading)
            .containerBackground(for: .widget) {
                ZStack {
                    Color.brandFill
                    if let image {
                        // The clear colour sets the size, so a wide photo cannot push the text out.
                        Color.clear.overlay { Image(uiImage: image).resizable().widgetAccentedRenderingMode(.fullColor).scaledToFill() }.clipped().privacySensitive()
                    }
                    LinearGradient(colors: [.clear, .black.opacity(0.65)], startPoint: .center, endPoint: .bottom)
                }
            }
            .accessibilityElement(children: .combine)
            .widgetURL(Route.deck("on_this_day").url)
        case .nothing: message("Nothing left from this day", "Tap for a quick round.", "checkmark.seal.fill").widgetURL(Route.round.url)
        case .unknown: message("On this day", "Open the app once to fill this in.", "calendar.badge.clock").widgetURL(Route.home.url)
        }
    }

    private func message(_ title: LocalizedStringResource, _ text: LocalizedStringResource, _ symbol: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Image(systemName: symbol).font(.title2).foregroundStyle(Color.accent).widgetAccentable()
            Spacer(minLength: 0)
            Text(title).font(.headline)
            Text(text).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .containerBackground(.background, for: .widget)
    }
}
