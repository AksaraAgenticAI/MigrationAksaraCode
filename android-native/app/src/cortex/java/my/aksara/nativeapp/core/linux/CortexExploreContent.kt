package my.aksara.nativeapp.core.linux

import android.content.Context
import android.os.Build
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.feature.chat.ExploreContent
import my.aksara.nativeapp.feature.dashboard.DashboardModule
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant

/**
 * Read-only evidence from the actual Explore Cortex destinations. The typed Chat action owns admission and
 * per-turn sharing consent. This adapter never starts a VM, terminal, agent, Doctor run, SSH connection, remote
 * GitHub request, backup, install or mutation. It consumes existing local UI readers and bounded projections.
 * The selector is a model-proposed item name within a destination, never a command, credential or arbitrary path.
 */
internal object CortexExploreContent {
    val modules:List<DashboardModule> get()=cortexHubModules
    internal const val LIST_LIMIT=12

    internal fun label(value:String):String? = value.takeIf{it.isNotBlank()&&it.length<=160&&it.none(Char::isISOControl)&&!NativeSensitiveInput.detected(it)}
    internal fun <T> matching(rows:List<T>,selector:String,name:(T)->String):List<T> {
        val query=selector.trim()
        if(query.isEmpty())return rows
        val exact=rows.filter{name(it).equals(query,true)}
        return exact.ifEmpty{rows.filter{name(it).contains(query,true)}}
    }
    private fun now()=Instant.now().toString()
    private fun result(module:DashboardModule,source:String,body:String,found:Boolean=true)=ExploreContent.Result(
        "Explore Cortex / ${module.primary} (${module.secondary})\nSource: $source\n$body".take(3600),found)
    private fun missing(module:DashboardModule,source:String,body:String)=result(module,source,body,false)
    private fun unavailable(module:DashboardModule)=missing(module,"CortexPreviewRuntime.installation gate","Ubuntu is not installed or its current installation is not verified. No guest data was retrieved.")
    private fun stamp(value:Long)=if(value>0)Instant.ofEpochMilli(value).toString() else "unknown"
    private fun bounded(rows:List<String>,total:Int=rows.size):String=rows.take(LIST_LIMIT).joinToString("\n")+
        if(total>LIST_LIMIT) "\nShowing $LIST_LIMIT of $total returned items; ask for a specific name." else ""

    /** Canonical Android data-directory aliases are fine; guest links outside root are not. */
    private fun safeHome(context:Context):File {
        val rawRoot=CortexAgentRuntime.root(context)
        check(!Files.isSymbolicLink(rawRoot.toPath()))
        val root=rawRoot.canonicalFile
        val raw=CortexPreviewRuntime.home(context)
        check(!Files.isSymbolicLink(raw.toPath()))
        val home=raw.canonicalFile
        check(home.isDirectory&&home.path.startsWith(root.path+File.separator))
        return home
    }
    private fun root(context:Context):File=CortexAgentRuntime.root(context).let{raw->
        check(!Files.isSymbolicLink(raw.toPath()));raw.canonicalFile
    }
    /** Fixed OS metadata only. Do not follow guest symlinks to host files. */
    private fun osName(root:File):String?=listOf("etc/os-release","usr/lib/os-release").firstNotNullOfOrNull{relative->
        val file=File(root,relative)
        runCatching {
            if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)||!file.canonicalPath.startsWith(root.path+File.separator)||file.length()>16384)return@runCatching null
            val text=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use{it.readNBytes(16385).toString(Charsets.UTF_8)}
            CortexRuntimeFacts.prettyName(text)?.let(::label)
        }.getOrNull()
    }

    suspend fun read(context:Context,route:String,selector:String):ExploreContent.Result=withContext(Dispatchers.IO){
        val module=modules.singleOrNull{it.id==route}?:return@withContext ExploreContent.Result("Unknown Explore Cortex destination. No data was read.",false)
        val query=selector.trim()
        if(query.length>160||query.any(Char::isISOControl)||NativeSensitiveInput.detected(query))return@withContext missing(module,"Explore Cortex selector","The item selector is invalid or contains protected data. No content was read.")
        try {
            when(route){
                "cortex-ubuntu"->ubuntu(context,module)
                "cortex-opencode"->openCode(context,module)
                "cortex-github"->github(context,module)
                "cortex-projects"->projects(context,module,query)
                "cortex-ssh"->ssh(context,module,query)
                "cortex-keyboard"->keyboard(context,module)
                "cortex-doctor"->doctor(context,module,query)
                "cortex-backup"->backup(context,module,query)
                "cortex-packages"->packages(context,module,query)
                "cortex-storage"->storage(context,module,query)
                else->missing(module,"Explore Cortex","No reader is registered for this destination.")
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){missing(module,"Explore Cortex local reader","The selected local source could not be read. No unverified content is included.")}
    }

    private fun ubuntu(context:Context,module:DashboardModule):ExploreContent.Result {
        val available=CortexPreviewRuntime.available(context)
        val installed=CortexPreviewRuntime.installed(context)
        val phase=CortexPreviewRuntime.installPhase(context)
        val proven=if(installed)osName(root(context)) else null
        return result(module,"CortexPreviewRuntime / installed guest OS metadata",buildString {
            append("Observed: ${now()}\nRuntime available on this device: $available\nInstallation verified: $installed\nInstallation phase: ${phase.name}\n")
            append("Guest OS: ${proven?:"not retrieved"}\nAndroid release: ${label(Build.VERSION.RELEASE)?:"unknown"}\nABI: ${Build.SUPPORTED_ABIS.firstOrNull()?.let(::label)?:"unknown"}\n")
            append("Execution: Cortex Native ELF Loader inside Android app sandbox. No new shell or verification was started.")
        })
    }
    private suspend fun openCode(context:Context,module:DashboardModule):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        val binary=CortexComposerRoute.onGuestPath(root(context),"opencode")
        val snapshot=withContext(Dispatchers.Main.immediate){CortexSessionOwner.peek()?.let{vm->
            vm.slotStatus(CortexSlot.OPENCODE) to vm.nativeAgents.providerEvidence(CortexSlot.OPENCODE)?.let{receipt->
                "Last observed inference verified: ${receipt.verified}; exit ${receipt.exit}; ${receipt.elapsedMs} ms; ${receipt.textEvents} text events, ${receipt.toolResults} tool results."
            }
        }}
        return result(module,"Cortex executable inventory / existing OpenCode controller",buildString {
            append("Observed: ${now()}\nOpenCode executable entry on guest PATH: $binary (presence is not proof of successful execution).\n")
            append("Workspace status: ${snapshot?.first?.let(::label)?:"not observed in this process"}\n")
            append(snapshot?.second?:"No existing inference verification receipt was retrieved.")
            append("\nNo agent session was launched, provider vault inspected, or command executed.")
        })
    }
    private suspend fun github(context:Context,module:DashboardModule):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        val probe=CortexPanelProbe.githubToolStatus(context)
        if(probe.exit!=0||probe.stopped!=null)return missing(module,"CortexPanelProbe.githubToolStatus","Local GitHub tool status unavailable.")
        val fields=probe.lines.mapNotNull{row->row.split('\t',limit=2).takeIf{it.size==2&&it[0] in setOf("git","gh","ssh","helper")&&it[1] in setOf("Detected","Missing","Configured","Not Configured")}?.let{it[0] to it[1]}}.toMap()
        if(fields.isEmpty())return missing(module,"CortexPanelProbe.githubToolStatus","No valid status rows were returned.")
        val auth=CortexGitHubObservation.auth
        return result(module,"CortexPanelProbe.githubToolStatus / last GitHub page authentication observation",buildString {
            append("Observed: ${now()}\n")
            for((key,name) in listOf("git" to "Git Runtime","gh" to "GitHub CLI","ssh" to "SSH Client","helper" to "Credential Helper"))append("$name: ${fields[key]?:"unknown"}\n")
            append("Authentication: ${auth?.let{"${it.status} (last local page observation ${stamp(it.recordedAt)})"}?:"not observed in this process"}\n")
            append("No API token, credential content, remote account, repository contents, or live connection check was requested by this reader. Local repositories are available via Projects.")
        })
    }
    internal data class ProfileName(val name:String,val remote:Boolean)
    /** Never parse/display revision, label, address, user, path or identity fields. A profile's name is the only locator. */
    internal fun profileNames(rows:List<String>):List<ProfileName> = rows.mapNotNull{line->
        val row=runCatching{JSONObject(line)}.getOrNull()?:return@mapNotNull null
        val name=label(row.optString("name"))?.takeIf{value->
            fun alnum(c:Char)=c in 'a'..'z'||c in 'A'..'Z'||c in '0'..'9'
            value.length<=64&&(alnum(value.first())||value.first()=='_')&&value.all{c->alnum(c)||c=='_'||c=='-'}
        }?:return@mapNotNull null
        val kind=row.optString("kind");if(kind !in setOf("local","ssh"))return@mapNotNull null
        ProfileName(name,kind=="ssh")
    }.distinct().take(100)
    private suspend fun profiles(context:Context):List<ProfileName>? {
        safeHome(context)
        val probe=CortexPanelProbe.workspaceProfiles(context)
        return if(probe.exit==0&&probe.stopped==null)profileNames(probe.lines) else null
    }
    private suspend fun ssh(context:Context,module:DashboardModule,query:String):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        val rows=profiles(context)?.filter{it.remote}?:return missing(module,"CortexPanelProbe.workspaceProfiles","The local workspace profile list is unavailable.")
        val selected=matching(rows,query){it.name}
        if(query.isNotEmpty()&&selected.isEmpty())return missing(module,"Cortex workspace profile list","No SSH profile matching the selected name was found.")
        if(query.isNotEmpty()&&selected.size>1)return missing(module,"Cortex workspace profile list","Several SSH profiles match. Ask which one:\n"+bounded(selected.map{it.name}))
        val verified=withContext(Dispatchers.Main.immediate){CortexSessionOwner.peek()?.ssh?.let{manager->
            manager.profiles.filter{it.remote&&manager.isVerified(it)}.map{it.name}.toSet()
        }.orEmpty()}
        return result(module,"CortexPanelProbe.workspaceProfiles / existing SSH manager verification", "Observed: ${now()}\nRegistered SSH profiles returned: ${rows.size} (bounded to first 100).\n"+
            (if(selected.isEmpty())"No registered SSH profile." else bounded(selected.map{"${it.name} · ${if(it.name in verified)"verified earlier in this process" else "live connection not verified here"}"}))+
            "\nNo host, account, project path, key, remote call or command is disclosed.")
    }
    private data class Project(val name:String,val local:CortexProjectFolder?=null)
    private suspend fun projects(context:Context,module:DashboardModule,query:String):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        val dir=File(safeHome(context),"projects")
        val local=if(!dir.exists())emptyList() else {
            check(dir.isDirectory&&!Files.isSymbolicLink(dir.toPath())&&dir.canonicalFile.parentFile==safeHome(context))
            CortexProjectFolders.list(dir).filter{label(it.name)!=null&&!CortexPreviewRuntime.privateStorageName(it.name)}
        }
        val remote=profiles(context)?.filter{it.remote}
        val rows=local.map{Project(it.name,it)}+remote.orEmpty().map{Project(it.name)}
        val selected=matching(rows,query){it.name}
        val source="CortexProjectFolders.list / Cortex workspace profiles"
        fun projectLabel(p:Project)="${p.name} · ${if(p.local==null)"SSH registration" else if(p.local.git)"Git repository" else "local folder"}"
        if(query.isNotEmpty()&&selected.isEmpty())return missing(module,source,"No matching project was returned."+(if(remote==null)" SSH inventory unavailable." else ""))
        if(query.isNotEmpty()&&selected.size>1)return missing(module,source,"Several projects match. Ask which one:\n"+bounded(selected.map(::projectLabel)))
        val chosen=selected.singleOrNull()?.takeIf{query.isNotEmpty()}
        val state=chosen?.local?.takeIf{it.git}?.let{folder->
            val path=File(dir,folder.name);check(path.isDirectory&&!Files.isSymbolicLink(path.toPath())&&path.canonicalFile.parentFile==dir.canonicalFile)
            val probe=CortexPanelProbe.projects(context,listOf(CortexPreviewRuntime.agentPath(context,path.absolutePath))){}
            if(probe.exit==0&&probe.stopped==null)CortexProjectFolders.states(probe.lines,listOf(folder.name))[folder.name] else null
        }
        return result(module,source,buildString {
            append("Observed: ${now()}\nLocal projects returned: ${local.size} (first ${CortexProjectFolders.LIMIT} max); remote registrations: ${remote?.size?:"unavailable"}.\n")
            append(if(selected.isEmpty())"No visible projects." else bounded(selected.map(::projectLabel)))
            chosen?.local?.let{folder->append("\nModified: ${stamp(folder.changed)}\n");if(folder.git)append("Branch: ${state?.branch?.let(::label)?:"unavailable"}; changes: ${state?.changes?.takeIf{it>=0}?:"unknown"}")}
            append("\nNo source files, raw diffs, credentials, remote repositories or shell output are included.")
        })
    }
    private fun keyboard(context:Context,module:DashboardModule):ExploreContent.Result {
        val enabled=context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE).getBoolean("extra_keys",false)
        return result(module,"cortex_input.extra_keys / terminalExtraKeys","Observed: ${now()}\nTerminal Extra Keys: ${if(enabled)"on" else "off"}\n"+terminalExtraKeys.joinToString("\n"){row->row.filter{it!="Keyboard"}.joinToString(" · ")})
    }
    private fun doctor(context:Context,module:DashboardModule,query:String):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        val snapshot=CortexDoctorMemory.latest?:return missing(module,"Cortex Doctor report cache","No Doctor report has been recorded in this process. Run Doctor in the workspace if current checks are needed; no new test was run here.")
        val categories=matching(snapshot.report.categories,query){it.name}
        if(categories.isEmpty())return missing(module,"Cortex Doctor report cache","No matching Doctor category was returned.")
        if(query.isNotEmpty()&&categories.size>1)return missing(module,"Cortex Doctor report cache","Several categories match: ${categories.joinToString{it.name}}. Ask which one.")
        return result(module,"Cortex Doctor last displayed structured report","Recorded: ${stamp(snapshot.recordedAt)} (historical, not a new health run).\nComplete: ${snapshot.report.complete}; cancelled: ${snapshot.report.cancelled}; exit: ${snapshot.report.exit}\n"+
            bounded(categories.map{c->"${c.name}: ${c.status.label} (${c.evidence.size} checks; finished=${c.finished})"})+"\nRaw check details, logs and diagnostic contents are not disclosed.")
    }
    private suspend fun backup(context:Context,module:DashboardModule,query:String):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        safeHome(context)
        val dirs=CortexPreviewRuntime.listStorage(context,"").entries.filter{it.directory&&it.name.startsWith("restored-")&&label(it.name)!=null}
        val selected=matching(dirs,query){it.name}
        val live=withContext(Dispatchers.Main.immediate){CortexSessionOwner.peek()?.backup?.let{b->
            val state=when(val outcome=b.outcome){
                is CortexBackup.Outcome.Saved->"Last operation saved ${outcome.bytes} bytes"
                is CortexBackup.Outcome.Restored->"Last operation restored a folder"
                is CortexBackup.Outcome.Refused->"Last operation refused"
                is CortexBackup.Outcome.NoSpace->"Last operation had insufficient space"
                is CortexBackup.Outcome.Failed->"Last operation failed"
                CortexBackup.Outcome.Stopped->"Last operation stopped"
                null->"No completed operation observed"
            };"${b.work.name}; $state"
        }}
        val source="CortexBackup live state / Cortex Storage restored-folder metadata"
        if(query.isNotEmpty()&&selected.isEmpty())return missing(module,source,"No matching restored folder was found. External encrypted backups require the owner's document picker; they were not opened.")
        if(query.isNotEmpty()&&selected.size>1)return missing(module,source,"Several restored folders match. Ask which one:\n"+bounded(selected.map{it.name}))
        return result(module,source,"Observed: ${now()}\nBackup activity: ${live?:"no workspace backup instance observed"}\nRestored folders in visible Home: ${dirs.size}\n"+
            (if(selected.isEmpty())"No visible restored folder." else bounded(selected.map{"${it.name} · ${stamp(it.modified)}"}))+"\nThe owner chooses encrypted external archives via the existing document picker; no backup bytes, passphrases or external files were read.")
    }
    private suspend fun packages(context:Context,module:DashboardModule,query:String):ExploreContent.Result {
        if(!CortexPreviewRuntime.installed(context))return unavailable(module)
        val probe=CortexPanelProbe.packages(context)
        if(probe.exit !in setOf(0,1)||probe.stopped!=null)return missing(module,"CortexPanelProbe.packages / dpkg-query","Package inventory unavailable.")
        val versions=CortexPanelProbe.installedPackages(probe.lines)
        val names=cortexPackageGroups.flatMap{it.packages}
        val groups=matching(cortexPackageGroups,query){it.name}
        val chosen=if(query.isBlank())emptyList() else if(groups.size==1)groups.single().packages else matching(names,query){it}
        if(query.isNotEmpty()&&groups.size>1)return missing(module,"Cortex package inventory","Several groups match: ${groups.joinToString{it.name}}. Ask which one.")
        if(query.isNotEmpty()&&chosen.isEmpty())return missing(module,"Cortex package inventory","No matching package or group is in the displayed developer inventory.")
        if(query.isNotEmpty()&&groups.isEmpty()&&chosen.size>1)return missing(module,"Cortex package inventory","Several packages match: ${chosen.joinToString()}. Ask which one.")
        return result(module,"CortexPanelProbe.packages / developer package groups","Observed: ${now()}\n"+
            if(query.isBlank())cortexPackageGroups.joinToString("\n"){g->"${g.name}: ${g.packages.count{it in versions}}/${g.packages.size} installed"}
            else bounded(chosen.map{pkg->"$pkg · ${versions[pkg]?.let(::label)?:if(pkg in versions)"version redacted" else "not installed"}"}))
    }
    internal fun storageRelative(query:String):String? {
        val relative=if(query=="/home")"" else query.removePrefix("/home/")
        if(relative.isEmpty())return relative
        return relative.takeUnless{it.startsWith('/')||it.split('/').any{part->part.isEmpty()||part==".."||part=="."||CortexPreviewRuntime.privateStorageName(part)}}
    }
    /** Only the UI's non-hidden, non-link listing; arbitrary file contents must use the existing Attach to Chat flow. */
    private suspend fun storage(context:Context,module:DashboardModule,query:String):ExploreContent.Result {
        val stat=StatFs(context.filesDir.absolutePath)
        val stats="Observed: ${now()}\nStorage access: ${if(android.os.Environment.isExternalStorageManager())"granted" else "not granted"}; free ${stat.availableBytes} bytes of ${stat.totalBytes}."
        val source="Android StatFs / CortexPreviewRuntime.listStorage"
        if(!CortexPreviewRuntime.installed(context))return if(query.isEmpty())result(module,source,"$stats\nUbuntu Home is not available.") else missing(module,source,"$stats\nUbuntu Home is not available for the requested item.")
        safeHome(context)
        val relative=storageRelative(query)?:return missing(module,source,"No protected, absolute or parent path can be opened by this reader.")
        val parent=relative.substringBeforeLast('/',"")
        val target=relative.substringAfterLast('/')
        val listing=CortexPreviewRuntime.listStorage(context,parent)
        val entries=listing.entries.filter{label(it.name)!=null}
        val matching=matching(entries,target){it.name}
        if(target.isNotEmpty()&&matching.isEmpty())return missing(module,source,"$stats\nNo matching visible item in the selected folder; listing may be truncated: ${listing.truncated}.")
        if(target.isNotEmpty()&&matching.size>1)return missing(module,source,"Several visible items match. Ask which one:\n"+bounded(matching.map{it.name}))
        val item=matching.singleOrNull()?.takeIf{target.isNotEmpty()}
        val selectedListing=if(item?.directory==true)CortexPreviewRuntime.listStorage(context,item.relative) else null
        val shown=selectedListing?.entries?.filter{label(it.name)!=null}?:matching
        val shownFolder=if(item?.directory==true)item.name else if(parent.isEmpty())"Home" else parent.substringAfterLast('/')
        return result(module,source,"$stats\nVisible $shownFolder entries returned: ${shown.size}; source listing truncated: ${selectedListing?.truncated?:listing.truncated}.\n"+
            (if(shown.isEmpty())"No visible entries." else bounded(shown.map{"${it.name} · ${if(it.directory)"folder" else "${it.bytes} bytes"} · modified ${stamp(it.modified)}"}))+
            "\nMetadata only; use Attach to Chat to explicitly select file content. No file bytes or hidden paths were opened.")
    }
}
