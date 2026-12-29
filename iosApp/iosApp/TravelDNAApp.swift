import SwiftUI
import ComposeApp

@main
struct TravelDNAApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
                .onOpenURL { url in MainViewControllerKt.handleAuthUrl(url: url.absoluteString) }
        }
    }
}
