import ActivityKit
import SwiftUI
import WidgetKit

@main
struct ExpandaWidgets: WidgetBundle {
    var body: some Widget { TranslationLive() }
}

struct TranslationLive: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: TranslationAttributes.self) { ctx in
            HStack(spacing: 12) {
                StatusMark(link: ctx.state.link).frame(width: 14, height: 14)
                VStack(alignment: .leading, spacing: 2) {
                    Text(ctx.state.title).font(.headline).lineLimit(1)
                    HStack(spacing: 6) {
                        Text(ctx.state.status).lineLimit(1)
                        Elapsed(since: ctx.attributes.startedAt)
                    }.font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer(minLength: 8)
                StopButton(label: ctx.state.stopLabel)
            }
            .padding(16)
        } dynamicIsland: { ctx in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    StatusMark(link: ctx.state.link).frame(width: 14, height: 14).padding(.leading, 6).padding(.top, 8)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(ctx.state.title).font(.headline).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.trailing) { Elapsed(since: ctx.attributes.startedAt).font(.subheadline).padding(.top, 4) }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack {
                        Text(ctx.state.status).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                        Spacer()
                        StopButton(label: ctx.state.stopLabel)
                    }.padding(.horizontal, 6)
                }
            } compactLeading: {
                StatusMark(link: ctx.state.link).frame(width: 12, height: 12)
            } compactTrailing: {
                Elapsed(since: ctx.attributes.startedAt).font(.caption2).frame(maxWidth: 44)
            } minimal: {
                StatusMark(link: ctx.state.link).frame(width: 12, height: 12)
            }
        }
    }
}

struct Elapsed: View {
    let since: Date
    var body: some View {
        Text(since, style: .timer).monospacedDigit().multilineTextAlignment(.trailing)
    }
}

struct StopButton: View {
    let label: String
    var body: some View {
        Button(intent: StopTranslationIntent()) { Text(label).font(.subheadline.weight(.semibold)) }
            .buttonStyle(.borderedProminent).buttonBorderShape(.capsule).tint(.primary)
            .foregroundStyle(Color(uiColor: .systemBackground))
    }
}

/// Như StatusMark của app: phân biệt bằng HÌNH trước, màu sau.
struct StatusMark: View {
    let link: String
    var body: some View {
        switch link {
        case "ready": Image(systemName: "circle.fill").resizable().foregroundStyle(.green)
        case "lost": Image(systemName: "xmark").resizable().foregroundStyle(.red)
        default: Image(systemName: "circle.dotted").resizable().foregroundStyle(.orange)
        }
    }
}
