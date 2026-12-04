import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.configurationcache.extensions.capitalized
import java.io.File


fun Project.registerPrepareAppAssetTasks() {
    PrepareAssetsTask.SourceSet.values().forEach { registerAppAssetTask(it) }
    tasks.configureEach {
        if (name.startsWith("copy") && name.endsWith("ComposeResourcesToAndroidAssets")) {
            inputs.property("kanjiDojoDictionaryAsset", AppAssets.AppDataAssetFileName)
            doLast {
                // Compose copies assets without removing files left over from previous versions.
                outputs.files.asFileTree.matching {
                    include("**/files/${AppAssets.AppDataAssetFilePrefix}*.sql")
                }.forEach { asset ->
                    if (asset.name != AppAssets.AppDataAssetFileName) {
                        check(asset.delete()) { "Could not remove outdated dictionary asset $asset" }
                    }
                }
            }
        }
    }
}

private fun Project.registerAppAssetTask(sourceSet: PrepareAssetsTask.SourceSet) {
    val cleanupTask = tasks.findByName(CleanupLegacyAppAssetsTask.name)
        ?: tasks.create(CleanupLegacyAppAssetsTask.name, CleanupLegacyAppAssetsTask::class.java)

    val composeResourcesDir = File(project.rootDir, "core/src/${sourceSet.title}/composeResources")
    val assetsDir = File(composeResourcesDir, "files")

    val prepareTask = tasks.create(
        "prepareKanjiDojoAssetsFor${sourceSet.title.capitalized()}",
        PrepareAssetsTask::class.java,
        {
            this.sourceSet = sourceSet
            this.assetsPath = assetsDir.path
            if (sourceSet == PrepareAssetsTask.SourceSet.Common) {
                val databasePath = "Kanji-Dojo-Data-with-JMnedict/${AppAssets.AppDataAssetFileName}"
                val siblingDatabase = rootProject.file("../$databasePath")
                val defaultDatabase = if (siblingDatabase.isFile) {
                    siblingDatabase
                } else {
                    rootProject.file("../../$databasePath")
                }
                generatedDatabaseFile = rootProject.providers.gradleProperty("kanjiDojoDatabaseFile")
                    .map { rootProject.file(it) }
                    .getOrElse(defaultDatabase)
            }
        }
    )

    prepareTask.dependsOn(cleanupTask)

    val sourceSetTitle = "${sourceSet.title.capitalized()}"
    val dependentTasks = setOf(
        "copyNonXmlValueResourcesFor$sourceSetTitle",
        "prepareComposeResourcesTaskFor${sourceSetTitle}"
    )

    dependentTasks
        .map { tasks.findByName(it) ?: throw IllegalStateException("Task $it not found") }
        .forEach {
            println("Setting up dependency for ${it.name}")
            it.dependsOn(prepareTask)
            it.mustRunAfter(prepareTask)
        }

}

open class PrepareAssetsTask : DefaultTask() {

    enum class SourceSet(val assetLocation: AssetLocation) {

        Common(AppAssets.CommonAssetsLocation),
        Android(AppAssets.AndroidAssetsLocation),
        Jvm(AppAssets.DesktopAssetsLocation),
        iOS(AppAssets.IosAssetsLocation);

        val title: String = "${name.lowercase()}Main"

    }

    @Input
    lateinit var sourceSet: SourceSet

    @Input
    lateinit var assetsPath: String

    @get:Optional
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    var generatedDatabaseFile: File? = null

    @get:OutputDirectory
    val output
        get() = assetsPath

    @TaskAction
    fun run() {
        println("Preparing Kanji Dojo Assets for $sourceSet at $assetsPath...")
        handleAssets(sourceSet.assetLocation)
    }

    private fun handleAssets(assetLocation: AssetLocation) {
        val assetsDir = File(assetsPath)
        val databaseSource = generatedDatabaseFile
        if (databaseSource != null && !databaseSource.isFile) {
            error(
                "Generated Kanji Dojo dictionary file is missing at ${databaseSource.absolutePath}. " +
                    "The kanjiDojoDatabaseFile Gradle property can point to ${AppAssets.AppDataAssetFileName}."
            )
        }

        if (!assetsDir.exists()) assetsDir.mkdirs()

        val expectedFileNames = assetLocation.expectedAssets.map { it.fileName }.toSet()
        val unexpectedFiles = assetsDir.listFiles()!!
            .filter { !expectedFileNames.contains(it.name) }

        if (unexpectedFiles.isNotEmpty()) {
            val unexpectedFileNames = unexpectedFiles.joinToString { it.name }
            println("Found ${unexpectedFiles.size} unknown assets [$unexpectedFileNames], removing...")

            unexpectedFiles.forEach { it.delete() }
        }

        if (databaseSource != null) {
            val databaseAsset = File(assetsDir, AppAssets.AppDataAssetFileName)
            if (databaseSource.canonicalFile != databaseAsset.canonicalFile) {
                databaseSource.copyTo(databaseAsset, overwrite = true)
            }
        }

        assetLocation.expectedAssets.forEach { (fileName, url) ->
            url ?: return@forEach
            val assetFile = File(assetsDir, fileName)
            if (!assetFile.exists()) {
                println("Asset $fileName not found, downloading")
                downloadFile(assetFile, url)
            } else {
                println("Skipping $fileName downloading, already exist")
            }
        }
    }

    private fun downloadFile(file: File, url: String) {
        ant.invokeMethod("get", mapOf("src" to url, "dest" to file))
    }

}
