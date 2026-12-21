// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the recipe model picker may offer for a provider. The lists must stay scoped to
 *  the provider being browsed: the chat config's model choices belong to the ACTIVE chat
 *  provider, so offering them under another provider is what let a recipe pair a provider
 *  with a model it cannot resolve. */
class RecipeModelChoicesTest {
    private val inventory = listOf(
        ProviderInfo("gauvin-id", "Gauvin ID", configured = true, hasCredentials = true,
            models = listOf("deepseek-v4.1-flash", "qwen3.8")),
        ProviderInfo("openai", "OpenAI", configured = true, hasCredentials = true,
            models = listOf("gpt-5", "o3")),
    )
    private val config = listOf(
        ConfigOption("provider", "Provider", "gauvin-id", listOf(
            Choice("gauvin-id", "Gauvin ID"), Choice("openai", "OpenAI"))),
        ConfigOption("model", "Model", "deepseek-v4.1-flash", listOf(
            Choice("deepseek-v4.1-flash", "DeepSeek"), Choice("featured-only", "Featured"))),
    )

    @Test
    fun aNonActiveProviderGetsItsOwnInventoryOnly() {
        assertEquals(
            listOf("gpt-5", "o3"),
            recipeModelChoices("openai", inventory, config, setOf("live-chat-only")),
        )
    }

    @Test
    fun theActiveProviderAlsoGetsFeaturedAndLiveModels() {
        assertEquals(
            listOf("deepseek-v4.1-flash", "qwen3.8", "featured-only", "live-chat-only"),
            recipeModelChoices("gauvin-id", inventory, config, setOf("live-chat-only")),
        )
    }

    @Test
    fun aBlankProviderNeverBorrowsAnotherProvidersModels() {
        assertTrue(recipeModelChoices("", inventory, config, setOf("live-chat-only")).isEmpty())
    }
}
