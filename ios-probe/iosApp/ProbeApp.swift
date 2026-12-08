import Probe
import SwiftUI
import UIKit

// Vỏ SwiftUI: toàn bộ giao diện và logic nằm trong framework Kotlin "Probe" (Compose Multiplatform).
@main
struct ProbeApp: App {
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
