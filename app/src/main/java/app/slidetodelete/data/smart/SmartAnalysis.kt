package app.slidetodelete.data.smart

import app.slidetodelete.data.analysis.DuplicateEligibility
import app.slidetodelete.data.analysis.DuplicateGrouper
import app.slidetodelete.data.analysis.HashEntry
import app.slidetodelete.data.analysis.HashSource
import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.data.categories.CategoryThreshold
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.compress.OutputNaming
import app.slidetodelete.data.db.MotionState
import app.slidetodelete.data.db.SmartRow
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.media.MediaType
import java.time.Instant
import java.time.ZoneId

/** Pure computations behind the cleanup hub, over rows from `SmartQueries.rows`. */
object SmartAnalysis {
    /** Result size of the large and long video lists. */
    const val TOP_N = 50
    const val LARGE_VIDEO_MIN_BYTES = 50_000_000L
    const val LONG_VIDEO_MIN_MILLIS = 60_000L

    /** Photos darker than this are left out of the blurry ranking: darkness, not blur, explains their low score. */
    private const val BLUR_MIN_LUMINANCE = 20.0

    fun compute(rows: List<SmartRow>, clusterer: SimilarityClusterer = SimilarityClusterer()): SmartSnapshot {
        val live = rows.filter { !it.isStaged }
        val byId = live.associateBy { it.media.id }
        fun item(row: SmartRow) = SmartItem(row.media.toModel(), row.isKept, row.isProtected)

        val hashEntries = live.map {
            HashEntry(it.media.id, it.media.sizeBytes, it.partialHash, it.fullHash, it.hashFailed, it.hashSource ?: HashSource.NONE)
        }
        val duplicates = DuplicateGrouper.groups(hashEntries).map { ids ->
            val members = ids.map { item(byId.getValue(it)) }
            // The rules pick the keeper, among the protected copies when there are any; copies the user kept or that
            // are protected are additionally never pre-selected. A group whose copies are all protected (or kept)
            // offers nothing and is dropped below.
            val keeperPool = members.filter { it.isProtected }.ifEmpty { members }
            val keeper = KeeperRules.chooseKeeper(
                keeperPool.map {
                    KeeperCandidate(it.id, it.item.relativePath, it.item.displayName, it.item.dateAddedSeconds, it.item.effectiveDateMillis)
                },
            )
            DuplicateGroup(byId.getValue(ids.first()).fullHash!!, members, keeper)
        }.filter { it.removable().isNotEmpty() }

        val photos = live.filter { it.isPhoto }
        val similar = similarGroups(photos, clusterer)

        // Lists offer items for removal: kept and protected items never appear in them.
        val listable = live.filter { !it.isKept && !it.isProtected }
        val bySharpness = listable.filter {
            it.isPhoto && it.visualState == VisualState.DONE && it.sharpness != null && (it.luminance ?: 0.0) >= BLUR_MIN_LUMINANCE
        }.map { ScoredItem(item(it), it.sharpness!!) }.sortedWith(compareBy<ScoredItem> { it.score }.thenBy { it.item.id })
        val byLuminance = listable.filter { it.isPhoto && it.visualState == VisualState.DONE && it.luminance != null }
            .map { ScoredItem(item(it), it.luminance!!, it.sharpness) }.sortedWith(compareBy<ScoredItem> { it.score }.thenBy { it.item.id })

        val oldestFirst = compareBy<SmartItem> { it.item.effectiveDateMillis }.thenBy { it.id }
        val screenshots = listable.filter { it.isScreenshot }.map(::item).sortedWith(oldestFirst)
        val recordings = listable.filter { it.isRecording }.map(::item).sortedWith(oldestFirst)

        val chat = listable.mapNotNull { r ->
            ChatMediaClassifier.classify(r.media.relativePath, r.media.mimeType, r.media.mediaType == MediaType.VIDEO)
                ?.let { ChatItem(item(r), it) }
        }.sortedWith(compareByDescending<ChatItem> { it.item.item.sizeBytes }.thenBy { it.item.id })

        val videos = listable.filter { it.media.mediaType == MediaType.VIDEO }
        val largeVideos = videos.filter { it.media.sizeBytes >= LARGE_VIDEO_MIN_BYTES }
            .sortedWith(compareByDescending<SmartRow> { it.media.sizeBytes }.thenBy { it.media.id })
            .take(TOP_N).map(::item)
        val longVideos = videos.filter { (it.media.durationMillis ?: 0L) >= LONG_VIDEO_MIN_MILLIS }
            .sortedWith(compareByDescending<SmartRow> { it.media.durationMillis ?: 0L }.thenBy { it.media.id })
            .take(TOP_N).map(::item)

        // Motion photos: protected ones are never offered (the original is replaced), and neither is one whose still
        // is already in the library (its original was kept).
        val stills = rows.mapNotNullTo(HashSet()) { OutputNaming.copyKey(it.media.relativePath, it.media.displayName, OutputNaming.STILL_SUFFIX) }
        val motion = live.filter { !it.isProtected && it.motionState == MotionState.CONVERTIBLE && (it.motionVideoBytes ?: 0L) > 0L }
            .filter { OutputNaming.originalKey(it.media.relativePath, it.media.displayName) !in stills }
        val motionPhotos = motion.map { ScoredItem(item(it), it.motionVideoBytes!!.toDouble()) }
            .sortedWith(compareByDescending<ScoredItem> { it.score }.thenBy { it.item.id })

        // Categories: only photos, only the listable ones, most confident first.
        val categories = CategoryRegistry.shown.associateWith { category ->
            listable.filter { it.isPhoto && it.category == category.key && it.categoryScore != null }
                .map { ScoredItem(item(it), it.categoryScore!!) }
                .sortedWith(compareByDescending<ScoredItem> { it.score }.thenByDescending { it.item.item.effectiveDateMillis }.thenBy { it.item.id })
        }

        return SmartSnapshot(
            photoCount = photos.size,
            photosAnalyzed = photos.count(::isAnalysed),
            duplicates = duplicates,
            duplicatesUnverifiable = DuplicateEligibility.unverifiable(hashEntries).size,
            similar = similar,
            bySharpness = bySharpness,
            byLuminance = byLuminance,
            screenshots = screenshots,
            recordings = recordings,
            chat = chat,
            largeVideos = largeVideos,
            longVideos = longVideos,
            motionPhotos = motionPhotos,
            motionUnsupported = live.count { !it.isProtected && it.motionState == MotionState.UNSUPPORTED },
            categories = categories,
            photosCategorised = photos.count { it.isCategorised },
            itemCount = rows.size,
            duplicatesPending = DuplicateGrouper.needingPartial(hashEntries).isNotEmpty() || DuplicateGrouper.needingFull(hashEntries).isNotEmpty(),
            photosUnreadable = photos.count { it.visualState == VisualState.FAILED },
            photosSpared = photos.count { it.isKept || it.isProtected },
        )
    }

    /** Groups of near-identical photos among [photos] (not staged), each with its sharpest shot as the best. */
    private fun similarGroups(photos: List<SmartRow>, clusterer: SimilarityClusterer): List<SimilarGroup> {
        val byId = photos.filter { it.visualState == VisualState.DONE }.associateBy { it.media.id }
        return clusterer.cluster(
            byId.values.mapNotNull { r -> r.dhash?.let { PhotoSignature(r.media.id, it, r.media.toModel().effectiveDateMillis) } },
        ).map { ids ->
            val rows = ids.map(byId::getValue)
            val members = rows.map { SmartItem(it.media.toModel(), it.isKept, it.isProtected) }
            val best = KeeperRules.chooseBest(members.zip(rows) { m, r -> QualityCandidate(m.id, r.sharpness, pixels(m)) })
            SimilarGroup(ids.first(), members, best, rows.associate { it.media.id to it.sharpness })
        }
    }

    private fun isAnalysed(row: SmartRow) = row.visualState != null && row.visualState != VisualState.PENDING

    /** Home's line about similar photos, from the rows of `SmartQueries.photoRows`: the same groups as the full snapshot. */
    fun similarSummary(rows: List<SmartRow>, clusterer: SimilarityClusterer = SimilarityClusterer()): SimilarSummary {
        val photos = rows.filter { it.isPhoto && !it.isStaged }
        val groups = similarGroups(photos, clusterer).filter { it.allButBest().isNotEmpty() }
        val extras = groups.flatMap { it.allButBest() }
        return SimilarSummary(
            groups = groups.size,
            count = extras.size,
            bytes = extras.sumOf { it.item.sizeBytes },
            coverUri = groups.lastOrNull()?.let { g -> g.items.first { it.id == g.bestId }.item.uri },
            complete = photos.all(::isAnalysed),
            photoCount = photos.size,
        )
    }

    /** Photos of [category] scoring at least the threshold of slider [position] (see [CategoryThreshold]). */
    fun category(snapshot: SmartSnapshot, category: PhotoCategory, position: Float): List<ScoredItem> {
        val threshold = CategoryThreshold.threshold(category, position).toDouble()
        return snapshot.categories[category].orEmpty().takeWhile { it.score >= threshold }
    }

    /** Hub summary of one category at its default threshold. */
    fun categorySummary(snapshot: SmartSnapshot, category: PhotoCategory): CardSummary {
        val items = category(snapshot, category, CategoryThreshold.defaultPosition(category))
        return CardSummary(items.size, items.sumOf { it.item.item.sizeBytes })
    }

    fun blurry(snapshot: SmartSnapshot, sensitivity: Float): List<ScoredItem> {
        val threshold = Sensitivity.blurThreshold(sensitivity)
        return snapshot.bySharpness.takeWhile { it.score < threshold }
    }

    /** Dark and nearly featureless photos (see [Sensitivity.darkMaxDetail]), darkest first. */
    fun dark(snapshot: SmartSnapshot, sensitivity: Float): List<ScoredItem> {
        val threshold = Sensitivity.darkThreshold(sensitivity)
        val maxDetail = Sensitivity.darkMaxDetail(sensitivity)
        return snapshot.byLuminance.takeWhile { it.score < threshold }.filter { (it.detail ?: 0.0) < maxDetail }
    }

    fun olderThan(items: List<SmartItem>, preset: AgePreset, now: Instant, zone: ZoneId): List<SmartItem> {
        val cutoff = preset.cutoffMillis(now, zone)
        return items.filter { it.item.effectiveDateMillis < cutoff }
    }

    /** Hub summary of [card] at its default settings; null for non-media cards and for [SmartCard.CATEGORY]. */
    fun summary(card: SmartCard, snapshot: SmartSnapshot, now: Instant, zone: ZoneId): CardSummary? {
        fun of(items: List<SmartItem>) = CardSummary(items.size, items.sumOf { it.item.sizeBytes })
        return when (card) {
            SmartCard.DUPLICATES -> CardSummary(
                snapshot.duplicates.sumOf { it.removable().size },
                snapshot.duplicates.sumOf { it.reclaimable() },
            )
            SmartCard.SIMILAR -> of(snapshot.similar.flatMap { it.allButBest() })
            SmartCard.BLURRY -> of(blurry(snapshot, Sensitivity.DEFAULT_BLUR).map { it.item })
            SmartCard.DARK -> of(dark(snapshot, Sensitivity.DEFAULT_DARK).map { it.item })
            SmartCard.SCREENSHOTS -> of(olderThan(snapshot.screenshots, AgePreset.DAYS_30, now, zone))
            SmartCard.SCREEN_RECORDINGS -> of(olderThan(snapshot.recordings, AgePreset.DAYS_30, now, zone))
            SmartCard.CHAT_MEDIA -> of(snapshot.chat.map { it.item })
            SmartCard.LARGE_VIDEOS -> of(snapshot.largeVideos)
            SmartCard.LONG_VIDEOS -> of(snapshot.longVideos)
            // What converting saves is the clips, not the photos.
            SmartCard.MOTION_PHOTOS -> CardSummary(snapshot.motionPhotos.size, snapshot.motionPhotos.sumOf { it.score.toLong() })
            // Each category has its own summary (categorySummary); non-media cards have their own scans.
            SmartCard.DOWNLOADS, SmartCard.EMPTY_FOLDERS, SmartCard.DUPLICATE_FILES, SmartCard.CATEGORY -> null
        }
    }

    private fun pixels(item: SmartItem): Long = (item.item.width ?: 0).toLong() * (item.item.height ?: 0).toLong()
}
