package im.savy.app.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Every sentence of the app. A language that lacks one does not compile. */
class Words(
    val addCompany: String,
    val addCompanyWhy: String,
    val address: String,
    val addressExample: String,
    val goOn: String,
    val looking: String,
    val noAddress: String,
    val notForApp: (String) -> String,
    val noCrm: (String) -> String,
    val noAnswer: (String) -> String,
    val foundIt: (String) -> String,
)

val English = Words(
    addCompany = "Add your company",
    addCompanyWhy = "Type the address where you open your CRM. A copied link of any of its pages works too.",
    address = "Address of the CRM",
    addressExample = "crm.example.com",
    goOn = "Continue",
    looking = "Looking for the CRM…",
    noAddress = "This is not an address. It looks like crm.example.com.",
    notForApp = { "No CRM that knows this app answers at $it. If it is yours, it needs an update first: ask its administrator." },
    noCrm = { "There is no CRM at $it. Check the address." },
    noAnswer = { "$it does not answer. Check the address and your connection, then try again." },
    foundIt = { "Found: $it. Signing in comes with the next version of the app." },
)

val Czech = Words(
    addCompany = "Přidejte svou firmu",
    addCompanyWhy = "Napište adresu, na které otevíráte své CRM. Stačí i\u00a0zkopírovaný odkaz na kteroukoli jeho stránku.",
    address = "Adresa CRM",
    addressExample = "crm.example.com",
    goOn = "Pokračovat",
    looking = "Hledám CRM…",
    noAddress = "Tohle není adresa. Vypadá třeba takto: crm.example.com.",
    notForApp = { "Na adrese $it neodpovídá žádné CRM, které tuto aplikaci zná. Je-li vaše, potřebuje nejdřív aktualizaci: požádejte jeho správce." },
    noCrm = { "Na adrese $it žádné CRM není. Zkontrolujte ji." },
    noAnswer = { "$it neodpovídá. Zkontrolujte adresu a připojení a zkuste to znovu." },
    foundIt = { "Nalezeno: $it. Přihlášení přinese další verze aplikace." },
)

val LocalWords = staticCompositionLocalOf { English }

fun wordsOf(language: String) = if (language == "cs" || language == "sk") Czech else English
