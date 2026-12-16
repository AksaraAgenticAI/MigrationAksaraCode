package my.aksara.nativeapp.core.network

/** Conservative signal for detected sensitive input, not a guarantee of anonymization.
 * Plain public URLs are handled by the separate web/semantic policies. */
internal object NativeSensitiveInput {
    private val sensitivePattern=Regex("""\b(password|kata laluan|api key|token|secret|kesihatan|diagnosis|medical|alamat|peribadi|bank|credential|nombor telefon|telefon|ubat|gaji|salary|private key|kad pengenalan|nric|passport|pasport|otp|pin number|access key|authorization|bearer|recovery code|seed phrase|frasa pemulihan|kata sandi|kata kunci rahsia|kad kredit|credit card|debit card|social security|ssn|date of birth|tarikh lahir|birth date|home address|alamat rumah|iban|swift code|routing number|nombor akaun|account number|credit card number)\b|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\d{6,}|\b(?:\d[ -]?){13,19}\b""",RegexOption.IGNORE_CASE)
    // "Projek peribadi" describes an ordinary project category, not a credential
    // or a personal-data request. Preserve every other sensitive signal in the
    // original text, including actual secrets alongside this phrase.
    // Typed ordinary domain references are not secrets. Adjacent values and
    // credential labels remain subject to the sensitive-data check.
    private val ordinaryReference=Regex("""\b(?:(?:(?:tokens?\s+(?:count|usage|budget|limit)|(?:input|output|prompt|completion|total)\s+tokens?|(?:jumlah|kiraan|bilangan|penggunaan|had)\s+token)\s*[:=]?\s*[0-9]{1,12})|(?:projek|project|portfolio|minat|pendapat|blog|komputer|laman\s+web)\s+peribadi|(?:llm|model|input|output|prompt|completion|pagination)\s+tokens?|tokens?\s+(?:llm|model|input|output|count|budget|usage|limit|penggunaan)(?:\s+[0-9]{1,12})?|(?:kiraan|jumlah|bilangan|penggunaan|had)\s+token(?:\s+[0-9]{1,12})?|(?:digital|public|central|commercial)\s+bank(?:ing)?|bank\s+(?:digital|pusat|komersial)|(?:bekerja|kerja)\s+di\s+bank|kesihatan\s+awam|public\s+health|(?:api|http|oauth)\s+authorization|authorization\s+(?:api|http|oauth|flow)|(?:github\s+)?(?:issue|pull request|pr|workflow run|job id|repository id)\s*#?\s*\d{1,12})\b""",RegexOption.IGNORE_CASE)
    private val explicitSensitiveField=Regex("""\b(?:token|authorization|credential|password|kata laluan|api key|access key|private key|secret|otp|seed phrase|recovery code)(?:\s+(?:llm|model|api|oauth|http))?\s*(?:[:=]|\s+(?:aku|saya|my|is|ialah|adalah)\b)\s*\S+""",RegexOption.IGNORE_CASE)
    private val credentialValue=Regex("""\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-(?:proj-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{30,}|eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,})\b""",RegexOption.IGNORE_CASE)
    fun detected(text: String): Boolean = credentialValue.containsMatchIn(text)||explicitSensitiveField.containsMatchIn(text)||sensitivePattern.containsMatchIn(ordinaryReference.replace(text,"[ordinary reference]"))
    // A topic signal is not a finding of protected material. Ordinary owner
    // discussion of a domain must not lose inference or local memory.
    // Credential vocabulary is deliberately conservative; this does not
    // promise secret detection or anonymization.
    private val credentialContext=Regex("""\b(?:password|kata laluan|kata sandi|api key|private key|access key|seed phrase|recovery code|frasa pemulihan|kata kunci rahsia|secret|credential|otp|pin number|token\s+rahsia|rahsia\s+token|bearer\s+[A-Za-z0-9_.-]{8,})\b""",RegexOption.IGNORE_CASE)
    private val protectedValues=Regex("""[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b\d{6}-\d{2}-\d{4}\b|\b(?:\d[ -]?){13,19}\b|https?://[^\s/]+:[^\s/]+@|[?&](?:access_token|api_key|token|password|secret|signature|code)=[^&#\s]+""",RegexOption.IGNORE_CASE)
    private val privateFieldValue=Regex("""\b(?:nric|ssn|passport|pasport|kad pengenalan|nombor akaun|account number|nombor telefon|phone number|credit card number|nombor kad|iban|swift code|routing number|alamat rumah|home address|tarikh lahir|date of birth|birth date)(?:\s+(?:aku|saya|my))?\s*(?:[:=]|\s+(?:ialah|adalah|is)\b)\s*\S+""",RegexOption.IGNORE_CASE)
    fun protectedMaterial(text:String):Boolean =
        credentialValue.containsMatchIn(text)||explicitSensitiveField.containsMatchIn(text)||
            credentialContext.containsMatchIn(text)||protectedValues.containsMatchIn(text)||privateFieldValue.containsMatchIn(text)
    // A standalone definition contains no credential value. This exception is
    // for ordinary inference only, not public tools, connector data or memory.
    private val credentialDefinition=Regex("""^(?:apa itu|apakah maksud|what is|what are|explain|terangkan|jelaskan)\s+(?:(?:a|an)\s+)?(?:api keys?|passwords?|kata laluan|private keys?|access keys?|seed phrases?|recovery codes?|credentials?|otp|pin number)[?.!]*$""",RegexOption.IGNORE_CASE)
    fun blocksOrdinaryInference(text:String):Boolean =
        protectedMaterial(text)&&!credentialDefinition.matches(text.trim())
    /** Verified bundled reference text only. Topic words such as token and
     * API key are normal documentation; actual credential/value patterns are not.
     * Never use this predicate to admit live requests, observations or arguments. */
    internal fun referenceMaterialDetected(text:String):Boolean =
        credentialValue.containsMatchIn(text)||explicitSensitiveField.containsMatchIn(text)||
            protectedValues.containsMatchIn(text)||privateFieldValue.containsMatchIn(text)
    private val contactEmail=Regex("""[\w.+-]+@[\w.-]+\.[a-z]{2,}""",RegexOption.IGNORE_CASE)
    /** Only for explicitly approved private connector exchanges; normal chat is unchanged.
     * Ordinary email addresses do not by themselves constitute credentials. */
    fun connectorDetected(text:String):Boolean = detected(contactEmail.replace(text,"[contact]"))
    // Only structured technical identifiers are exempt from the generic
    // long-number heuristic. Free-form numbers, account fields and actual
    // secret values continue through the original detector.
    private val technicalIdentifier=Regex("""(?i)"(?:id|run_id|workflow_id|job_id|repository_id|pull_number|issue_number|total_count|databaseId|runId|workflowId|jobId|repositoryId|pullNumber|issueNumber|nodeId|installation_id|installationId|originalChars)"\s*:\s*"?[0-9]{1,20}"?(?=\s*[,}\]])""")
    private val paginationTerm=Regex("""\b(?:pagination|page|continuation|next page|previous page)\s+token\b|\btoken\s+count\b""",RegexOption.IGNORE_CASE)
    private val publicAvatar=Regex("""(?i)"avatar_url"\s*:\s*"https:(?:\\?/){2}avatars\.githubusercontent\.com(?:\\?/)u(?:\\?/)[0-9]{1,20}(?:\?v=[0-9]{1,3})?"(?=\s*[,}\]])""")
    private val technicalTime=Regex("""(?i)"(?:created_at|updated_at|published_at|closed_at|merged_at|started_at|completed_at)"\s*:\s*"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?(?:Z|[+-][0-9]{2}:[0-9]{2})"(?=\s*[,}\]])""")
    private val technicalSha=Regex("""(?i)"(?:sha|head_sha|base_sha|merge_commit_sha|commit_sha|tree_sha|blob_sha)"\s*:\s*"[0-9a-f]{40}"(?=\s*[,}\]])""")
    fun connectorPayloadDetected(text:String,allowContact:Boolean=false):Boolean {
        // An observation can contain JSON serialized inside a JSON string.
        val normalized=Regex("""\\+(?=["/])""").replace(text,"")
        val typed=technicalSha.replace(technicalTime.replace(publicAvatar.replace(normalized,"[public avatar metadata]"),"[technical timestamp]"),"[technical commit hash]")
        val technical=paginationTerm.replace(technicalIdentifier.replace(typed,"[technical identifier]"),"[pagination metadata]")
        return if(allowContact)connectorDetected(technical) else detected(technical)
    }
}
