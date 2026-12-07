pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") { content { includeGroup("com.github.termux.termux-app") } } } }
rootProject.name = "PocketOfficeEmail"
include(":network")
project(":network").projectDir = file("../../pocket-office-chat/android/network")
include(":email")
project(":email").projectDir = file("email")
include(":toolkit")
project(":toolkit").projectDir = file("../../pocket-office-toolkit/android/toolkit")

rootProject.children.forEach { module ->
    require(module.projectDir.resolve("build.gradle.kts").isFile) {
        "Missing Pocket Office component: ${module.projectDir}. Clone the sibling repositories listed in README.md."
    }
}
