// The one Hestia server: the modules materials (from LearningGoalHub), teaching (from
// Workshopper) and assessment (from ExamLense) plus core, in one Spring Boot application.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

// Versions newer than Boot's BOM, for security fixes. The dependency-management plugin resolves the
// BOM's ${spring-security.version}, ${tomcat.version}, ... from these project properties.
extra["spring-security.version"] = libs.versions.spring.security.get()
extra["tomcat.version"] = libs.versions.tomcat.get()
extra["jackson-bom.version"] = libs.versions.jackson.get()
extra["httpcore5.version"] = libs.versions.httpcore5.get()
extra["httpclient5.version"] = libs.versions.httpclient5.get()
extra["postgresql.version"] = libs.versions.postgresql.get()
extra["netty.version"] = libs.versions.netty.get()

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
        // Spring Security 6.5 declares OpenSAML 4, which is end of life; its OpenSaml5* classes
        // (used in core.internal.security) run on OpenSAML 5.
        dependencySet("org.opensaml:${libs.versions.opensaml.get()}") {
            entry("opensaml-saml-api")
            entry("opensaml-saml-impl")
        }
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
    // Model calls (module ai): Spring AI's OpenAI client, pointed at the Logos gateway
    implementation("org.springframework.ai:spring-ai-starter-model-openai")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.security:spring-security-saml2-service-provider")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Prometheus format for /actuator/prometheus (management port only, see CoreSecurityConfig); version from Boot's BOM
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.modulith:spring-modulith-starter-core")
    implementation(libs.springdoc.webmvc.ui)

    implementation("org.flywaydb:flyway-core")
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
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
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
