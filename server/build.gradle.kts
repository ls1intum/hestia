// The one Hestia server: the modules materials (from LearningGoalHub), teaching (from
// Workshopper) and assessment (from ExamLense) plus core, in one Spring Boot application.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

// Security floors newer than Boot's BOM. The dependency-management plugin resolves the BOM's
// ${postgresql.version} and ${jackson-2-bom.version} from these project properties.
extra["postgresql.version"] = libs.versions.postgresql.get()
extra["jackson-2-bom.version"] = libs.versions.jackson2.get()

dependencyManagement {
    imports {
        mavenBom(libs.spring.ai.bom.get().toString())
        mavenBom(libs.spring.modulith.bom.get().toString())
    }
    dependencies {
        // docx4j-export-fo 11.5 brings FOP 2.11 and Batik 1.19; raised to the versions in libs.versions.toml.
        dependencySet("org.apache.xmlgraphics:${libs.versions.fop.get()}") {
            entry("fop")
            entry("fop-core")
            entry("fop-events")
            entry("fop-util")
        }
        dependencySet("org.apache.xmlgraphics:${libs.versions.batik.get()}") {
            listOf("anim", "awt-util", "bridge", "codec", "constants", "css", "dom", "ext", "extension", "gvt",
                "i18n", "parser", "script", "shared-resources", "svg-dom", "svggen", "transcoder", "util", "xml")
                .forEach { entry("batik-$it") }
        }
        dependency("org.apache.xmlgraphics:xmlgraphics-commons:${libs.versions.xmlgraphics.commons.get()}")
        // OpenSAML 5 still declares Guava 33.0, Tika's parsers jsoup 1.22 and junrar 7.6.0, opencsv
        // commons-beanutils 1.9.4; all with known flaws fixed in these versions.
        dependency("com.google.guava:guava:${libs.versions.guava.get()}")
        dependency("org.jsoup:jsoup:${libs.versions.jsoup.get()}")
        dependency("com.github.junrar:junrar:${libs.versions.junrar.get()}")
        dependency("commons-beanutils:commons-beanutils:${libs.versions.commons.beanutils.get()}")
        // Velocity 2.3 (from OpenSAML) shades commons-io 2.8.0 into its jar; 2.4 no longer does.
        dependency("org.apache.velocity:velocity-engine-core:${libs.versions.velocity.get()}")
    }
}

tasks.bootJar {
    archiveBaseName.set("hestia-server")
}

tasks.jar {
    archiveBaseName.set("hestia-server")
}

dependencies {
    // Model calls (module ai): Spring AI's OpenAI client, pointed at the Logos gateway. It talks HTTP
    // through the OpenAI Java SDK (OkHttp); the starter's WebClient (WebFlux, Reactor Netty) is unused
    // in this servlet app, so it stays off the classpath.
    implementation("org.springframework.ai:spring-ai-starter-model-openai") {
        exclude(group = "org.springframework.boot", module = "spring-boot-starter-webclient")
    }
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-saml2")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Prometheus format for /actuator/prometheus (management port only, see CoreSecurityConfig); version from Boot's BOM
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.modulith:spring-modulith-starter-core")
    implementation(libs.springdoc.webmvc.ui)

    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    // Documents: parsing (materials), PDF rendering (all), Word and PowerPoint (assessment, teaching)
    implementation(libs.tika.core)
    implementation(libs.tika.langdetect.optimaize)
    implementation(libs.tika.parsers.standard)
    implementation(libs.pdfbox)
    implementation(libs.opencsv)
    implementation(libs.poi.ooxml)
    // docx4j + Apache FOP convert uploaded Word .docx to PDF (assessment). docx4j-JAXB-ReferenceImpl
    // bundles a JAXB implementation, which the JDK no longer ships.
    implementation(libs.docx4j.jaxb.referenceimpl)
    implementation(libs.docx4j.export.fo)

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation(libs.archunit.junit5)
    // Self-signed certificates for the simulated identity providers and federation signer
    testImplementation(libs.bouncycastle.pkix)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // The three modules' tests share one JVM, and Spring keeps every distinct test context cached;
    // Gradle's default of 512 MB runs out. A smaller cache also closes idle contexts' DB pools.
    maxHeapSize = "2g"
    systemProperty("spring.test.context.cache.maxSize", "16")
}
