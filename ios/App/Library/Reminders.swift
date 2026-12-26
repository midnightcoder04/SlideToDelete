import BackgroundTasks
import SlideCore
import UserNotifications

/// Optional reminders. They only ever open a screen.
@Observable
final class Reminders: NSObject {
    private(set) var settings: ReminderSettings
    /// Switched off for the app in Settings.
    private(set) var isBlocked = false
    @ObservationIgnored private var state: ReminderState { didSet { Self.save(state, "reminders.state") } }
    @ObservationIgnored private let center = UNUserNotificationCenter.current()

    override init() {
        settings = Self.load("reminders.settings") ?? ReminderSettings()
        state = Self.load("reminders.state") ?? ReminderState()
        super.init()
        center.delegate = self
        // Needed to be told when one is dismissed.
        center.setNotificationCategories([UNNotificationCategory(identifier: "reminder", actions: [], intentIdentifiers: [], options: .customDismissAction)])
    }

    /// Asks for permission the first time something is turned on.
    func change(_ new: ReminderSettings) async {
        for kind in ReminderKind.allCases where new.isOn(kind) && !settings.isOn(kind) { state = ReminderPlanner.welcomed(kind, state) }
        settings = new
        Self.save(new, "reminders.settings")
        if new.isAnyOn { _ = try? await center.requestAuthorization(options: [.alert, .badge]) }
        await refresh()
    }

    /// Plans the coming weeks again. Also at every start, so they never run out while the app is used.
    func refresh() async {
        isBlocked = await center.notificationSettings().authorizationStatus == .denied
        state = ReminderPlanner.plan(settings, state, now: .now, calendar: .current)
        center.removePendingNotificationRequests(withIdentifiers: await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix("reminder.") })
        for (i, reminder) in state.planned.enumerated() {
            let when = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: reminder.date)
            await add("reminder.\(i)", content(reminder.kind, date: reminder.date), UNCalendarNotificationTrigger(dateMatching: when, repeats: false))
        }
    }

    /// iOS gives the app a moment now and then; low storage can only be noticed then.
    func checkStorage() async {
        guard settings.lowStorage, let free = DeviceStorage.read()?.free else { return }
        let result = ReminderPlanner.checkStorage(settings, state, free: free, now: .now)
        state = result.state
        if result.warns { await add("low", content(.lowStorage, date: .now, free: free), nil) }
    }

    private func add(_ id: String, _ content: UNNotificationContent, _ trigger: UNNotificationTrigger?) async {
        do { try await center.add(UNNotificationRequest(identifier: id, content: content, trigger: trigger)) } catch { print("Reminder not planned: \(error)") }
    }

    private func content(_ kind: ReminderKind, date: Date, free: Int64 = 0) -> UNNotificationContent {
        let content = UNMutableNotificationContent()
        content.categoryIdentifier = "reminder"
        content.threadIdentifier = "reminders"
        let route: Route
        switch kind {
        case .lowStorage:
            content.title = String(localized: "Storage is getting full")
            content.body = String(localized: "Only \(free.sizeText) free. Tap to see what can go.")
            route = .cleanup
        case .weekly:
            content.title = String(localized: "Two minutes of swiping?")
            content.body = String(localized: "A short round keeps your photos tidy.")
            route = .round
        case .monthly:
            let last = Calendar.decks.dateComponents([.year, .month], from: Calendar.decks.date(byAdding: .month, value: -1, to: date) ?? date)
            content.title = String(localized: "Review last month's photos")
            content.body = String(localized: "Swipe through them while you still remember what matters.")
            route = .deck(DeckID.month(year: last.year ?? 0, month: last.month ?? 1).key)
        }
        content.userInfo = ["kind": kind.rawValue, "url": route.url.absoluteString]
        return content
    }

    private func answered(_ kind: ReminderKind, url: String?, dismissed: Bool) async {
        if dismissed {
            state = ReminderPlanner.dismissed(kind, state, now: .now)
            await refresh()
        } else {
            state = ReminderPlanner.welcomed(kind, state)
            Router.shared.route = url.flatMap(URL.init).flatMap(Route.init)
        }
    }

    private static func load<T: Decodable>(_ key: String) -> T? {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) }
    }

    private static func save(_ value: some Encodable, _ key: String) { UserDefaults.standard.set(try? JSONEncoder().encode(value), forKey: key) }
}

extension Reminders: UNUserNotificationCenterDelegate {
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let info = response.notification.request.content.userInfo
        guard let kind = (info["kind"] as? String).flatMap(ReminderKind.init) else { return }
        await answered(kind, url: info["url"] as? String, dismissed: response.actionIdentifier == UNNotificationDismissActionIdentifier)
    }

    /// Someone who is using the app does not need to be reminded of it.
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions { [] }
}

/// A short look every few hours when iOS allows it: the free space, and the widgets' coming days.
enum BackgroundRefresh {
    private static var id: String { "\(Bundle.main.bundleIdentifier ?? "").refresh" }

    /// Must be called while the app launches.
    static func register(_ run: @escaping @MainActor () async -> Void) {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { task in
            nonisolated(unsafe) let task = task
            MainActor.assumeIsolated {
                schedule()
                let work = Task {
                    await run()
                    task.setTaskCompleted(success: !Task.isCancelled)
                }
                task.expirationHandler = { work.cancel() }
            }
        }
    }

    static func schedule() {
        let request = BGAppRefreshTaskRequest(identifier: id)
        request.earliestBeginDate = .now.addingTimeInterval(4 * 3600)
        Task { do { try await BGTaskScheduler.shared.submitTaskRequest(request) } catch { print("Refresh not planned: \(error)") } }
    }
}
