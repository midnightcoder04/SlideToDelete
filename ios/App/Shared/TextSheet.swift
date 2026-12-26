import SlideCore
import SwiftUI

/// The words in a picture, to save before it goes. Read on the device.
struct TextSheet: View {
    let assetID: String
    @State private var found: FoundText?
    @State private var failed = false
    @State private var copied: String?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                if let found {
                    if found.isEmpty { ContentUnavailableView("No text found", systemImage: "text.viewfinder") } else { list(found) }
                } else if failed {
                    ContentUnavailableView("Can't read this picture", systemImage: "exclamationmark.triangle", description: Text("The text reader is not available, or the picture is only in iCloud."))
                } else {
                    ProgressView("Reading")
                }
            }
            .navigationTitle("Text in this picture")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } }
                if let found, !found.lines.isEmpty {
                    ToolbarItem(placement: .primaryAction) { Button(copied == found.text ? "Copied" : "Copy all") { copy(found.text) }.accessibilityIdentifier("copyAll") }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .sensoryFeedback(.success, trigger: copied)
        .task { await read() }
    }

    private func list(_ found: FoundText) -> some View {
        List {
            if !found.codes.isEmpty { Section("Codes") { ForEach(found.codes, id: \.self) { part($0).font(.title3.monospaced()) } } }
            if !found.links.isEmpty { Section("Links") { ForEach(found.links, id: \.self) { part($0.absoluteString) } } }
            if !found.phoneNumbers.isEmpty { Section("Phone numbers") { ForEach(found.phoneNumbers, id: \.self) { part($0) } } }
            Section("All text") { Text(found.text).textSelection(.enabled) }
        }
    }

    private func part(_ text: String) -> some View {
        Button { copy(text) } label: {
            HStack {
                Text(text).foregroundStyle(.primary)
                Spacer()
                Image(systemName: copied == text ? "checkmark" : "doc.on.doc").contentTransition(.symbolEffect(.replace))
            }
        }
        .accessibilityHint("Copies it")
    }

    private func copy(_ text: String) {
        UIPasteboard.general.string = text
        withAnimation { copied = text }
    }

    private func read() async {
        var image: UIImage?
        for await result in ImageLoader.images(assetID: assetID, pixels: CGSize(width: 3000, height: 3000), fill: false, allowDownload: false) { image = result.image }
        guard let picture = image?.cgImage, let text = try? await FoundText.read(picture) else { return failed = true }
        found = text
    }
}
