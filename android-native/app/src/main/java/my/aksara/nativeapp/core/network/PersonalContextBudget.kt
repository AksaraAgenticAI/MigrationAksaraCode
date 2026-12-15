package my.aksara.nativeapp.core.network

/**
 * Personal context allowance uses only observed provider metadata.
 * A UTF-8 byte bound is conservative, not a provider tokenizer or a claim
 * about actual billing. Reserve space for canonical Brain, user input,
 * selected notes and the user-approved output allowance.
 */
internal object PersonalContextBudget {
    const val MAX_HISTORY_CHARS=500_000
    const val MAX_HISTORY_TURNS=300
    // chars is the remaining optional history + selected memory allocation;
    // the supplied extraChars has already been accounted for.
    data class Limits(val chars:Int,val turns:Int)
    fun limits(profile:PersonalProviderVault.Profile,access:PersonalProviderVault.Access,defaultChars:Int,extraChars:Int=0):Limits{
        val window=profile.contextTokens?:return Limits(defaultChars,24)
        val output=minOf(access.outputBudget,profile.outputTokens?:access.outputBudget)
        val available=(window.toLong()-output-20_000L-extraChars.toLong().coerceAtLeast(0)*4L)/4L
        val chars=available.coerceIn(0L,MAX_HISTORY_CHARS.toLong()).toInt()
        val turns=if(chars<=60_000)24 else (chars/2000).coerceIn(24,MAX_HISTORY_TURNS)
        return Limits(chars,turns)
    }
}
