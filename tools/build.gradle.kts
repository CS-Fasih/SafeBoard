plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    implementation(project(":engine"))
}

application {
    mainClass.set("io.github.csfasih.safeboard.tools.MainKt")
    applicationDefaultJvmArgs = listOf("-Xmx8g", "-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8")
}
