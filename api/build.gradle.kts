plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    // The OpenAPI file and the page for the browser, made from the controllers and records.
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.3.1")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    // Only the tests migrate, over a connection of their own. No Flyway starter: it would use the API's connection.
    testImplementation("org.flywaydb:flyway-core")
    testImplementation("org.flywaydb:flyway-database-postgresql")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The pipeline owns the schema, so the tests run its migrations. Only that folder: the pipeline's resources also hold
// an application.yml. The database users come from the same script as in docker-compose.yml.
tasks.processTestResources {
    from(rootDir.resolve("pipeline/src/main/resources/db/migration")) {
        into("db/migration")
    }
    from(rootDir.resolve("docker/postgres/roles.sql"))
}

// A test holds the app's description of the API against the code, so a change of that file alone must run the tests.
tasks.test {
    inputs.files(rootDir.resolve("web/src/api/openapi.json"))
}
