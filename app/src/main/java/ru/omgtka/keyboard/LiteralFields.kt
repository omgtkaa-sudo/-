package ru.omgtka.keyboard

import java.util.Locale

/** Classify only field metadata, never user text. Numeric and password variations
 * are handled by the IME independently. Ordinary prose may also request ASCII. */
internal object LiteralFields {
    private val codes = setOf("otp", "otpcode", "otp code", "one time code", "one time password", "onetimecode",
        "onetimepassword", "smsotp", "smscode", "sms code", "2fa code", "2facode", "2fa",
        "verificationcode", "verification code", "confirmationcode", "confirmation code",
        "securitycode", "security code", "authenticationcode", "authentication code", "authcode",
        "access code", "login code", "passcode", "pin", "pin code", "pincode", "cvv", "cvc",
        "code", "код", "код подтверждения", "код проверки", "код из sms", "код из смс", "код входа",
        "код для входа", "код безопасности", "одноразовый код", "смс код", "sms код", "пин код", "пин")
    private val separators = Regex("[ _-]+")
    private val wrappers = listOf("поле ", "введите ", "enter ", "your ", "enter your ")
    private val fieldEnds = listOf("field", "input", "edittext", "view", "codefield")

    fun isCode(name: String?, hint: CharSequence?): Boolean {
        fun matches(value: CharSequence?, field: Boolean): Boolean {
            if (value == null || value.length !in 2..80) return false
            val key = value.toString().trim().lowercase(Locale.ROOT).trimEnd(':', '*', ' ', '…', '.')
                .replace(separators, " ")
            if (key in codes || wrappers.any { key.startsWith(it) && key.drop(it.length) in codes }) return true
            if (!field) return false
            val id = key.replace(" ", "").trimEnd { it.isDigit() }
            return id in codes || fieldEnds.any { id.endsWith(it) && id.dropLast(it.length) in codes }
        }
        return matches(name, true) || matches(hint, false)
    }
}
