import XCTest

/** Uses the app as a person does, at the demo; pictures and verdicts go to a folder of the Mac. The tests run by name, each goes on where the last one left the phone. */
final class FirstTests: XCTestCase {
    let app = XCUIApplication()
    let dir = "/tmp/said"
    override func setUp() { continueAfterFailure = false }
    /** Safari may show the demo's link: no picture then. */
    var secret = false
    override func tearDown() { if (testRun?.failureCount ?? 0) > 0 && !secret { picture("red-" + (name.split(separator: " ").last.map(String.init) ?? "").replacingOccurrences(of: "]", with: "")) } }

    func picture(_ name: String) { try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "\(dir)/\(name).png")) }
    func note(_ line: String) {
        let at = URL(fileURLWithPath: "\(dir)/notes.txt"); let had = (try? String(contentsOf: at, encoding: .utf8)) ?? ""
        try? (had + line + "\n").write(to: at, atomically: true, encoding: .utf8)
    }
    func holding(_ text: String) -> XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch }
    func thing(_ id: String) -> XCUIElement { app.descendants(matching: .any).matching(identifier: id).firstMatch }
    func tap(_ what: XCUIElement, _ name: String, _ seconds: Double = 20) { XCTAssert(what.waitForExistence(timeout: seconds), "not there: \(name)"); what.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
    func rest(_ s: Double = 1.5) { Thread.sleep(forTimeInterval: s) }
    func open(_ language: String = "en", _ more: [String] = []) { app.launchArguments = ["-AppleLanguages", "(\(language))"] + more; app.launch() }
    /** The first room of the list. */
    func firstRoom() { let list = thing("rooms"); XCTAssert(list.waitForExistence(timeout: 30), "no rooms"); rest(3); list.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 120, dy: 44)).tap() }
    /** A finger from the left edge: the page before. */
    func swipeBack() { app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5))); rest() }

    func test1AddressIsTypedAndAnswered() {
        open(); XCTAssert(holding("Connect Savy").waitForExistence(timeout: 30)); picture("01-first")
        tap(thing("address"), "address"); app.typeText("nonsense"); picture("02-keyboard"); tap(thing("continue"), "continue")
        XCTAssert(holding("not an address").waitForExistence(timeout: 10)); picture("03-no-address")
        tap(thing("address"), "address"); app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 20) + "example.com\n")
        XCTAssert(holding("No Savy that knows this app").waitForExistence(timeout: 30)); picture("04-no-savy")
    }

    func test2SignsIn() {
        // Let in by the link the Mac opened: its cookie has to be there, and written down, before the app's window asks.
        secret = true; let safari = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari"); safari.activate()
        let inside = safari.webViews.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "Marcus Vega")).firstMatch.waitForExistence(timeout: 90)
        note("Safari stands in the demo: \(inside)"); rest(5); XCUIDevice.shared.press(.home); rest(15); safari.terminate(); rest(3); secret = false
        XCTAssert(inside, "the demo's link did not lead in")
        open(); tap(thing("address"), "address"); app.typeText("demo-cs.savy.im\n")
        // The system asks whether the app may use the site.
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard"); let go = system.buttons["Continue"]
        XCTAssert(go.waitForExistence(timeout: 60), "the system did not ask"); go.tap()
        let page = [app, XCUIApplication(bundleIdentifier: "com.apple.SafariViewService")]
        func press(_ words: [String], _ seconds: Double) {
            let end = Date().addingTimeInterval(seconds)
            while Date() < end {
                for p in page { for w in words { let b = p.webViews.buttons.matching(NSPredicate(format: "label CONTAINS %@", w)).firstMatch; if b.exists { b.tap(); return } } }
                rest(0.5)
            }
            picture("05-browser"); XCTFail("no button \(words)")
        }
        press(["Marcus Vega"], 120); picture("05-question"); press(["Připojit", "Connect"], 60)
        XCTAssert(thing("rooms").waitForExistence(timeout: 60), "not signed in"); rest(4); picture("06-rooms")
    }

    func test3WritesInARoom() {
        open(); let began = Date(); XCTAssert(thing("rooms").waitForExistence(timeout: 30)); note("cold start to the list: \(Int(Date().timeIntervalSince(began) * 1000)) ms after launch returned")
        firstRoom(); XCTAssert(thing("messages").waitForExistence(timeout: 20), "no messages"); rest(3); picture("07-room")
        thing("messages").swipeDown(); rest(); picture("08-older")
        let words = "From the iPhone \(Int(Date().timeIntervalSince1970) % 100000)"
        tap(thing("write"), "write"); rest(); picture("09-keyboard"); app.typeText(words); rest(0.5); picture("10-typed"); tap(thing("send"), "send")
        XCTAssert(holding(words).waitForExistence(timeout: 10), "what was sent does not stand there"); rest(2); picture("11-sent")
        app.typeText("x"); rest(0.5); app.typeText(XCUIKeyboardKey.delete.rawValue)
        holding(words).press(forDuration: 1.0); rest(); picture("12-sheet")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.06)).tap(); rest()
        swipeBack(); XCTAssert(thing("rooms").waitForExistence(timeout: 10), "the swipe did not lead back"); picture("13-swiped-back")
    }

    func test4TheOtherPages() {
        open(); XCTAssert(thing("rooms").waitForExistence(timeout: 30)); rest(3)
        tap(thing("new"), "new"); rest(3); picture("14-new"); swipeBack()
        tap(thing("search"), "search"); app.typeText("a"); rest(3); picture("15-search")
        app.terminate(); open(); XCTAssert(thing("rooms").waitForExistence(timeout: 30)); rest(2)
        tap(thing("ai-chats"), "ai-chats"); rest(4); picture("16-ai-chats"); tap(thing("ai-chat"), "ai-chat"); rest(4); picture("17-ai-chat"); swipeBack()
        tap(thing("ai-new"), "ai-new"); rest(3); picture("18-ai-new"); swipeBack(); swipeBack()
        tap(thing("companies"), "companies"); rest(2); picture("19-organizations")
    }

    func test5CzechDarkAndLarge() {
        XCUIDevice.shared.appearance = .dark
        open("cs", ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"]); XCTAssert(thing("rooms").waitForExistence(timeout: 30)); rest(3); picture("20-czech-large")
        firstRoom(); XCTAssert(thing("messages").waitForExistence(timeout: 20)); rest(3); picture("21-czech-large-room")
        XCUIDevice.shared.orientation = .landscapeLeft; rest(2); picture("22-sideways"); XCUIDevice.shared.orientation = .portrait; rest()
    }

    func test6SignsOut() {
        XCUIDevice.shared.appearance = .light; open(); tap(thing("companies"), "companies"); rest(); tap(holding("Sign out"), "Sign out"); rest(); picture("23-sign-out")
        let sure = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Sign out")); sure.element(boundBy: sure.count - 1).tap()
        XCTAssert(thing("address").waitForExistence(timeout: 20), "still signed in"); picture("24-signed-out")
    }
}
