import SwiftUI
import shared

private struct SharedScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

@main
struct FuelGarageApp: App {
    var body: some Scene {
        WindowGroup { SharedScreen() }
    }
}
