import ActivityKit
import Expanda
import Foundation
import UIKit

/// Phần Swift của `LiveStatus` (LiveBridge.kt): tương đương thanh thông báo "đang dịch" của Android.
final class LiveActivityController: NSObject, LiveStatus {
    private var activity: Activity<TranslationAttributes>?
    /// Các cập nhật chạy lần lượt, để trạng thái mới không bị trạng thái cũ ghi đè.
    private var queue: Task<Void, Never>?

    override init() {
        super.init()
        // App bị tắt đột ngột lần trước: gỡ các Live Activity còn sót.
        let old = Activity<TranslationAttributes>.activities
        queue = Task { for a in old { await a.end(nil, dismissalPolicy: .immediate) } }
        NotificationCenter.default.addObserver(forName: .expandaStop, object: nil, queue: .main) { _ in
            LiveBridge.shared.stop()
        }
        NotificationCenter.default.addObserver(forName: UIApplication.willTerminateNotification, object: nil, queue: .main) { _ in
            // Vuốt app khỏi danh sách đa nhiệm = dừng dịch: gỡ luôn khỏi màn hình khóa.
            let done = DispatchSemaphore(value: 0)
            Task.detached {
                for a in Activity<TranslationAttributes>.activities { await a.end(nil, dismissalPolicy: .immediate) }
                done.signal()
            }
            _ = done.wait(timeout: .now() + 2)
        }
    }

    func show(title: String, status: String, link: String, stopLabel: String) {
        let content = ActivityContent(
            state: TranslationAttributes.ContentState(title: title, status: status, link: link, stopLabel: stopLabel), staleDate: nil)
        if let a = activity, a.activityState == .active || a.activityState == .stale {
            enqueue { await a.update(content) }
        } else if ActivityAuthorizationInfo().areActivitiesEnabled {
            // Chỉ tạo được khi app đang mở trên màn hình; bấm chạy luôn là lúc đó.
            activity = try? Activity.request(attributes: TranslationAttributes(startedAt: .now), content: content)
        }
    }

    func end() {
        guard let a = activity else { return }
        activity = nil
        enqueue { await a.end(nil, dismissalPolicy: .immediate) }
    }

    private func enqueue(_ work: @escaping () async -> Void) {
        let before = queue
        queue = Task { await before?.value; await work() }
    }
}
