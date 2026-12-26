plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-json")
    implementation("org.flywaydb:flyway-database-postgresql")
    // Asks Claude which sentence makes a history hook (ADR 0007).
    implementation("com.anthropic:anthropic-java:3.27.0")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The tests make the database users with the same script as docker-compose.yml.
tasks.processTestResources {
    from(rootDir.resolve("docker/postgres/roles.sql"))
}

tasks.test {
    // OsmiumImageIT builds this image. Without this line Gradle would call the tests up to date after a change to it.
    inputs.dir(rootDir.resolve("docker/osmium")).withPropertyName("osmiumImage")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
