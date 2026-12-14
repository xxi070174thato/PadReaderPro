pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PadReaderPro"
include(":app")
include(":core:pdf")
include(":core:reflow")
include(":core:ocr")
include(":core:renderer")
include(":core:database")
include(":feature:library")
include(":feature:reader")
