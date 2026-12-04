package app.privatediary.shared.transfer

/** How the package key PK is wrapped, written as `"wrap"` in the header (SPEC 5.4). [json] is that value. */
enum class WrapMethod(val json: String) {
    /** Transfer password typed on both sides (not paired yet). */
    PASSWORD("pass"),

    /** Sealed to the paired phone's X25519 public key. */
    DEVICE("device"),
}
