import Shared
import SwiftUI

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { MainKt.MainViewController() }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

@main
struct StarterApp: App {
    var body: some Scene { WindowGroup { ComposeView().ignoresSafeArea() } }
}
