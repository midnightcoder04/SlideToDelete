import BackgroundTasks

/// Lets work the user started go on after they leave the app. iOS shows its progress on the Lock Screen and in the
/// Dynamic Island, with a button to stop it. Where iOS refuses, the work simply runs while the app is open.
final class BackgroundWork {
    private let title: String
    private let expired: () -> Void
    private var task: BGContinuedProcessingTask?
    private var isOver = false
    private var fraction = 0.0
    private var subtitle = ""

    init(_ title: String, expired: @escaping () -> Void) {
        self.title = title
        self.expired = expired
        let id = "\(Bundle.main.bundleIdentifier ?? "").work.\(UUID().uuidString)"
        BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { [weak self] task in
            nonisolated(unsafe) let task = task
            MainActor.assumeIsolated {
                guard let self, let task = task as? BGContinuedProcessingTask, !self.isOver else { return task.setTaskCompleted(success: true) }
                task.expirationHandler = { [weak self] in Task { @MainActor in self?.expired() } }
                self.task = task
                self.show()
            }
        }
        let request = BGContinuedProcessingTaskRequest(identifier: id, title: title, subtitle: String(localized: "Starting"))
        request.strategy = .fail
        Task { do { try await BGTaskScheduler.shared.submitTaskRequest(request) } catch { print("No background time: \(error)") } }
    }

    func update(_ fraction: Double, _ subtitle: String) {
        self.fraction = max(self.fraction, min(1, fraction))
        self.subtitle = subtitle
        show()
    }

    private func show() {
        guard let task else { return }
        task.progress.totalUnitCount = 1000
        task.progress.completedUnitCount = Int64(fraction * 1000)
        if task.subtitle != subtitle { task.updateTitle(title, subtitle: subtitle) }
    }

    func end() {
        isOver = true
        task?.setTaskCompleted(success: true)
        task = nil
    }
}
