import ActivityKit
import AppIntents
import Foundation

// Dùng chung cho app và phần mở rộng widget (Live Activity trên màn hình khóa và Dynamic Island).
struct TranslationAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var title: String      // "Nghe: Trung → Việt"
        var status: String     // "sẵn sàng"
        var link: String       // ready | connecting | lost
        var stopLabel: String
    }
    var startedAt: Date
}

extension Notification.Name {
    static let expandaStop = Notification.Name("expanda.stop")
}

/// Nút Dừng: LiveActivityIntent chạy trong tiến trình của app (app đang chạy ngầm nhờ UIBackgroundModes audio).
struct StopTranslationIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Stop translating"
    static let isDiscoverable = false

    @MainActor
    func perform() async throws -> some IntentResult {
        NotificationCenter.default.post(name: .expandaStop, object: nil)
        return .result()
    }
}
