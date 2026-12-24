plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.dokka")
    `maven-publish`
    signing
}

group = "io.github.heyalizaid"
version = "0.1.1"

android {
    namespace = "com.supermacaw.sdk"
    compileSdk = 35
    defaultConfig { minSdk = 23 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("com.android.installreferrer:installreferrer:2.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}

val apiDocs by tasks.registering(Jar::class) {
    archiveClassifier.set("javadoc")
    from(tasks.named("dokkaGeneratePublicationHtml"))
    // Dokka emits a build-machine configuration file next to the public HTML.
    exclude("**/dokka-configuration.json")
}

val staging = layout.buildDirectory.dir("staging")
val release = publishing.publications.register<MavenPublication>("release") {
    afterEvaluate { from(components["release"]) }
    artifactId = "supermacaw-android"
    artifact(apiDocs)
    pom {
        name.set("SuperMacaw Android SDK")
        description.set("Consent-aware Android App Links and Google Play referral attribution for SuperMacaw.")
        url.set("https://github.com/heyalizaid/supermacaw-kotlin")
        licenses {
            license {
                name.set("SuperMacaw SDK License")
                url.set("https://github.com/heyalizaid/supermacaw-kotlin/blob/main/LICENSE")
            }
        }
        developers {
            developer {
                id.set("heyalizaid")
                name.set("SuperMacaw")
                url.set("https://supermacaw.com")
            }
        }
        scm {
            url.set("https://github.com/heyalizaid/supermacaw-kotlin")
            connection.set("scm:git:https://github.com/heyalizaid/supermacaw-kotlin.git")
            developerConnection.set("scm:git:ssh://git@github.com/heyalizaid/supermacaw-kotlin.git")
        }
    }
}

publishing.repositories.maven {
    name = "staging"
    url = uri(staging)
}

// Builds, CI and local staging require no credentials. Explicit release mode
// only signs in memory and assembles a ZIP for a separate Central Portal upload.
val signingRelease = providers.gradleProperty("signRelease").orNull == "true"
if (signingRelease) {
    signing {
        useInMemoryPgpKeys(
            providers.environmentVariable("SIGNING_KEY").get(),
            providers.environmentVariable("SIGNING_PASSWORD").get()
        )
        sign(release.get())
    }
}

tasks.register<Zip>("centralBundle") {
    dependsOn("publishReleasePublicationToStagingRepository")
    from(staging)
    include("io/github/heyalizaid/supermacaw-android/" + project.version + "/**")
    archiveFileName.set("supermacaw-android-" + project.version + "-central.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    doFirst { check(signingRelease) { "Run a clean signed release build. See RELEASING.md." } }
}
