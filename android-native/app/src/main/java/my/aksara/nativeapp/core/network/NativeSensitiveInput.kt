package my.aksara.nativeapp.core.network

/**
 * Finds protected values, never topics. Naming a password, a bank or a medicine is ordinary conversation; the value
 * itself is what must not travel. The gateway reads the same grammar in lib/native-privacy.js and both sides run
 * the cases in tests/privacy-cases.json. A signal, not a guarantee of anonymization.
 */
internal object NativeSensitiveInput {
    private fun grammar(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE)
    private const val SECRET="""(?:password|passcode|kata laluan|kata sandi|kata kunci rahsia|api[ _-]?key|access[ _-]?(?:key|token)|private[ _-]?key|client[ _-]?secret|secret(?:[ _-]?key)?|token(?: rahsia)?|credential|authorization|otp|pin number|seed phrase|recovery code|frasa pemulihan)"""
    private val credentialValue=grammar("""\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-(?:proj-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{30,}|AKIA[A-Z0-9]{16}|xox[abprs]-[A-Za-z0-9-]{10,}|eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}|bearer\s+(?=[A-Za-z0-9_.-]*\d)[A-Za-z0-9_.-]{8,})|-----BEGIN [A-Z ]{0,20}PRIVATE KEY-----""")
    /** `password: value`. Code that only names the field (a type, a call, a placeholder) holds no value, and
     *  neither does a heading such as `password: reset workflow`. */
    private val labelled=grammar("""\b$SECRET(?:\s+(?:llm|model|api|oauth|http|wifi|aku|saya|kami|my))*["\']?\s*[:=]\s*(?!["']{2}|["']?\s*(?:[,;)}\]]|${"$"})|(?:string|str|char|text|bool|boolean|any|null|none|nil|undefined|true|false)\b|(?:reset|resets|rotation|rotate|rotating|policy|policies|management|manager|strategy|strategies|workflow|storage|security|hashing|strength|validation|expiry|requirements?|best|how|what|why|when|where|who|guide|cara|macam|bagaimana|kenapa|apa)(?=[?.!,]*(?:\s|${"$"}))|[A-Za-z_${"$"}.]+[(\[]|process\.env|os\.environ|buildconfig\.|[<{${"$"}])["\']?[^\s"\']+""")
    /** `my password is value`, `kata laluan aku ialah value`. */
    private val stated=grammar("""(?:\b(?:my|our)\s+(?:\w+\s+)?$SECRET\s+is|\b$SECRET(?:\s+\w+)?\s+(?:aku|saya|kami)\s+(?:is|ialah|adalah))\s+(?!(?:not|no|wrong|incorrect|invalid|expired|required|too|being|never|always|still|the|an?|yang|tak|tidak|bukan|salah|lupa)\b)\S+""")
    /** `password value1`: a word that can hardly be anything else beside the field. */
    private val beside=grammar("""\b(?!token\b)$SECRET(?:\s+(?:aku|saya|kami|wifi|baru|is|ialah|adalah|api|llm|model))*\s+(?=[^\s?]*\d)[^\s?]{4,}""")
    private val identity=grammar("""\b(?:nric|ssn|social security|passport|pasport|kad pengenalan|nombor akaun|account[ _]number|credit card(?:[ _]number)?|debit card|kad kredit|nombor kad|iban|swift code|routing[ _]number)(?:\s+(?:aku|saya|kami|my))?["\']?\s*(?:[:=]|\b(?:ialah|adalah|is)\b)?\s*["\']?(?=[A-Za-z]{0,4}[\d -]*\d{4})[A-Za-z0-9][A-Za-z0-9 -]{4,}""")
    private val protectedShape=grammar("""\b\d{6}-\d{2}-\d{4}\b|\b\d{4}([ -])\d{4}\1\d{4}\1\d{4}\b|https?://[^\s/]+:[^\s/]+@|[?&](?:access_token|api_key|token|password|secret|signature|code)=[^&#\s]+""")
    private val cardShape=Regex("""(?<!\d)(?:\d[ -]?){12,18}\d(?!\d)""")
    private val contact=grammar("""[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:nombor telefon|phone[ _]number|alamat rumah|home[ _]address|tarikh lahir|date[ _]of[ _]birth|birth[ _]date)(?:\s+(?:aku|saya|kami|my))?["\']?\s*(?:[:=]|\s(?:ialah|adalah|is)\b)\s*\S+""")

    private val privateKeyBody=Regex("""-----BEGIN [A-Z ]{0,20}PRIVATE KEY-----(?:\s|\\[rn])*[A-Za-z0-9+/=]{40,}""")
    /**
     * An issued key or token inside a file. Source code and documentation name such things all the time, so an
     * example header (`Bearer abc12345`), a PEM marker without a body and a hyphenated class name are not one.
     */
    fun credential(text:String):Boolean=privateKeyBody.containsMatchIn(text)||credentialValue.findAll(text).any{
        !it.value.startsWith("bearer",true)&&!it.value.startsWith("-----")&&it.value.any(Char::isDigit)&&it.value.any(Char::isLetter)}
    /** A key, password, identity, account or card number is in the text. Its owner's own words about them are not. */
    fun protectedMaterial(text:String):Boolean=credentialValue.containsMatchIn(text)||labelled.containsMatchIn(text)||
        stated.containsMatchIn(text)||beside.containsMatchIn(text)||identity.containsMatchIn(text)||
        protectedShape.containsMatchIn(text)||cardShape.findAll(text).any{card(it.value)}
    private const val MARK="[removed]"
    private val keyBlock=Regex("""-----BEGIN [A-Z ]{0,20}PRIVATE KEY-----[\s\S]*?(?:-----END [A-Z ]{0,20}PRIVATE KEY-----|\z)""",RegexOption.IGNORE_CASE)
    /** A labelled value can be several words, so the rest of its line goes with it. */
    private val labelledLines=listOf(labelled,stated,beside,identity).map{grammar(it.pattern+"""[^\n]*""")}
    /** The same text without its protected values, for providers that share a conversation. */
    fun redacted(text:String):String{
        if(!protectedMaterial(text))return text
        var out=keyBlock.replace(text,MARK)
        for(shape in listOf(credentialValue,protectedShape))out=shape.replace(out,MARK)
        out=cardShape.replace(out){if(card(it.value))MARK else it.value}
        for(line in labelledLines)out=line.replace(out,MARK)
        return if(protectedMaterial(out))MARK else out
    }
    /** Protected, or a way to reach or identify a person: stays out of public searches, memory and connectors. */
    fun detected(text:String):Boolean=protectedMaterial(text)||contact.containsMatchIn(text)
    private val secretName=grammar("""\b(?:password|kata laluan|kata sandi|api key|private key|access key|seed phrase|recovery code|frasa pemulihan|kata kunci rahsia|secret|credential|otp|pin number|token\s+rahsia|rahsia\s+token)\b""")
    /**
     * Only for what Aksara saves for good: a note such as "my password secret" may hold a value no pattern can see,
     * and a saved note is never needed to answer. It never decides who may answer, search or act.
     */
    fun namesSecret(text:String):Boolean=secretName.containsMatchIn(text)
    /** Payment cards carry a check digit; order numbers and timestamps almost never pass it. */
    private fun card(value:String):Boolean{
        val digits=value.filter{it.isDigit()}
        return digits.length in 13..19&&digits.reversed().mapIndexed{i,c->(c-'0').let{d->if(i%2==0)d else (d*2).let{if(it>9)it-9 else it}}}.sum()%10==0
    }
    // Only structured technical identifiers are exempt from the generic
    // long-number heuristic. Free-form numbers, account fields and actual
    // secret values continue through the original detector.
    private val technicalIdentifier=Regex("""(?i)"(?:id|run_id|workflow_id|job_id|repository_id|pull_number|issue_number|total_count|databaseId|runId|workflowId|jobId|repositoryId|pullNumber|issueNumber|nodeId|installation_id|installationId|originalChars)"\s*:\s*"?[0-9]{1,20}"?(?=\s*[,}\]])""")
    private val paginationTerm=Regex("""\b(?:pagination|page|continuation|next page|previous page)\s+token\b|\btoken\s+count\b""",RegexOption.IGNORE_CASE)
    private val publicAvatar=Regex("""(?i)"avatar_url"\s*:\s*"https:(?:\\?/){2}avatars\.githubusercontent\.com(?:\\?/)u(?:\\?/)[0-9]{1,20}(?:\?v=[0-9]{1,3})?"(?=\s*[,}\]])""")
    private val technicalTime=Regex("""(?i)"(?:created_at|updated_at|published_at|closed_at|merged_at|started_at|completed_at)"\s*:\s*"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?(?:Z|[+-][0-9]{2}:[0-9]{2})"(?=\s*[,}\]])""")
    private val technicalSha=Regex("""(?i)"(?:sha|head_sha|base_sha|merge_commit_sha|commit_sha|tree_sha|blob_sha)"\s*:\s*"[0-9a-f]{40}"(?=\s*[,}\]])""")
    /** "build 20261227" and "tag v20261227" name a version of something, not a person's account. */
    private val namedVersion=Regex("""(?i)\b(?:build|run|job|release|tag|version|versi|commit|issue|pull request|pr|workflow)(?:[ _-]?(?:id|number|no|tag|version))?\s*[:#]?\s*v?\d{1,20}\b(?![-\d])""")
    /** A connector also returns records about other people, where an unlabelled long number can be an account. */
    private val longNumber=Regex("""\d{6,}""")
    fun connectorPayloadDetected(text:String):Boolean {
        // An observation can contain JSON serialized inside a JSON string.
        val normalized=Regex("""\\+(?=["/])""").replace(text,"")
        val typed=technicalSha.replace(technicalTime.replace(publicAvatar.replace(normalized,"[public avatar metadata]"),"[technical timestamp]"),"[technical commit hash]")
        val technical=namedVersion.replace(paginationTerm.replace(technicalIdentifier.replace(typed,"[technical identifier]"),"[pagination metadata]"),"[technical identifier]")
        return detected(technical)||longNumber.containsMatchIn(technical)
    }
}
