package my.aksara.nativeapp.core.mcp

/** Pinned public endpoints. Only these explicit read-only tools may be executed.
 * Discovery never grants permission to execute arbitrary newly advertised tools.
 * Runtime compatibility must be checked on each connection.
 */
internal object McpPublicCatalog {
    data class Entry(val id: String, val name: String, val endpoint: String,
                     val brand: String?, val allowedTools: Set<String>)

    val entries = listOf(
        Entry("public-exa", "Exa", "https://mcp.exa.ai/mcp", null,
            setOf("web_search_exa", "web_fetch_exa", "get_code_context_exa")),
        Entry("public-context7", "Context7", "https://mcp.context7.com/mcp", null,
            setOf("resolve-library-id", "query-docs")),
        Entry("public-deepwiki", "DeepWiki", "https://mcp.deepwiki.com/mcp", null,
            setOf("read_wiki_structure", "read_wiki_contents", "ask_question", "ask_wiki_question")),
        Entry("public-mslearn", "Microsoft Learn", "https://learn.microsoft.com/api/mcp", "Microsoft",
            setOf("microsoft_docs_search", "microsoft_docs_fetch", "microsoft_code_sample_search")),
        Entry("public-openai-docs", "OpenAI Docs", "https://developers.openai.com/mcp", "OpenAI",
            setOf("search_openai_docs", "fetch_openai_doc", "list_openai_docs")),
        Entry("public-aws-knowledge", "AWS Knowledge", "https://knowledge-mcp.global.api.aws/", null,
            setOf("aws___search_documentation", "aws___read_documentation", "aws___list_regions", "aws___get_regional_availability")),
        Entry("public-huggingface", "Hugging Face", "https://huggingface.co/mcp?bouquet=openai", "Hugging Face",
            setOf("hub_repo_search", "hub_repo_details", "model_search", "dataset_search", "paper_search", "space_search", "hf_doc_search")),
        Entry("public-cloudflare-docs", "Cloudflare Docs", "https://docs.mcp.cloudflare.com/mcp", "Cloudflare",
            setOf("search_cloudflare_documentation", "docs", "search"))
    )

    fun matchesEndpoint(entry: Entry, endpoint: String, authenticated: Boolean): Boolean =
        endpoint == entry.endpoint || (authenticated && entry.id == "public-exa" && endpoint == "https://mcp.exa.ai/mcp?login")

    fun find(id: String): Entry? = entries.firstOrNull { it.id == id }
    fun isReserved(id: String): Boolean = id.startsWith("public-")
}
