package app.privatediary.shared.crypto

import java.text.Normalizer

/**
 * Turns a typed password into a [Password]: Unicode NFC normalization, then UTF-8, no trimming (SPEC 6.1).
 * Applies to EVERY password that goes into a KDF: Android app, desktop, backups, .pdpkg transfers.
 *
 * Known limit (SPEC 6.6): [chars] and the intermediate NFC string are `String`s and cannot be wiped;
 * the caller must clear the input field state right after calling this.
 */
fun Password.Companion.fromChars(chars: CharSequence): Password =
    Password(Normalizer.normalize(chars, Normalizer.Form.NFC).encodeToByteArray())
