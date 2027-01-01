import Sample
import SwiftUI

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { MainKt.MainViewController() }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

@main
struct WeftApp: App {
    var body: some Scene { WindowGroup { ComposeView().ignoresSafeArea().onOpenURL { MainKt.openPreview(link: $0.absoluteString) } } }
}
