@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package im.savy.app.ui

import im.savy.app.Phone
import im.savy.app.Savy
import im.savy.app.store.Folder
import im.savy.app.store.Vault
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.io.files.Path
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIDevice
import platform.darwin.NSObject

/** The app of this process. */
internal val savy: Savy by lazy {
    Savy(IosPhone, Dispatchers.Default).also { savy ->
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, null) { savy.seen(true) }
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, null) { savy.seen(false) }
    }
}

/** A page of a CRM handed its address over (`onOpenURL`). */
fun opened(link: String) = savy.came(link)

/** A class: the iPhone's compiler makes no singleton of an Apple object. */
private class OverTheApp : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
    override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor = UIApplication.sharedApplication.keyWindow
}

private object IosPhone : Phone {
    override val vault = KeychainVault
    override val files = Folder(Path(NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String, "savy"))
    override val name: String get() = UIDevice.currentDevice.name
    private val over = OverTheApp()
    private var going: ASWebAuthenticationSession? = null
    /** The simulator's sign-in window has no cookie of Safari's: the way into the demo comes with the trial. Never in an app that is given out. */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private val gate = if (Platform.isDebugBinary) (NSProcessInfo.processInfo.environment["SAVY_DEMO_ACCESS"] as? String).orEmpty() else ""
    /** By way of the sign-in page: the page that connects sends one on before the demo has seen its key. */
    private fun letIn(url: String): String = if (gate.isEmpty()) url else url.split('/').take(3).joinToString("/") + "/sign-in/?demo_access=$gate&redirect_to=" +
        url.encodeToByteArray().joinToString("") { b -> val c = b.toInt().toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.~") "$c" else "%" + (b.toInt() and 0xff).toString(16).uppercase().padStart(2, '0') }

    override fun browse(url: String): Boolean {
        val session = ASWebAuthenticationSession(NSURL(string = letIn(url)), "im.savy.app") { back, _ -> going = null; back?.absoluteString?.let(savy::came) ?: savy.calm() }
        session.presentationContextProvider = over
        going = session
        return session.start()
    }
}

/** The iPhone's keychain, on this device alone. */
private object KeychainVault : Vault {
    private fun <T> asked(name: String, more: (CFMutableDictionaryRef) -> Unit = {}, ask: (CFMutableDictionaryRef) -> T): T {
        val query = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)!!
        val service = CFBridgingRetain("im.savy.app"); val account = CFBridgingRetain(name)
        CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword); CFDictionaryAddValue(query, kSecAttrService, service); CFDictionaryAddValue(query, kSecAttrAccount, account)
        more(query)
        return try { ask(query) } finally { CFRelease(query); CFRelease(service); CFRelease(account) }
    }

    override fun get(name: String): String? = memScoped {
        val found = alloc<CFTypeRefVar>()
        if (asked(name, { CFDictionaryAddValue(it, kSecReturnData, kCFBooleanTrue) }) { SecItemCopyMatching(it, found.ptr) } != 0) return null
        (CFBridgingRelease(found.value) as? NSData)?.let { NSString.create(it, NSUTF8StringEncoding) as String? }
    }

    override fun put(name: String, value: String?) {
        asked(name) { SecItemDelete(it) }
        if (value == null) return
        val data = CFBridgingRetain((value as NSString).dataUsingEncoding(NSUTF8StringEncoding))
        asked(name, { CFDictionaryAddValue(it, kSecValueData, data); CFDictionaryAddValue(it, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly) }) { SecItemAdd(it, null) }
        CFRelease(data)
    }
}
