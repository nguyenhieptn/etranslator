import Expanda
import SwiftUI
import UIKit

// Vỏ SwiftUI: giao diện và logic nằm trong framework Kotlin "Expanda" (Compose Multiplatform + module shared).
@main
struct ExpandaApp: App {
    init() {
        LiveBridge.shared.live = LiveActivityController()
    }

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
