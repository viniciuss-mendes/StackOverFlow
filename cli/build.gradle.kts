plugins {
    application
}

dependencies {
    implementation(project(":core"))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    applicationName = "stackoverflow-cli"
    mainClass = "forum.Main"
}

tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}
