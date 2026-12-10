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
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("../core/maven") } // sherpa-onnx AAR for core/speech
    }
}
rootProject.name = "AutoBook"
include(":app")

// OwnApps shared modules (D:\AI\GPlay\core)
include(":studio-ui")
project(":studio-ui").projectDir = file("../core/studio-ui")

include(":model-manager")
project(":model-manager").projectDir = file("../core/model-manager")
include(":speech")
project(":speech").projectDir = file("../core/speech")
