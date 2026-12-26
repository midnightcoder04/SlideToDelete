struct PhotoSignature: Sendable {
    let id: Int64
    let hash: UInt64
    let millis: Int64
}

/// Groups near-identical photos taken close together. Tuned to avoid false matches rather than to find every one:
/// two photos link only within a few minutes and a small hash distance, and a photo must be close to every member of
/// the group it joins, so slow drift cannot chain unrelated shots together.
struct SimilarityClusterer {
    var burstWindow: Int64 = 10_000
    var burstDistance = 10
    var window: Int64 = 5 * 60_000
    var distance = 6
    var groupDistance = 12

    private struct Group {
        var members: [PhotoSignature]
        /// Long runs of the same picture have few different hashes, so checking those is enough.
        var hashes: Set<UInt64>
    }

    /// Groups of two or more ids, in time order.
    func cluster(_ photos: [PhotoSignature]) -> [[Int64]] {
        var open: [Group] = [], closed: [Group] = []
        for photo in photos.sorted(by: { ($0.millis, $0.id) < ($1.millis, $1.id) }) {
            // A group whose newest member is out of reach can never grow again.
            open.removeAll { group in
                guard photo.millis - group.members.last!.millis > window else { return false }
                if group.members.count > 1 { closed.append(group) }
                return true
            }
            var best: Int?, bestDistance = Int.max
            for (i, group) in open.enumerated() {
                guard group.hashes.allSatisfy({ ImageSignals.distance($0, photo.hash) <= groupDistance }) else { continue }
                // Newest first; nothing older than the window can link.
                for member in group.members.reversed() {
                    if photo.millis - member.millis > window { break }
                    if let d = link(member, photo), d < bestDistance {
                        best = i
                        bestDistance = d
                        if d == 0 { break }
                    }
                }
            }
            if let best {
                open[best].members.append(photo)
                open[best].hashes.insert(photo.hash)
            } else {
                open.append(Group(members: [photo], hashes: [photo.hash]))
            }
        }
        return (closed + open.filter { $0.members.count > 1 }).map(\.members)
            .sorted { ($0[0].millis, $0[0].id) < ($1[0].millis, $1[0].id) }.map { $0.map(\.id) }
    }

    func link(_ a: PhotoSignature, _ b: PhotoSignature) -> Int? {
        let apart = abs(a.millis - b.millis), d = ImageSignals.distance(a.hash, b.hash)
        return apart <= window && d <= (apart <= burstWindow ? burstDistance : distance) ? d : nil
    }
}
