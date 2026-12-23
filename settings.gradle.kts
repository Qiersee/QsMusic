pluginManagement {
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/public")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        google()
        mavenCentral()
    }
}

rootProject.name = "QsMusic"

include(":app")
include(":core:model")
include(":core:recommend")
include(":core:data")
include(":core:designsystem")
include(":feature:home")
include(":feature:library")
include(":feature:search")
include(":feature:settings")
include(":feature:player")
include(":feature:artist")
include(":soloist")
include(":third-party:glasmio-ui")
