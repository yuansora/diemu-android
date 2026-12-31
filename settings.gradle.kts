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
        maven { url = uri("/home/hatch/workspace/tools/maven-local") } // LOCAL-ONLY (VM net workaround), do not commit
        google()
        mavenCentral()
    }
}
rootProject.name = "HongguoAndroid"
include(":app")
