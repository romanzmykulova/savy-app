import Savy
import SwiftUI

@main struct SavyMain: App {
    var body: some Scene { WindowGroup { Whole().ignoresSafeArea() } }
}

struct Whole: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { MainViewControllerKt.MainViewController() }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
