package my.aksara.nativeapp.core.network

/**
 * Advisory optional-context selection using observed model metadata.
 * Character estimates are not model tokens or grounds for rejecting a request.
 * The upstream provider enforces the actual context window; local byte limits
 * remain only for actual transport/resource bounds.
 */
internal object PersonalContextBudget {
    const val MAX_HISTORY_CHARS=500_000
    const val MAX_HISTORY_TURNS=300
    // chars is the remaining optional history + selected memory allocation;
    // the supplied extraChars has already been accounted for.
    data class Limits(val chars:Int,val turns:Int)
    fun limits(profile:PersonalProviderVault.Profile,access:PersonalProviderVault.Access,defaultChars:Int,extraChars:Int=0,brainChars:Int=0):Limits{
        val window=profile.contextTokens?:return Limits(defaultChars,24)
        val output=minOf(access.outputBudget,profile.outputTokens?:access.outputBudget)
        // Gemini catalogue reports an inputTokenLimit separate from outputTokenLimit.
        val inputWindow=window.toLong()-if(profile.provider=="gemini")0L else output.toLong()
        // Advisory estimate, not a provider tokenizer. Reserve actual identity size.
        val available=(inputWindow-512L)*3L-extraChars.toLong().coerceAtLeast(0)-brainChars.toLong().coerceAtLeast(0)
        val chars=available.coerceIn(0L,MAX_HISTORY_CHARS.toLong()).toInt()
        val turns=if(chars<=60_000)24 else (chars/2000).coerceIn(24,MAX_HISTORY_TURNS)
        return Limits(chars,turns)
    }
}
