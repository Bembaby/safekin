package dev.safekin.reports

import dev.safekin.domain.Metric
import dev.safekin.domain.Selection
import dev.safekin.domain.Template
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

internal fun exampleSummary() = Selection(
    period,
    Template.ACTIVITY,
    question = "What changed on the days I went for a walk?",
    noteIds = setOf(entry.id),
    name = "Fictional Renée (test)"
)

internal fun exampleComplete() = exampleSummary()
    .copy(
        metrics = Metric.entries.toSet(),
        template = Template.COMPLETE,
        includeCuff = true,
        detail = true
    )

/** Developer demonstration built only from test resources. There is no file or device input. */
fun main() {
    val root = Path.of("").toRealPath()
    val parent =
        System.getenv("LOCALAPPDATA")?.let { Path.of(it) }
            ?: Path.of(System.getProperty("java.io.tmpdir"))
    val base = parent.toRealPath()
    check(!base.startsWith(root)) { "Choose a temporary directory outside the source tree." }
    val examples = Files.createDirectories(base.resolve("SafeKin").resolve("examples")).toRealPath()
    check(examples.startsWith(base) && !examples.startsWith(root))
    val folder = Files.createTempDirectory(examples, "synthetic-visit-")

    fun write(name: String, file: PreparedFile) {
        file.use {
            Files.newOutputStream(folder.resolve(name), StandardOpenOption.CREATE_NEW)
                .use(file::copyTo)
            check(Files.size(folder.resolve(name)) == file.size.toLong())
        }
    }

    val brief = example(exampleSummary())
    val complete = example(exampleComplete())
    check(brief.synthetic && complete.synthetic)
    for (paper in Paper.entries) {
        write("summary-$paper.pdf", pdf(brief, paper, false))
        write("full-$paper.pdf", pdf(complete, paper, true))
    }
    for (kind in Dataset.entries) {
        check(kind.available(complete))
        write(kind.filename, csv(complete, kind))
    }
    println("Fictional visit files written to $folder")
}
