import Synchronization

private final class Pulse: Sendable {
    let beats = Atomic<Int>(0)
}

/// Runs `work` and stops waiting for it when it has not called its `beat` for `limit` ticks in a row. The system's
/// encoder can stall without ever answering, and one video must not hold up all the others. Time in which the whole
/// app is asleep does not count. When the caller is cancelled, this returns after the work has stopped.
func withPatience<T: Sendable>(
    _ limit: Int, tick: Duration = .seconds(1), orThrow stalled: any Error, _ work: @escaping @Sendable (_ beat: @escaping @Sendable () -> Void) async throws -> T
) async throws -> T {
    let pulse = Pulse()
    let task = Task { try await work { pulse.beats.add(1, ordering: .relaxed) } }
    let (results, answer) = AsyncStream<Result<T, any Error>>.makeStream()
    Task { answer.yield(await task.result) }
    let watch = Task {
        var last = -1, quiet = 0
        while (try? await Task.sleep(for: tick)) != nil {
            let now = pulse.beats.load(ordering: .relaxed)
            quiet = now == last ? quiet + 1 : 0
            last = now
            if quiet >= limit {
                answer.yield(.failure(stalled))
                return task.cancel()
            }
        }
    }
    defer { watch.cancel() }
    // In a task of its own, because a cancelled one would stop listening before the work has cleaned up.
    let first = Task { for await result in results { return result }; return Result<T, any Error>.failure(stalled) }
    return try await withTaskCancellationHandler { try await first.value.get() } onCancel: { task.cancel() }
}
