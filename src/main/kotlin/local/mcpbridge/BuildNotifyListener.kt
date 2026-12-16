package local.mcpbridge

import com.intellij.openapi.client.ClientProjectSession
import com.intellij.openapi.diagnostic.Logger
import com.jetbrains.rd.protocol.SolutionExtListener
import com.jetbrains.rd.util.lifetime.Lifetime
import com.jetbrains.rd.util.reactive.viewNotNull
import com.jetbrains.rider.build.loadBuildEvent
import com.jetbrains.rider.build.prepareSerializers
import com.jetbrains.rider.model.BuildEvent
import com.jetbrains.rider.model.BuildEventRef
import com.jetbrains.rider.model.BuildModel
import com.jetbrains.rider.model.BuildResultKind
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList

class BuildNotifyListener : SolutionExtListener<BuildModel> {
    override fun extensionCreated(lifetime: Lifetime, session: ClientProjectSession, model: BuildModel) {
        model.buildSession.viewNotNull(lifetime) { buildSessionLt, buildSession ->
            val operationName = buildSession.operation.javaClass.simpleName
            val events = CopyOnWriteArrayList<BuildEvent>()
            val refs = CopyOnWriteArrayList<BuildEventRef>()
            val outputs = CopyOnWriteArrayList<String>()
            val storagePath = try {
                buildSession.eventsStoragePath.javaClass.getMethod("getValue")
                    .invoke(buildSession.eventsStoragePath).toString()
            } catch (e: Exception) { buildSession.eventsStoragePath.toString() }
            buildSession.buildEvents.advise(buildSessionLt) { list -> events.addAll(list) }
            buildSession.buildEventRefs.advise(buildSessionLt) { list -> refs.addAll(list) }
            buildSession.output.item.advise(buildSessionLt) { list -> outputs.addAll(list.map { it.toString() }) }
            buildSession.result.advise(buildSessionLt) { result ->
                val kind = result.kind
                val status = when (kind) {
                    BuildResultKind.Successful, BuildResultKind.HasWarnings -> "success"
                    BuildResultKind.HasErrors -> "failure"
                    BuildResultKind.Canceled -> "canceled"
                    BuildResultKind.Crashed -> "crashed"
                }
                Thread.sleep(500)
                val decoded = mutableListOf<com.jetbrains.rider.model.build.BuildEvent>()
                val storageText = try {
                    val eventsFile = File(storagePath, "events.bin")
                    if (eventsFile.isFile && refs.isNotEmpty()) {
                        val ctx = prepareSerializers()
                        RandomAccessFile(eventsFile, "r").use { raf ->
                            for (ref in refs) {
                                try { decoded.add(loadBuildEvent(ref.offset, ctx, raf)) } catch (_: Exception) {}
                            }
                        }
                    }
                    decoded.joinToString("\n") { it.toString() }
                } catch (e: Exception) { "read failed: ${e.message}" }
                val logFileName = try {
                    buildSession.logFileName.javaClass.getMethod("getValue")
                        .invoke(buildSession.logFileName).toString()
                } catch (e: Exception) { buildSession.logFileName.toString() }
                LOG.warn("BuildNotifyListener result status=$status kind=$kind refs=${refs.size} decoded=${decoded.size}")
                NotifyWriter.write(
                    projectPath = session.project.basePath ?: "",
                    projectName = session.project.name,
                    status = status,
                    kind = kind.toString(),
                    operation = operationName,
                    events = events,
                    outputs = outputs,
                    logFileName = logFileName,
                    refs = refs,
                    storagePath = storagePath,
                    storageText = storageText
                )
            }
        }
    }

    companion object {
        private val LOG = Logger.getInstance(BuildNotifyListener::class.java)
    }
}
