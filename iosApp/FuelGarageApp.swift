import SwiftUI
import shared

private struct SharedScreen: UIViewControllerRepresentable {
    let onThemeModeChanged: (String) -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(onThemeModeChanged: onThemeModeChanged)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

@main
struct FuelGarageApp: App {
    @State private var themeOverride: ColorScheme?

    var body: some Scene {
        WindowGroup {
            SharedScreen { mode in
                DispatchQueue.main.async {
                    switch mode {
                    case "DARK": themeOverride = .dark
                    case "LIGHT": themeOverride = .light
                    default: themeOverride = nil
                    }
                }
            }
            .ignoresSafeArea()
            .preferredColorScheme(themeOverride)
        }
    }
}
