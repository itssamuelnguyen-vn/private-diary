package app.privatediary.data

import app.privatediary.domain.DisplayOutside

/** The theme and the language of a test, so that the app's own are neither read nor changed. */
internal class FakeDisplayOutside(var values: Map<String, String> = emptyMap()) : DisplayOutside {
    override suspend fun read() = values

    override suspend fun apply(values: Map<String, String>) {
        this.values += values
    }
}
