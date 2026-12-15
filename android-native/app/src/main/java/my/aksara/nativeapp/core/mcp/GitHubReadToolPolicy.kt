package my.aksara.nativeapp.core.mcp

/** Reviewed official GitHub repository read operations. The live registration,
 * exact tool fingerprint and caller's repository scope still govern dispatch. */
internal object GitHubReadToolPolicy {
    val repositoryReads=setOf("get_file_contents","get_commit","list_commits","list_branches",
        "list_pull_requests","pull_request_read","list_issues","issue_read","actions_list","actions_get",
        "get_job_logs","list_workflow_runs","list_workflow_jobs","get_workflow_run","get_workflow_run_logs",
        "get_pull_request","get_pull_request_files","get_pull_request_status","get_pull_request_diff")
    fun eligible(server:McpIntegrationService.ServerSummary,tool:String):Boolean {
        val entry=McpConnectorCatalog.find("connector-github")?:return false
        return server.id==entry.id&&server.name==entry.name&&server.endpoint==entry.endpoint&&
            server.authenticated&&server.authorizationRevision.isNotBlank()&&tool in server.allowedTools&&tool in repositoryReads
    }
}
