package chat.simplex.common.platform

import java.util.Locale

// Shapat ships in English only: the app does not follow the phone or computer language and has no language choice.
const val shapatEnglishOnly = true

// English text, keeping the user's region for dates and numbers where English has a variant for it.
fun shapatLocale(system: Locale): Locale =
  if (system.country.isNullOrEmpty()) Locale.ENGLISH else Locale("en", system.country)
