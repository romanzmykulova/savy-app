import XCTest

/** Uses the app as a person does; pictures and verdicts go to a folder of the Mac. */
final class FirstTests: XCTestCase {
    let app = XCUIApplication()
    let dir = "/tmp/said/ios"
    override func setUp() { continueAfterFailure = false }

    func picture(_ name: String) { try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "\(dir)/\(name).png")) }
    func holding(_ text: String) -> XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch }
    func thing(_ id: String) -> XCUIElement { app.descendants(matching: .any).matching(identifier: id).firstMatch }

    func test1AddressIsTypedAndAnswered() {
        app.launchArguments = ["-AppleLanguages", "(en)"]; app.launch()
        XCTAssert(holding("Add your company").waitForExistence(timeout: 30)); picture("01-first")
        thing("address").tap(); app.typeText("nonsense"); picture("02-keyboard"); thing("continue").tap()
        XCTAssert(holding("not an address").waitForExistence(timeout: 10)); picture("03-no-address")
        thing("address").tap(); app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 20) + "naukazku.cz\n")
        XCTAssert(holding("No CRM that knows this app").waitForExistence(timeout: 30)); picture("04-not-for-app")
    }

    func test2CzechAndDark() {
        XCUIDevice.shared.appearance = .dark
        app.launchArguments = ["-AppleLanguages", "(cs)"]; app.launch()
        XCTAssert(holding("Přidejte svou firmu").waitForExistence(timeout: 30)); picture("05-czech-dark")
    }
}
