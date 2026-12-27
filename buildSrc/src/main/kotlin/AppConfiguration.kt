import org.gradle.api.Project

object AppConfiguration {
    const val appId = "dev.aaa1115910.bv"
    const val compileSdk = 36
    const val minSdk = 23
    const val targetSdk = 36
    const val jdk = 21
    private const val major = 0
    private const val minor = 3
    private const val patch = 0
    private const val hotFix = 0

    @Suppress("KotlinConstantConditions")
    fun versionName(project: Project): String =
        "$major.$minor.$patch${".$hotFix".takeIf { hotFix != 0 } ?: ""}" +
                ".r${versionCode(project)}.${git(project, "rev-parse", "--short", "HEAD")}"

    fun versionCode(project: Project) = git(project, "rev-list", "--count", "HEAD").toInt()

    private fun git(project: Project, vararg args: String) = project.providers.exec {
        workingDir(project.rootDir)
        commandLine("git", *args)
    }.standardOutput.asText.get().trim()

    const val libVLCVersion = "3.0.18"
    const val blacklistUrl =
        "https://raw.githubusercontent.com/aaa1115910/bv-blacklist/main/blacklist.bin"
}
